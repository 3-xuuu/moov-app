/**
 * Hai chữ đầu cho avatar không có ảnh. Chỉ tính từ bắt đầu bằng chữ cái hay chữ số ("Cô Hoa (Demo)" không ra "H(").
 * `first`: hai từ đầu (tên trung tâm: "Anh ngữ Sao Mai" ra "AN"). `last`: hai từ cuối (tên người Việt gọi theo tên:
 * "Hoàng Thảo" ra "HT"). Một từ thì hai ký tự đầu của nó. Đếm theo ký tự (Array.from), không theo đơn vị UTF-16.
 */
export function initials(name: string, from: 'first' | 'last' = 'first'): string {
  const words = name.trim().split(/\s+/).filter((word) => /^[\p{L}\p{N}]/u.test(word));
  const first = (word: string) => Array.from(word)[0] ?? '';
  if (words.length === 0) return '';
  if (words.length === 1) return Array.from(words[0]).slice(0, 2).join('').toLocaleUpperCase();
  const pair = from === 'first' ? words.slice(0, 2) : words.slice(-2);
  return pair.map(first).join('').toLocaleUpperCase();
}
