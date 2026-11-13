/**
 * Tám thế giới học của trang công khai (thư viện thế giới V0-05 của Figma v3). Một mảng duy nhất cho dải cuộn ở trang chủ,
 * lưới ở /worlds và trang riêng /worlds/<slug>. `key` là khoá chữ ở `site.home` (tên, môn), `slug` là khoá ở `site.worlds`
 * (giới thiệu, khoá mẫu) và là đường dẫn. Api chưa gắn thế giới vào khoá học (plan mục "Web công khai", phần còn lại):
 * đây là nội dung giới thiệu, không phải dữ liệu thật của khoá.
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

export function findWorld(slug: string): WorldInfo | undefined {
  return WORLDS.find((world) => world.slug === slug);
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

/** Bỏ dấu tiếng Việt và hạ chữ thường để so từ khoá môn học ("Toán tư duy" khớp "toan"). */
function fold(text: string): string {
  return text.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'D').toLowerCase();
}

/** Từ khoá môn học (đã bỏ dấu) và các thế giới hợp với môn đó. Thứ tự là thứ tự ưu tiên khi trung tâm có nhiều môn. */
const SUBJECT_WORLDS: { keys: RegExp; slugs: string[] }[] = [
  { keys: /lap trinh|coding|\bcode\b|robot|tin hoc|scratch/, slugs: ['robot'] },
  { keys: /\btoan\b|\bmath/, slugs: ['pyramid'] },
  { keys: /khoa hoc|science|\bstem\b/, slugs: ['space'] },
  { keys: /ky nang|life skill/, slugs: ['castle', 'jungle'] },
  { keys: /\b(ielts|ket|pet|toeic)\b/, slugs: ['ice', 'castle'] },
  { keys: /tieng anh|\banh\b|english|cambridge|ngoai ngu|giao tiep/, slugs: ['sky', 'jungle', 'ocean'] },
];

/**
 * Hành tinh trang trí cho thẻ trung tâm ở danh bạ: chọn theo môn học trung tâm tự khai, không có môn khớp thì theo slug.
 * Chỉ để thẻ sinh động và gợi môn học; không nói trung tâm đó dùng thế giới này (api chưa gắn thế giới vào khoá).
 * Cùng trung tâm luôn ra cùng hành tinh (băm slug, không ngẫu nhiên) để trang render ở server và client giống nhau.
 */
export function worldForCenter(subjects: string[], slug: string): WorldInfo {
  const hash = Array.from(slug).reduce((sum, char) => (sum * 31 + char.charCodeAt(0)) >>> 0, 7);
  const text = fold(subjects.join(' '));
  const match = SUBJECT_WORLDS.find((entry) => entry.keys.test(text));
  const slugs = match ? match.slugs : WORLDS.map((world) => world.slug);
  return findWorld(slugs[hash % slugs.length]) ?? WORLDS[0];
}
