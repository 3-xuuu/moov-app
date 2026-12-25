import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import { TRAIL_TEMPLATES } from '@/shared/worldScene';
import { skyCss, type Motion, type RoomSpec, type Scene } from './scenes';

/**
 * Cảnh của thế giới riêng (W2): `GET /api/student/worlds/{id}` trả cảnh đã đổi ảnh ra đường dẫn (cùng hình với {@link RoomSpec}, riêng nền là 3 màu). Schema OpenAPI chỉ biết `scene` là JSON tự do
 * nên kiểu ở đây viết tay; {@link toScene} dựng lại từng trường chứ không tin cả khối (api đã kiểm chặt, nhưng một bản cũ hay lỗi mạng không được làm sập bản đồ).
 */
type ViewObject = { id: string; src: string; x: number; y: number; w: number; motion: Motion; collectible?: string };
type ViewRoom = { id: string; name?: string; art?: { src: string; srcSm: string }; sky: string[]; objects: ViewObject[]; slots: number[][]; chest: number[] };
type ViewTile = { art?: { src: string; srcSm: string }; ratio: number[]; sky: string; pins: number[][]; dir?: string };
export type CustomWorldView = { id: string; version: number; name: string; baseWorld: string; scene: { rooms?: ViewRoom[]; kind?: string; tile?: ViewTile } };

/** Cảnh đường mòn (Nhóm 13) đã đổi ảnh ra đường dẫn: một ảnh tile lặp dọc, chấm bài theo thứ tự (phần mười phần trăm của ảnh). */
export type TrailSpec = { /** `h` đi ngang (trái sang phải), `v` đi dọc. */ dir: 'v' | 'h'; src: string | null; srcSm: string | null; ratio: readonly [number, number]; sky: string; pins: readonly (readonly [number, number])[] };

/**
 * Đường mòn mẫu của thế giới gốc (Nhóm 13, T5): khoá KHÔNG gắn thế giới riêng thì bản đồ là đường mòn của thế giới mà khoá thuộc về, không còn bản đồ phòng hay sân khấu 16:9.
 * Cả 8 thế giới đều có mẫu; slug lạ thì null (`CourseMap` dùng bản đồ phòng). Ảnh là ảnh tĩnh của web (`/site/trail/...`), nên không cần gọi api.
 */
export function builtinTrail(slug: string): TrailSpec | null {
  const template = TRAIL_TEMPLATES[slug];
  if (!template || !('moov' in template.tile.art)) return null;
  const { moov } = template.tile.art;
  return { dir: template.tile.dir === 'h' ? 'h' : 'v', src: `/site/trail/${moov}.webp`, srcSm: `/site/trail/${moov}-sm.webp`, ratio: template.tile.ratio, sky: template.tile.sky, pins: template.tile.pins };
}

export function toTrail(view: CustomWorldView): TrailSpec | null {
  const tile = view.scene?.kind === 'trail' ? view.scene.tile : undefined;
  if (!tile || !Array.isArray(tile.ratio) || tile.ratio.length < 2 || !(tile.ratio[0]! > 0) || !(tile.ratio[1]! > 0)) return null;
  const pins = (tile.pins ?? []).filter(isPoint).map(([x, y]) => [x, y] as const);
  if (pins.length === 0) return null;
  return { dir: tile.dir === 'h' ? 'h' : 'v', src: tile.art?.src ?? null, srcSm: tile.art?.srcSm ?? null, ratio: [tile.ratio[0]!, tile.ratio[1]!], sky: /^#[0-9a-f]{6}$/i.test(tile.sky) ? tile.sky : '#fcc15e', pins };
}

const MOTIONS: readonly string[] = ['float', 'sway', 'blink', 'hop', 'none'];
const isPoint = (value: unknown): value is [number, number] => Array.isArray(value) && value.length >= 2 && Number.isFinite(value[0]) && Number.isFinite(value[1]);

export function toScene(view: CustomWorldView): Scene | null {
  const rooms: RoomSpec[] = [];
  for (const room of view.scene?.rooms ?? []) {
    const slots = (room.slots ?? []).filter(isPoint).map(([x, y]) => [x, y] as const);
    if (slots.length === 0 || !isPoint(room.chest) || !Array.isArray(room.sky) || room.sky.length < 3) continue;
    rooms.push({
      id: room.id,
      ...(room.name ? { name: room.name } : {}),
      sky: skyCss(room.sky),
      ...(room.art ? { art: room.art } : {}),
      stickers: true,
      objects: (room.objects ?? []).map((object) => ({ ...object, motion: (MOTIONS.includes(object.motion) ? object.motion : 'none') as Motion })),
      slots,
      chest: [room.chest[0], room.chest[1]],
    });
  }
  return rooms.length > 0 ? { rooms } : null;
}

/**
 * Cảnh thế giới riêng của khoá. `customWorld` null (khoá không gắn, hay thế giới chưa xuất bản hay đã lưu trữ) thì không tải gì và bản đồ dùng cảnh mẫu. Khoá query có `version`: thế giới được
 * xuất bản lại thì khoá mới tải bản mới (api trả ETag, nên tải lại khi chưa đổi chỉ là 304). Lỗi (404 do thế giới vừa bị ẩn, mất mạng) thì `scene` null và bản đồ rơi về cảnh mẫu.
 */
export function useCustomWorld(customWorld: { id?: string; version?: number } | undefined): { scene: Scene | null; trail: TrailSpec | null; pending: boolean } {
  const id = customWorld?.id;
  const query = useQuery({
    queryKey: ['student', 'world', id, customWorld?.version],
    queryFn: () => api.get<CustomWorldView>(`/api/student/worlds/${id}`),
    enabled: !!id,
    staleTime: Infinity,
    retry: 1,
  });
  return { scene: query.data ? toScene(query.data) : null, trail: query.data ? toTrail(query.data) : null, pending: !!id && query.isPending };
}
