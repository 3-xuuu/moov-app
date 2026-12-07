import {
  MAX_OBJECTS,
  MAX_OBJECT_WIDTH,
  MAX_ROOMS,
  MAX_SLOTS,
  MIN_OBJECT_WIDTH,
  ROOM_H,
  ROOM_W,
  type WorldArt,
  type WorldObject,
  type WorldRoom,
  type WorldScene,
} from '@/shared/worldScene';
import type { RoomSpec } from '@/features/student/ui/map/rooms/scenes';
import { skyCss } from '@/features/student/ui/map/rooms/scenes';
import type { WorldAsset } from './worldsApi';

/**
 * Các phép sửa cảnh của trình soạn (W4): hàm THUẦN nhận cảnh, trả cảnh mới (không sửa tại chỗ), để lịch sử sửa và so sánh `===` đơn giản. Luật (trần số phòng, số chỗ, số đồ vật, khung 360×540) lấy từ
 * `shared/worldScene.ts`, bản sao luật của api; ở đây chỉ chặn việc UI không nên làm, api vẫn kiểm lại mọi thứ.
 */

/** Phần đổi của một đồ vật; `collectible: null` là bỏ món sưu tầm. */
export type ObjectPatch = Partial<Omit<WorldObject, 'id' | 'collectible'>> & { collectible?: string | null };

/** Chọn cái gì trên canvas: một chỗ đặt bài, rương, hay một đồ vật của phòng đang mở. */
export type Selection = { kind: 'slot' | 'chest' | 'object'; index: number };

const clamp = (value: number, min: number, max: number) => Math.min(max, Math.max(min, Math.round(value)));

/** Mã mới dạng `<tiền tố><n>` chưa có trong `used`. */
function freshId(prefix: string, used: ReadonlySet<string>): string {
  for (let n = 1; ; n++) {
    const id = `${prefix}${n}`;
    if (!used.has(id)) return id;
  }
}

const replaceRoom = (scene: WorldScene, index: number, room: WorldRoom): WorldScene => ({ rooms: scene.rooms.map((current, i) => (i === index ? room : current)) });

export function canAddRoom(scene: WorldScene, maxRooms: number): boolean {
  return scene.rooms.length < Math.min(maxRooms, MAX_ROOMS);
}

/** Phòng mới sau phòng `after`: cùng ảnh nền và nền màu với phòng đó, 3 chỗ đặt bài và rương, chưa có đồ vật (đồ sưu tầm không nhân đôi). */
export function addRoom(scene: WorldScene, after: number): WorldScene {
  const source = scene.rooms[Math.min(after, scene.rooms.length - 1)];
  const room: WorldRoom = {
    id: freshId('p', new Set(scene.rooms.map((r) => r.id))),
    art: source.art,
    sky: [...source.sky],
    objects: [],
    slots: [
      [96, 462],
      [250, 400],
      [130, 320],
    ],
    chest: [180, 150],
  };
  const rooms = [...scene.rooms];
  rooms.splice(after + 1, 0, room);
  return { rooms };
}

export function removeRoom(scene: WorldScene, index: number): WorldScene {
  return scene.rooms.length <= 1 ? scene : { rooms: scene.rooms.filter((_, i) => i !== index) };
}

/** Xếp lại phòng theo danh sách mã mới (kéo thả). */
export function reorderRooms(scene: WorldScene, ids: readonly string[]): WorldScene {
  const byId = new Map(scene.rooms.map((room) => [room.id, room]));
  const rooms = ids.map((id) => byId.get(id)).filter((room): room is WorldRoom => !!room);
  return rooms.length === scene.rooms.length ? { rooms } : scene;
}

export function patchRoom(scene: WorldScene, index: number, patch: Partial<Pick<WorldRoom, 'name' | 'art' | 'sky'>>): WorldScene {
  const room = { ...scene.rooms[index], ...patch };
  // Tên rỗng là bỏ tên (phòng gọi theo số), không phải tên rỗng.
  if (!room.name) delete room.name;
  return replaceRoom(scene, index, room);
}

