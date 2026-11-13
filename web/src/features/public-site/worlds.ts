import { findWorld, WORLDS, worldMap, worldMapImg, type WorldInfo } from '@/shared/worlds';

/**
 * Dữ liệu thế giới riêng của trang công khai (bản đồ, hành tinh trang trí thẻ trung tâm). Danh sách tám thế giới nằm ở
 * `shared/worlds.ts`, dùng chung với app học sinh. `slug` cũng là khoá ở `site.worlds` (giới thiệu, khoá mẫu) và đường dẫn.
 */
export { findWorld, WORLDS, worldMap, worldMapImg, type WorldInfo };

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
