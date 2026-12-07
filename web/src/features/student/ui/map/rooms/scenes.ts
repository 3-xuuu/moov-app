import type { WorldSlug } from '@/shared/worlds';
import castle from './templates/castle.json';
import ice from './templates/ice.json';
import jungle from './templates/jungle.json';
import ocean from './templates/ocean.json';
import pyramid from './templates/pyramid.json';
import robot from './templates/robot.json';
import sky from './templates/sky.json';
import space from './templates/space.json';

/**
 * Gói cảnh của bản đồ phòng (C7): mỗi thế giới có một danh sách phòng, mỗi phòng một ảnh nền AI (`art`, do chủ dự án duyệt từng phòng; sinh lại thì thay file cùng tên). Đồ vật trang trí bị ẩn khi phòng có `art`, chỉ còn đồ vật giấu món sưu tầm (icon 3D tạm). Phòng không có `art` (chưa dùng) dựng từ nền chuyển màu và `image` (lát ảnh bản đồ thế giới).
 * Toạ độ là điểm ảnh của khung thiết kế {@link ROOM_W}×{@link ROOM_H}; bộ máy co khung theo bề ngang màn hình.
 */
export const ROOM_W = 360;
export const ROOM_H = 540;
/** Số bài tối đa trong một phòng (một đoạn của chặng). Chặng dài hơn thì nối thêm đoạn (cùng phòng, lật gương). */
export const SLOTS_PER_ROOM = 6;

export type Motion = 'float' | 'sway' | 'blink' | 'hop' | 'none';

/** Đồ vật trong phòng: chạm thì nảy lên và có tiếng; `collectible` là khoá món sưu tầm giấu ở đó (chỉ một đồ vật mỗi phòng). */
export type SceneObject = { id: string; src: string; x: number; y: number; w: number; motion: Motion; collectible?: string };

export type RoomSpec = {
  id: string;
  /** Tên phòng do trung tâm đặt (thế giới riêng). Không có thì tên theo `id` ở i18n `student.map.rooms.names` (8 thế giới Moov). */
  name?: string;
  /** Nền chuyển màu (CSS `background`) của phòng. */
  sky: string;
  /** Ảnh phòng thật: bản 720×1080 và bản `-sm` 360×540 (ảnh AI của Moov trong `public/site/rooms/<thế giới>/`, hay ảnh trung tâm tải lên). Không có thì chỉ còn nền màu. */
  art?: { src: string; srcSm: string };
  /**
   * Đồ vật trang trí hiện cả khi phòng có ảnh. Mẫu Moov: false (ảnh AI đã có sẵn đồ trang trí, chỉ đồ vật giấu món sưu tầm được vẽ); thế giới riêng: true (đồ vật là hình dán do trung tâm đặt lên ảnh).
   */
  stickers?: boolean;
  objects: readonly SceneObject[];
  /** Chỗ đặt bài (từ dưới lên), tối đa {@link SLOTS_PER_ROOM}. */
  slots: readonly (readonly [number, number])[];
  /** Chỗ rương cuối chặng. */
  chest: readonly [number, number];
};

export type Scene = { rooms: readonly RoomSpec[] };

/**
 * Mẫu cảnh của 8 thế giới Moov (Nhóm 9, W1): mỗi thế giới một file JSON ở `templates/<thế giới>.json`, y hệt bản của api (`api/src/main/resources/worlds/`, chép mẫu cho thế giới riêng của trung tâm;
 * `WorldTemplatesTest` kiểm hai bản giống từng byte). Trong file, ảnh là tham chiếu (`{moov: "castle/gate"}` là `/site/rooms/castle/gate.webp` và bản `-sm`; đồ vật `{moov: "icon-star"}` là
 * `/site/icon-star.webp`) và nền là 3 màu; {@link fromTemplate} đổi sang {@link RoomSpec}.
 *
 * Khác bản TS cũ: nền chuyển màu luôn dừng ở 55% (hai phòng Lâu Đài từng là 60%: chỉ thấy lúc ảnh phòng chưa tải), và bỏ lát ảnh bản đồ `image` tạm của Lâu Đài (bị `art` thay thế từ C7, không còn phòng nào dùng; W2 gỡ luôn trường này).
 */
type TemplateObject = { id: string; art: { moov: string }; x: number; y: number; w: number; motion: Motion; collectible?: string };
type TemplateRoom = {
  id: string;
  art: { moov: string };
  sky: readonly string[];
  objects: readonly TemplateObject[];
  slots: readonly (readonly number[])[];
  chest: readonly number[];
};
type Template = { rooms: readonly TemplateRoom[] };

/** Nền chuyển màu của phòng từ 3 màu `#rrggbb` (dừng ở 55%, như mọi mẫu). */
export const skyCss = (sky: readonly string[]): string => `linear-gradient(180deg,${sky[0]} 0%,${sky[1]} 55%,${sky[2]} 100%)`;

const point = (value: readonly number[]): readonly [number, number] => [value[0], value[1]];

function fromTemplate(template: Template): Scene {
  return {
    rooms: template.rooms.map((room) => ({
      id: room.id,
      sky: skyCss(room.sky),
      art: { src: `/site/rooms/${room.art.moov}.webp`, srcSm: `/site/rooms/${room.art.moov}-sm.webp` },
      objects: room.objects.map((object) => ({
        id: object.id,
        src: `/site/${object.art.moov}.webp`,
        x: object.x,
        y: object.y,
        w: object.w,
        motion: object.motion,
        ...(object.collectible ? { collectible: object.collectible } : {}),
      })),
      slots: room.slots.map(point),
      chest: point(room.chest),
    })),
  };
}

/** Cả 8 thế giới đều có gói cảnh (bản đồ phòng); `LessonPath` còn là đường học trên máy tính và là phương án dự phòng. */
export const SCENES: Partial<Record<WorldSlug, Scene>> = {
  sky: fromTemplate(sky as Template),
  jungle: fromTemplate(jungle as Template),
  ocean: fromTemplate(ocean as Template),
  pyramid: fromTemplate(pyramid as Template),
  space: fromTemplate(space as Template),
  robot: fromTemplate(robot as Template),
  ice: fromTemplate(ice as Template),
  castle: fromTemplate(castle as Template),
};

export const sceneOf = (slug: WorldSlug): Scene | undefined => SCENES[slug];

/** Hình của một món sưu tầm (album ở Hồ sơ): hình đồ vật giấu nó trong phòng; món chưa có hình riêng dùng ngôi sao. */
export function collectibleArt(key: string): string {
  for (const scene of Object.values(SCENES)) {
    for (const room of scene.rooms) {
      const object = room.objects.find((candidate) => candidate.collectible === key);
      if (object) return object.src;
    }
  }
  return '/site/icon-star.webp';
}