export function addSlot(scene: WorldScene, roomIndex: number): WorldScene {
  const room = scene.rooms[roomIndex];
  if (room.slots.length >= MAX_SLOTS) return scene;
  const last = room.slots[room.slots.length - 1];
  const next: [number, number] = [clamp(ROOM_W - last[0], 40, ROOM_W - 40), clamp(last[1] - 70, 40, ROOM_H - 40)];
  return replaceRoom(scene, roomIndex, { ...room, slots: [...room.slots, next] });
}

export function removeSlot(scene: WorldScene, roomIndex: number, slot: number): WorldScene {
  const room = scene.rooms[roomIndex];
  return room.slots.length <= 1 ? scene : replaceRoom(scene, roomIndex, { ...room, slots: room.slots.filter((_, i) => i !== slot) });
}

/** Đổi chỗ hai bài liền nhau (chỉ đổi thứ tự đi: toạ độ hoán đổi). */
export function swapSlots(scene: WorldScene, roomIndex: number, a: number, b: number): WorldScene {
  const room = scene.rooms[roomIndex];
  if (a < 0 || b < 0 || a >= room.slots.length || b >= room.slots.length) return scene;
  const slots = [...room.slots];
  [slots[a], slots[b]] = [slots[b], slots[a]];
  return replaceRoom(scene, roomIndex, { ...room, slots });
}

export function canAddObject(scene: WorldScene, roomIndex: number): boolean {
  return scene.rooms[roomIndex].objects.length < MAX_OBJECTS;
}

export function addObject(scene: WorldScene, roomIndex: number, art: WorldArt): { scene: WorldScene; index: number } {
  const room = scene.rooms[roomIndex];
  if (room.objects.length >= MAX_OBJECTS) return { scene, index: -1 };
  const object: WorldObject = { id: freshId('o', new Set(room.objects.map((o) => o.id))), art, x: 150, y: 220, w: 56, motion: 'float' };
  return { scene: replaceRoom(scene, roomIndex, { ...room, objects: [...room.objects, object] }), index: room.objects.length };
}

export function patchObject(scene: WorldScene, roomIndex: number, index: number, patch: ObjectPatch): WorldScene {
  const room = scene.rooms[roomIndex];
  const objects = room.objects.map((object, i) => {
    if (i !== index) return object;
    const next = { ...object, ...patch } as WorldObject;
    if (!next.collectible) delete next.collectible;
    // Đồ vật không tràn ra ngoài khung sau khi đổi cỡ.
    next.w = clamp(next.w, MIN_OBJECT_WIDTH, MAX_OBJECT_WIDTH);
    return next;
  });
  return replaceRoom(scene, roomIndex, { ...room, objects });
}

export function removeObject(scene: WorldScene, roomIndex: number, index: number): WorldScene {
  const room = scene.rooms[roomIndex];
  return replaceRoom(scene, roomIndex, { ...room, objects: room.objects.filter((_, i) => i !== index) });
}

/** Nhân đôi đồ vật (không mang món sưu tầm theo: mỗi món chỉ giấu một lần). */
export function duplicateObject(scene: WorldScene, roomIndex: number, index: number): { scene: WorldScene; index: number } {
  const room = scene.rooms[roomIndex];
  const source = room.objects[index];
  if (!source || room.objects.length >= MAX_OBJECTS) return { scene, index: -1 };
  const copy: WorldObject = { ...source, id: freshId('o', new Set(room.objects.map((o) => o.id))), x: clamp(source.x + 16, 0, ROOM_W), y: clamp(source.y + 16, 0, ROOM_H) };
  delete copy.collectible;
  return { scene: replaceRoom(scene, roomIndex, { ...room, objects: [...room.objects, copy] }), index: room.objects.length };
}

