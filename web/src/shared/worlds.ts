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
