/**
 * Tám thế giới học (thư viện thế giới V0-05 của Figma v3), dùng chung cho trang công khai và app học sinh.
 * `slug` khớp ràng buộc `ck_courses_world` của api (V27): thêm thế giới thì sửa cả hai nơi. `key` là khoá chữ tên thế giới
 * ở `site.home` (trang công khai); app học sinh đọc tên theo `slug` ở `student.worlds`.
 */
export const WORLDS = [
  { key: 'world1', slug: 'sky', planet: 'planet-sky' },
  { key: 'world2', slug: 'jungle', planet: 'planet-jungle' },
  { key: 'world3', slug: 'ocean', planet: 'planet-ocean' },
  { key: 'world4', slug: 'pyramid', planet: 'planet-desert' },
  { key: 'world5', slug: 'space', planet: 'planet-space' },
  { key: 'world6', slug: 'robot', planet: 'planet-robot' },
  { key: 'world7', slug: 'ice', planet: 'planet-ice' },
  { key: 'world8', slug: 'castle', planet: 'planet-castle' },
] as const;

export type WorldInfo = (typeof WORLDS)[number];
export type WorldSlug = WorldInfo['slug'];

export function findWorld(slug: string): WorldInfo | undefined {
  return WORLDS.find((world) => world.slug === slug);
}

/** Ảnh hành tinh của thế giới (`public/site/planet-*.webp`). */
export function planetImage(world: WorldInfo): string {
  return `/site/${world.planet}.webp`;
}

/** Ảnh bản đồ 16:9 của thế giới (`public/site/world-map-<slug>.webp`, 1280x720, chuyển từ `docs/design/assets/map-*.jpg`). */
export function worldMap(world: WorldInfo): string {
  return `/site/world-map-${world.slug}.webp`;
}

/**
 * Thuộc tính `<img>` của bản đồ: bản 960px (`-sm`) cho màn hẹp, bản đầy đủ cho màn rộng. Ảnh đầy đủ nặng 300–500KB, trên
 * điện thoại tải nó làm LCP của trang thế giới hơn 5 giây. Mọi chỗ dùng bản đồ của một thế giới dùng CÙNG bộ thuộc tính
 * này để trình duyệt chọn một file và tải một lần.
 */
export function worldMapImg(world: WorldInfo): { src: string; srcSet: string; sizes: string } {
  const full = worldMap(world);
  return { src: full, srcSet: `${full.replace('.webp', '-sm.webp')} 960w, ${full} 1536w`, sizes: '(min-width: 1024px) 1280px, 100vw' };
}

/**
 * Thế giới của một khoá học trong app học sinh: thế giới trung tâm chọn ở Studio (`courses.world`, đọc từ bản đã xuất bản),
 * hoặc khi chưa chọn thì một thế giới cố định băm từ id khoá. Băm chứ không ngẫu nhiên: cùng khoá luôn ra cùng hành tinh ở
 * trang chủ, bản đồ và mọi lần mở lại.
 */
export function worldOfCourse(courseId: string, world: string | null | undefined): WorldInfo {
  const chosen = world ? findWorld(world) : undefined;
  if (chosen) return chosen;
  const hash = Array.from(courseId).reduce((sum, char) => (sum * 31 + char.charCodeAt(0)) >>> 0, 7);
  return WORLDS[hash % WORLDS.length];
}

/** Nền gradient của thẻ thế giới trong quản trị (Figma v3 `.lib-*`), để hành tinh không nổi trên nền trắng. Tailwind cần thấy nguyên chuỗi class. */
export const WORLD_BACKDROP: Record<WorldSlug, string> = {
  sky: 'from-[#bfe3ff] to-[#fbe7f3]',
  jungle: 'from-[#c9f2c6] to-[#f3f9d2]',
  ocean: 'from-[#a7ecf5] to-[#d8f0ff]',
  pyramid: 'from-[#ffe7b0] to-[#fff3dc]',
  space: 'from-[#1f2a6e] to-[#3b2a8c]',
  robot: 'from-[#1c3f8a] to-[#0b1f44]',
  ice: 'from-[#d6ecff] to-[#f2f8ff]',
  castle: 'from-[#f6d9f2] to-[#efe3ff]',
};

/**
 * Bảng màu phẳng của bản đồ khoá học theo thế giới (app học sinh, kiểu đường học: mỗi chặng một khối màu, các bài uốn lượn trên
 * đường nối). `bg` là nền trang, `main` là màu chặng đang học và phần đường đã đi, `edge` là gờ dưới của nút, `soft` là phần
 * đường chưa đi. Chữ trắng trên `main` đạt tương phản 4,5:1 ở cả tám màu.
 */
export const WORLD_MAP_THEME: Record<WorldSlug, { bg: string; main: string; edge: string; soft: string }> = {
  sky: { bg: '#eaf5ff', main: '#2f86d6', edge: '#1f5f9e', soft: '#cfe4f8' },
  jungle: { bg: '#ecf8e6', main: '#2f8f3f', edge: '#1f6a2c', soft: '#cdebc4' },
  ocean: { bg: '#e3f7fb', main: '#0f8aa3', edge: '#0a6578', soft: '#bfe9f1' },
  pyramid: { bg: '#fff4de', main: '#b9741a', edge: '#845010', soft: '#f6dfb5' },
  space: { bg: '#eeeafc', main: '#5b3fc4', edge: '#412c92', soft: '#d6cdf5' },
  robot: { bg: '#e8eefa', main: '#2559b8', edge: '#18408a', soft: '#c9d8f2' },
  ice: { bg: '#ebf6ff', main: '#2b87b8', edge: '#1d6188', soft: '#c6e2f3' },
  castle: { bg: '#f7ebfb', main: '#9a4fb5', edge: '#70387f', soft: '#e8cff2' },
};
