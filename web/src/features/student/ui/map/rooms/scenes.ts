import type { WorldSlug } from '@/shared/worlds';

/**
 * Gói cảnh của bản đồ phòng (C7): mỗi thế giới có một danh sách phòng, mỗi phòng một ảnh nền AI (`art`, do chủ dự án duyệt từng phòng; sinh lại thì thay file cùng tên). Đồ vật trang trí bị ẩn khi phòng có `art`, chỉ còn đồ vật giấu món sưu tầm (icon 3D tạm). Phòng không có `art` (chưa dùng) dựng từ nền chuyển màu và `image` (lát ảnh bản đồ thế giới).
 * Toạ độ là điểm ảnh của khung thiết kế {@link ROOM_W}×{@link ROOM_H}; bộ máy co khung theo bề ngang màn hình.
 */
export const ROOM_W = 360;
export const ROOM_H = 540;
/** Số bài tối đa trong một phòng (một đoạn của chặng). Chặng dài hơn thì nối thêm đoạn (cùng phòng, lật gương). */
export const SLOTS_PER_ROOM = 6;

export type Motion = 'float' | 'sway' | 'blink' | 'hop';

/** Đồ vật trong phòng: chạm thì nảy lên và có tiếng; `collectible` là khoá món sưu tầm giấu ở đó (chỉ một đồ vật mỗi phòng). */
export type SceneObject = { id: string; src: string; x: number; y: number; w: number; motion: Motion; collectible?: string };

export type RoomSpec = {
  id: string;
  /** Nền chuyển màu (CSS `background`) của phòng. */
  sky: string;
  /** Ảnh phòng thật (ảnh AI do chủ dự án duyệt): bản 720×1080 và bản `-sm` 360×540 trong `public/site/rooms/<thế giới>/`. Có thì thay cho `image`, và đồ vật trang trí tạm bị ẩn (chỉ còn đồ vật giấu món sưu tầm). */
  art?: { src: string; srcSm: string };
  /** Lát ảnh bản đồ phủ lên nền chuyển màu, dùng TẠM khi phòng chưa có `art`: `src` trong `public/site`, `position` là `background-position`. Tải khi phòng gần màn hình. */
  image?: { src: string; position: string; size: string };
  objects: readonly SceneObject[];
  /** Chỗ đặt bài (từ dưới lên), tối đa {@link SLOTS_PER_ROOM}. */
  slots: readonly (readonly [number, number])[];
  /** Chỗ rương cuối chặng. */
  chest: readonly [number, number];
};

export type Scene = { rooms: readonly RoomSpec[] };

const SLOTS = [
  [96, 462],
  [250, 410],
  [112, 340],
  [252, 282],
  [112, 224],
  [236, 166],
] as const;

const CHEST = [180, 92] as const;

const room = (id: string, sky: string, position: string, objects: readonly SceneObject[]): RoomSpec => ({
  id,
  sky,
  art: { src: `/site/rooms/castle/${id}.webp`, srcSm: `/site/rooms/castle/${id}-sm.webp` },
  image: { src: '/site/world-map-castle-sm.webp', position, size: '260% auto' },
  objects,
  slots: SLOTS,
  chest: CHEST,
});

