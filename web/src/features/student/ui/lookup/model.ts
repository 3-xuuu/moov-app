/**
 * Bôi đen để tra từ / dịch: phần thuần (không đụng DOM, chạy được bằng `node --test`, xem `scripts/lookup.test.mjs`).
 * Giới hạn khớp api (`LookupService`, `LookupSpeechService`): chữ 2.000 ký tự, ngữ cảnh 500, nghe 40.
 */
export const MAX_TEXT = 2_000;
/** Dài hơn thì không có nút nghe: mỗi ký tự đọc ở server tính vào hạn mức Google của Moov và vào tổng lượt miễn phí theo mã. */
export const MAX_SPEECH = 40;
const MAX_WORD = 40;
const CONTEXT_SIDE = 230;

/** Ngôn ngữ đích ai-service nhận; tên viết bằng chính ngôn ngữ đó nên không dịch. */
export const TARGETS = [
  ['vi', 'Tiếng Việt'],
  ['en', 'English'],
  ['zh', '中文'],
  ['ja', '日本語'],
  ['ko', '한국어'],
  ['th', 'ไทย'],
  ['id', 'Bahasa Indonesia'],
  ['ms', 'Bahasa Melayu'],
  ['fr', 'Français'],
  ['es', 'Español'],
] as const;
export type Target = (typeof TARGETS)[number][0];
export const isTarget = (value: unknown): value is Target => TARGETS.some(([code]) => code === value);

/**
 * Em bôi chữ vốn đã ở ngôn ngữ đích thì dịch sang ngôn ngữ này: tiếng của em (ngôn ngữ giao diện `ui`), đích chính là tiếng đó thì tiếng Anh. Giao diện tiếng Anh giữ luật cũ: tiếng Việt.
 */
export const fallbackOf = (target: Target, ui: string): Target => {
  const home: Target = isTarget(ui) && ui !== 'en' ? ui : 'vi';
  return target === home ? 'en' : home;
};

/** Ngôn ngữ còn cho chọn: bỏ tiếng của chính chữ đang tra. `shown` (ngôn ngữ ô chọn đang hiện) luôn được giữ. */
export const choicesFor = (source: string | null | undefined, shown: Target) => TARGETS.filter(([code]) => code !== source || code === shown);

export type Mode = 'word' | 'text';

/** Gộp khoảng trắng trong dòng, giữ ngắt đoạn, bỏ dấu ngắt câu thừa ở hai đầu. Dấu có nghĩa ở lại: "?" cuối câu, "-5", ngoặc. */
export function cleanSelection(raw: string): string {
  return raw
    .normalize('NFC')
    .replace(/\r\n?/g, '\n')
    .split('\n')
    .map((line) => line.replace(/\s+/g, ' ').trim())
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .replace(/^[\s,;:!?…]+|[\s,;:]+$/gu, '');
}

