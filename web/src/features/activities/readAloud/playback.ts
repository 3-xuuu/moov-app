/**
 * Phần thuần (không React, không trình duyệt) của bộ phát đọc to (K8): hàng đợi tự đọc, bộ đếm giờ canh `speechSynthesis` và bộ nhớ đệm blob có trần.
 * Tách riêng để kiểm bằng `node --test` (scripts/read-aloud.test.mjs) mà không cần trình duyệt.
 */

/**
 * Đọc lần lượt các đoạn. `play` trả true nếu đoạn đọc xong TỰ NHIÊN, false nếu bị cắt (em bấm đoạn khác hay bấm dừng): hàng đợi dừng NGAY, không đọc đoạn kế
 * (nếu đọc tiếp thì lựa chọn của em bị cắt giữa chừng). `cancelled` kiểm trước mỗi đoạn (rời bài).
 *
 * @returns số đoạn đã đọc xong tự nhiên
 */
export async function playQueue<T>(items: readonly T[], play: (item: T) => Promise<boolean>, cancelled: () => boolean): Promise<number> {
  let done = 0;
  for (const item of items) {
    if (cancelled()) break;
    if (!(await play(item))) break;
    done++;
  }
  return done;
}

/**
 * Thời gian chờ tối đa cho giọng của máy đọc xong một đoạn: `speechSynthesis` ở một số trình duyệt không bắn `onend` (tab nền, giọng tải lỗi), nên nút loa kẹt "đang đọc" và hàng đợi đứng.
 * Tính theo độ dài chữ (khoảng 70 ms mỗi ký tự ở tốc độ thường, nhân 2 cho giọng chậm) cộng 4 giây khởi động; không dưới 5 giây.
 */
export function speechWatchdogMs(text: string): number {
  return Math.max(5_000, 4_000 + text.length * 150);
}

/**
 * Bộ nhớ đệm blob URL có trần (mỗi file tới 5 MiB nằm trong bộ nhớ cho tới khi `revoke`): bỏ file dùng lâu nhất khi vượt `max`, KHÔNG bỏ file đang phát (`inUse`).
 * Bộ nhớ đệm lâu dài là của service worker; đây chỉ để bấm lại cùng đoạn không phải tải lại.
 */
export class BlobCache {
  private readonly entries = new Map<string, string>();
  private readonly max: number;
  private readonly revoke: (url: string) => void;

  // Không dùng "parameter properties" của TypeScript: Node chạy test bằng cách bỏ kiểu (type stripping) không hiểu cú pháp đó.
  constructor(max: number, revoke: (url: string) => void) {
    this.max = max;
    this.revoke = revoke;
  }

  get size(): number {
    return this.entries.size;
  }

  /** Lấy và đánh dấu vừa dùng. */
  get(key: string): string | undefined {
    const url = this.entries.get(key);
    if (url !== undefined) {
      this.entries.delete(key);
      this.entries.set(key, url);
    }
    return url;
  }

  set(key: string, url: string, inUse: (url: string) => boolean = () => false): void {
    const old = this.entries.get(key);
    if (old !== undefined && old !== url) this.revoke(old);
    this.entries.delete(key);
    this.entries.set(key, url);
    for (const [oldKey, oldUrl] of this.entries) {
      if (this.entries.size <= this.max) break;
      if (oldKey === key || inUse(oldUrl)) continue;
      this.entries.delete(oldKey);
      this.revoke(oldUrl);
    }
  }

  /** Giải phóng mọi file (trừ file đang phát), khi rời màn học. */
  clear(inUse: (url: string) => boolean = () => false): void {
    for (const [key, url] of this.entries) {
      if (inUse(url)) continue;
      this.entries.delete(key);
      this.revoke(url);
    }
  }
}