/** Lâu Đài Cổ Tích (plan C7): cổng, sân trong, đại sảnh, thư viện phép thuật, bếp kẹo, vườn cầu vồng, tháp chuông, phòng ngai vàng. */
const CASTLE: Scene = {
  rooms: [
    room('gate', 'linear-gradient(180deg,#9fd8ff 0%,#e6f4ff 55%,#9bd27a 100%)', '8% 88%', [
      { id: 'cloud', src: '/site/icon-star.webp', x: 280, y: 40, w: 48, motion: 'float' },
      { id: 'flag', src: '/site/icon-quests.webp', x: 20, y: 240, w: 56, motion: 'sway' },
      { id: 'coin', src: '/site/icon-coin.webp', x: 290, y: 330, w: 40, motion: 'hop' },
      { id: 'crown', src: '/site/badge-trophy.webp', x: 300, y: 470, w: 44, motion: 'blink', collectible: 'castle-crown' },
    ]),
    room('courtyard', 'linear-gradient(180deg,#c7e9ff 0%,#fff2d6 60%,#c9e5a1 100%)', '30% 72%', [
      { id: 'star', src: '/site/icon-star.webp', x: 30, y: 60, w: 40, motion: 'float' },
      { id: 'gem', src: '/site/icon-gem.webp', x: 292, y: 210, w: 40, motion: 'blink' },
      { id: 'banner', src: '/site/icon-quests.webp', x: 14, y: 360, w: 52, motion: 'sway' },
      { id: 'key', src: '/site/icon-coin.webp', x: 20, y: 470, w: 40, motion: 'hop', collectible: 'castle-key' },
    ]),
    room('hall', 'linear-gradient(180deg,#e9d6ff 0%,#fbe9f6 60%,#f0c9e6 100%)', '55% 62%', [
      { id: 'star', src: '/site/icon-star.webp', x: 290, y: 50, w: 44, motion: 'float' },
      { id: 'chest', src: '/site/chest.webp', x: 16, y: 300, w: 60, motion: 'sway' },
      { id: 'gem', src: '/site/icon-gem.webp', x: 296, y: 380, w: 38, motion: 'blink' },
      { id: 'throne', src: '/site/chest.webp', x: 298, y: 470, w: 44, motion: 'hop', collectible: 'castle-throne' },
    ]),
    room('library', 'linear-gradient(180deg,#d9d0ff 0%,#efe6ff 55%,#cdb8f4 100%)', '40% 48%', [
      { id: 'book1', src: '/site/icon-vocab.webp', x: 24, y: 110, w: 54, motion: 'float' },
      { id: 'star', src: '/site/icon-star.webp', x: 294, y: 100, w: 36, motion: 'blink' },
      { id: 'book2', src: '/site/icon-vocab.webp', x: 292, y: 330, w: 50, motion: 'sway' },
      { id: 'book', src: '/site/icon-vocab.webp', x: 14, y: 470, w: 46, motion: 'hop', collectible: 'castle-book' },
    ]),
    room('kitchen', 'linear-gradient(180deg,#ffe3ef 0%,#fff3d9 55%,#ffc9a8 100%)', '62% 52%', [
      { id: 'gift', src: '/site/icon-gift.webp', x: 22, y: 90, w: 52, motion: 'sway' },
      { id: 'coin', src: '/site/icon-coin.webp', x: 296, y: 150, w: 38, motion: 'hop' },
      { id: 'star', src: '/site/icon-star.webp', x: 18, y: 330, w: 36, motion: 'float' },
      { id: 'candy', src: '/site/icon-gift.webp', x: 300, y: 470, w: 44, motion: 'blink', collectible: 'castle-candy' },
    ]),
    room('garden', 'linear-gradient(180deg,#bdf0ff 0%,#e5ffe9 55%,#a6e08a 100%)', '78% 40%', [
      { id: 'gem', src: '/site/icon-gem.webp', x: 28, y: 70, w: 42, motion: 'blink' },
      { id: 'star', src: '/site/icon-star.webp', x: 290, y: 60, w: 44, motion: 'float' },
      { id: 'coin', src: '/site/icon-coin.webp', x: 20, y: 380, w: 38, motion: 'hop' },
      { id: 'rainbow', src: '/site/icon-gem.webp', x: 294, y: 360, w: 46, motion: 'sway', collectible: 'castle-rainbow' },
    ]),
    room('tower', 'linear-gradient(180deg,#8fb5ff 0%,#cfe0ff 55%,#a9c4f5 100%)', '70% 26%', [
      { id: 'star', src: '/site/icon-star.webp', x: 24, y: 40, w: 44, motion: 'float' },
      { id: 'energy', src: '/site/badge-energy.webp', x: 290, y: 200, w: 40, motion: 'blink' },
      { id: 'gem', src: '/site/icon-gem.webp', x: 20, y: 300, w: 38, motion: 'blink' },
      { id: 'bell', src: '/site/badge-energy.webp', x: 296, y: 470, w: 44, motion: 'sway', collectible: 'castle-bell' },
    ]),
    room('throne-room', 'linear-gradient(180deg,#ffe48a 0%,#fff3c4 55%,#f5c76b 100%)', '50% 14%', [
      { id: 'star1', src: '/site/icon-star.webp', x: 28, y: 50, w: 46, motion: 'float' },
      { id: 'star2', src: '/site/icon-star.webp', x: 286, y: 70, w: 40, motion: 'blink' },
      { id: 'trophy', src: '/site/badge-trophy.webp', x: 20, y: 380, w: 52, motion: 'sway' },
      { id: 'star', src: '/site/icon-star.webp', x: 298, y: 470, w: 44, motion: 'hop', collectible: 'castle-star' },
    ]),
  ],
};


/**
 * Đồ vật giấu món sưu tầm của gói cảnh AI: chưa có hình riêng từng món nên mọi món dùng cùng một icon "quà bí mật" (không dùng cúp, đá quý... vì tên món không khớp hình). Đứng sát mép phải, xa chỗ đặt bài
 * ({@link SLOTS}) và rương; ở đoạn lật gương thì sang mép trái, cũng xa vì cả bài lẫn đồ vật cùng lật. `e2e/rooms.spec.ts` kiểm khoảng cách.
 */
