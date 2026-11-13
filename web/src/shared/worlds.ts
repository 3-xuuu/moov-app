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