/** Chữ của một từ: bỏ hết dấu câu, ký hiệu ở hai đầu, trừ "+" và "#" dính ngay sau từ (C++, C#). */
const bareWord = (text: string) => /[\p{L}\p{N}](?:.*[\p{L}\p{N}\p{M}])?[+#]*/su.exec(text)?.[0] ?? '';

/** Một từ thì tra từ điển, nhiều từ thì dịch. `Intl.Segmenter` tách được cả tiếng Trung, Nhật, Thái (không có dấu cách). */
export function modeOf(text: string): Mode {
  if (text.length > MAX_WORD) return 'text';
  const words =
    typeof Intl !== 'undefined' && 'Segmenter' in Intl
      ? [...new Intl.Segmenter(undefined, { granularity: 'word' }).segment(text)].filter((part) => part.isWordLike).length
      : text.split(/\s+/).filter(Boolean).length;
  return words === 1 ? 'word' : 'text';
}

/** @returns null khi không có gì để tra (rỗng, chỉ số, dấu câu, emoji) */
export function classify(raw: string): { text: string; mode: Mode; tooLong: boolean } | null {
  const full = cleanSelection(raw);
  if (!/\p{L}/u.test(full)) return null;
  const word = bareWord(full);
  const mode = modeOf(word);
  const text = mode === 'word' ? word : full;
  return { text, mode, tooLong: text.length > MAX_TEXT };
}

/** Khoảng ±230 ký tự quanh từ đang chọn trong chữ của khối chứa nó (tối đa 500); rỗng thì không gửi. */
export function contextAround(block: string, at: number, length: number): string | undefined {
  const cut = block.slice(Math.max(0, at - CONTEXT_SIDE), at + Math.min(length, MAX_WORD) + CONTEXT_SIDE);
  return cut.replace(/^[\uDC00-\uDFFF]|[\uD800-\uDBFF]$/g, '').replace(/\s+/g, ' ').trim() || undefined;
}

export type Box = { left: number; top: number; bottom: number };
const EDGE = 8;

/**
 * Góc trên trái của popup. Chuột: dưới vùng chọn, không đủ chỗ thì trên. Cảm ứng: luôn dưới và cách 48px, vì menu chọn chữ của máy thường nằm phía trên. Luôn cách mép màn hình 8px.
 * `first`, `last`: dòng đầu và dòng cuối của vùng chọn.
 */
export function place(first: Box, last: Box, popup: { width: number; height: number }, screen: { width: number; height: number }, coarse: boolean): { left: number; top: number } {
  const clamp = (value: number, size: number, total: number) => Math.max(EDGE, Math.min(value, total - size - EDGE));
  const gap = coarse ? 48 : EDGE;
  const below = last.bottom + gap;
  const above = first.top - gap - popup.height;
  const useAbove = !coarse && below + popup.height + EDGE > screen.height && above >= EDGE;
  return { left: clamp(last.left, popup.width, screen.width), top: clamp(useAbove ? above : below, popup.height, screen.height) };
}

/** Kết quả đã tra trong trang này; đầy thì bỏ mục lâu không dùng nhất. */
export class ResultCache<T> {
  private readonly map = new Map<string, T>();
  private readonly max: number;

  constructor(max: number) {
    this.max = max;
  }

  get(key: string): T | undefined {
    const value = this.map.get(key);
    if (value !== undefined) {
      this.map.delete(key);
      this.map.set(key, value);
    }
    return value;
  }

  delete(key: string) {
    this.map.delete(key);
  }

  set(key: string, value: T) {
    this.map.delete(key);
    this.map.set(key, value);
    if (this.map.size > this.max) this.map.delete(this.map.keys().next().value!);
  }
}

/** Lỗi thành việc phải làm. `sameRequest`: gửi lại CÙNG `requestId` (không biết api đã nhận chưa) để không bị tính hai lần. */
export type Failure = { kind: 'off' } | { kind: 'expired' } | { kind: 'pay' } | { kind: 'broke' } | { kind: 'cap' } | { kind: 'retry'; sameRequest: boolean };

/** Chưa biết api đã ghi lượt chưa, hoặc bị từ chối TRƯỚC khi tới bước tra (phiên, thiết bị): mã cũ vẫn dùng được. */
const UNSETTLED = new Set(['NETWORK', 'INTERNAL_ERROR', 'AI_REQUEST_PENDING', 'UNAUTHENTICATED', 'OTHER_DEVICE_ACTIVE', 'DEVICE_NOT_REGISTERED']);

export function failureOf(code: string): Failure {
  switch (code) {
    case 'AI_UNAVAILABLE':
    case 'AI_OFF':
    case 'AI_NOT_ALLOWED':
      return { kind: 'off' };
    case 'ENROLLMENT_EXPIRED':
      return { kind: 'expired' };
    case 'LOOKUP_NEEDS_PAYMENT':
      return { kind: 'pay' };
    case 'AI_CREDIT_INSUFFICIENT':
      return { kind: 'broke' };
    case 'LOOKUP_DAILY_CAP':
      return { kind: 'cap' };
    default:
      return { kind: 'retry', sameRequest: UNSETTLED.has(code) || code.startsWith('HTTP_5') };
  }
}