const COLLECT_ICON = '/site/icon-gift.webp';
const COLLECT_MOTIONS = ['blink', 'hop', 'sway', 'float', 'blink', 'hop', 'sway', 'float'] as const;
const COLLECT_POS = [[300, 470], [298, 330], [300, 200], [298, 470], [300, 330], [298, 200], [300, 470], [298, 330]] as const;
/** Số phòng tối đa mỗi gói cảnh AI (= số món sưu tầm mỗi thế giới ở `Collectibles.CATALOG`). */
const MAX_ART_ROOMS = COLLECT_POS.length;

/** Gói cảnh chỉ gồm ảnh nền AI (plan C7): mỗi phòng một ảnh `<thế giới>/<tên>.webp`, đồ vật duy nhất là món sưu tầm `<thế giới>-<số phòng>`; id phòng là `<thế giới>-<tên>` (tên hiển thị ở i18n `student.map.rooms.names`). */
function artScene(world: string, sky: readonly [string, string, string], names: readonly string[]): Scene {
  if (names.length > MAX_ART_ROOMS) throw new Error(`Gói cảnh ${world} có ${names.length} phòng, tối đa ${MAX_ART_ROOMS} (mỗi phòng một món sưu tầm)`);
  const gradient = `linear-gradient(180deg,${sky[0]} 0%,${sky[1]} 55%,${sky[2]} 100%)`;
  return {
    rooms: names.map((name, i) => ({
      id: `${world}-${name}`,
      sky: gradient,
      art: { src: `/site/rooms/${world}/${name}.webp`, srcSm: `/site/rooms/${world}/${name}-sm.webp` },
      objects: [{ id: 'find', src: COLLECT_ICON, x: COLLECT_POS[i][0], y: COLLECT_POS[i][1], w: 44, motion: COLLECT_MOTIONS[i], collectible: `${world}-${i + 1}` }],
      slots: SLOTS,
      chest: CHEST,
    })),
  };
}

/** sky: 8 phòng có ảnh AI; món sưu tầm `sky-1..8` theo thứ tự phòng. */
const SKY: Scene = artScene('sky', ['#9fd8ff', '#e6f4ff', '#cfeaff'], ['launch', 'island', 'rainbow', 'flowers', 'wind', 'clock', 'stars', 'paradise']);

/** jungle: 8 phòng có ảnh AI; món sưu tầm `jungle-1..8` theo thứ tự phòng. */
const JUNGLE: Scene = artScene('jungle', ['#bff0b0', '#e8ffd9', '#8fd16a'], ['edge', 'bridge', 'waterfall', 'cave', 'treehouse', 'lotus', 'temple', 'treasure']);

/** ocean: 8 phòng có ảnh AI; món sưu tầm `ocean-1..8` theo thứ tự phòng. */
const OCEAN: Scene = artScene('ocean', ['#a8e6ff', '#d9f6ff', '#5cc3e8'], ['beach', 'coral', 'kelp', 'wreck', 'jelly', 'shell', 'palace', 'pearl']);

/** pyramid: 8 phòng có ảnh AI; món sưu tầm `pyramid-1..8` theo thứ tự phòng. */
const PYRAMID: Scene = artScene('pyramid', ['#ffe9b0', '#fff4d6', '#f2c777'], ['camp', 'oasis', 'market', 'hall', 'mirror', 'tomb', 'observatory', 'treasure']);

/** space: 8 phòng có ảnh AI; món sưu tầm `space-1..8` theo thứ tự phòng. */
const SPACE: Scene = artScene('space', ['#1c1b4d', '#2b2a73', '#0e1033'], ['pad', 'cabin', 'garden', 'radar', 'moon', 'belt', 'nebula', 'command']);

/** robot: 8 phòng có ảnh AI; món sưu tầm `robot-1..8` theo thứ tự phòng. */
const ROBOT: Scene = artScene('robot', ['#cfe6ff', '#eef6ff', '#9db9d6'], ['gate', 'workshop', 'rail', 'control', 'gears', 'antenna', 'data', 'core']);

/** ice: 8 phòng có ảnh AI; món sưu tầm `ice-1..8` theo thứ tự phòng. */
const ICE: Scene = artScene('ice', ['#d6ecff', '#f2f9ff', '#b9d9f5'], ['shore', 'cave', 'lake', 'village', 'bridge', 'observatory', 'castle', 'throne']);

/** Cả 8 thế giới đều có gói cảnh (bản đồ phòng); `LessonPath` còn là đường học trên máy tính và là phương án dự phòng. */
export const SCENES: Partial<Record<WorldSlug, Scene>> = { sky: SKY, jungle: JUNGLE, ocean: OCEAN, pyramid: PYRAMID, space: SPACE, robot: ROBOT, ice: ICE, castle: CASTLE };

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
