/** Phần thuần của "tạo âm thanh nhiều bài nghe": tình trạng từng bài và số code cần (chạy được bằng `node --test`, xem `scripts/listening-bulk.test.mjs`). */

/**
 * `missing` chưa có âm thanh, `stale` lời băng đã sửa sau khi tạo bằng AI, `ready` đã khớp, `own` đang dùng file của thầy cô, `empty` chưa có lời băng (hay còn dòng trống).
 */
export type AudioState = 'missing' | 'stale' | 'ready' | 'own' | 'empty';

export function audioState(item: { lines: { text: string }[]; mediaId: string | null; savedHash: string | null; hash: string }): AudioState {
  if (item.mediaId && item.savedHash === null) return 'own';
  if (item.lines.length === 0 || item.lines.some((line) => line.text.trim() === '')) return 'empty';
  if (!item.mediaId) return 'missing';
  return item.savedHash === item.hash ? 'ready' : 'stale';
}

/** Chỉ bài chưa có hay đã cũ mới tạo được ở đây; bài dùng file của thầy cô thì mở bài để đổi. */
export const canCreate = (state: AudioState): boolean => state === 'missing' || state === 'stale';

/** Số code phải trả cho `chars` ký tự khi gói còn `leftover`: cùng cách với `ReadAloudOrders.Price` của api. Tạo lần lượt nên phần dư của bài trước dùng cho bài sau. */
export function creditsFor(chars: number, leftover: number, charsPerCredit: number): number {
  const short = Math.max(0, chars - Math.max(0, leftover));
  return short === 0 ? 0 : Math.ceil(short / Math.max(1, charsPerCredit));
}