/** Dời một phần tử tới (x, y) trong khung phòng (làm tròn, kẹp trong khung). Đồ vật: góc trên trái, nằm trọn trong khung ngang. */
export function moveTo(scene: WorldScene, roomIndex: number, selection: Selection, x: number, y: number): WorldScene {
  const room = scene.rooms[roomIndex];
  if (selection.kind === 'chest') return replaceRoom(scene, roomIndex, { ...room, chest: [clamp(x, 0, ROOM_W), clamp(y, 0, ROOM_H)] });
  if (selection.kind === 'slot') {
    if (selection.index >= room.slots.length) return scene;
    return replaceRoom(scene, roomIndex, { ...room, slots: room.slots.map((slot, i) => (i === selection.index ? ([clamp(x, 0, ROOM_W), clamp(y, 0, ROOM_H)] as [number, number]) : slot)) });
  }
  const object = room.objects[selection.index];
  if (!object) return scene;
  return patchObject(scene, roomIndex, selection.index, { x: clamp(x, 0, ROOM_W - object.w), y: clamp(y, 0, ROOM_H) });
}

/** Toạ độ hiện tại của phần tử đang chọn, cho phím mũi tên. */
export function positionOf(scene: WorldScene, roomIndex: number, selection: Selection): [number, number] | null {
  const room = scene.rooms[roomIndex];
  if (selection.kind === 'chest') return room.chest;
  if (selection.kind === 'slot') return room.slots[selection.index] ?? null;
  const object = room.objects[selection.index];
  return object ? [object.x, object.y] : null;
}

/** Địa chỉ ảnh phòng (bản nhỏ để xem trước) của Moov hay của trung tâm; không có thì null (chỉ còn nền màu). */
export function roomArtUrls(art: WorldArt, assets: ReadonlyMap<string, WorldAsset>): { src: string; srcSm: string } | null {
  if ('moov' in art) return { src: `/site/rooms/${art.moov}.webp`, srcSm: `/site/rooms/${art.moov}-sm.webp` };
  const asset = assets.get(art.asset);
  return asset ? { src: asset.url, srcSm: asset.urlSm ?? asset.url } : null;
}

export function objectArtUrl(art: WorldArt, assets: ReadonlyMap<string, WorldAsset>): string | null {
  if ('moov' in art) return `/site/${art.moov}.webp`;
  return assets.get(art.asset)?.url ?? null;
}

/** Ô giữ chỗ cho đồ vật mà ảnh chưa nạp được (danh sách ảnh cũ trong cache): vẫn có chỗ để chọn và kéo, và chỉ số đồ vật trên canvas luôn khớp `room.objects`. */
const MISSING_ART = `data:image/svg+xml,${encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><rect x="4" y="4" width="56" height="56" rx="10" fill="#e5e7eb" stroke="#9ca3af" stroke-width="3" stroke-dasharray="6 5"/></svg>')}`;

/** Dựng `RoomSpec` (cái `RoomCanvas` vẽ) từ phòng đang soạn. Đồ vật nào cũng có mặt, đúng thứ tự của `room.objects` (chọn theo chỉ số). */
export function toRoomSpec(room: WorldRoom, assets: ReadonlyMap<string, WorldAsset>): RoomSpec {
  const art = roomArtUrls(room.art, assets);
  return {
    id: room.id,
    ...(room.name ? { name: room.name } : {}),
    sky: skyCss(room.sky),
    ...(art ? { art } : {}),
    stickers: true,
    objects: room.objects.map((object) => ({
      id: object.id,
      src: objectArtUrl(object.art, assets) ?? MISSING_ART,
      x: object.x,
      y: object.y,
      w: object.w,
      motion: object.motion,
      ...(object.collectible ? { collectible: object.collectible } : {}),
    })),
    slots: room.slots,
    chest: room.chest,
  };
}
