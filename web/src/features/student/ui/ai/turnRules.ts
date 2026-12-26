/**
 * Luật "lượt AI miễn phí trước, Kim cương sau" ở phía web: phần thuần (chạy được bằng `node --test`, xem `scripts/ai-turn.test.mjs`).
 * Api mới là bên quyết định; web chỉ đoán trước để biết nút có ghi giá không và có phải hỏi em không.
 */
export type Reason = 'DAILY' | 'POOL' | 'WRITING' | 'SPEAKING';

/** `cost` là giá của CẢ lượt (Buddy kèm ảnh: giá một câu nhân `uses`). */
export type TurnSpec =
  | { what: 'hint' | 'debug' | 'buddy'; cost: number; uses?: number }
  /** `first`: câu chưa có điểm, luôn miễn phí và không ăn lượt ngày. */
  | { what: 'reread'; cost: number; first?: boolean }
  /** Bài viết và bài nói đếm riêng: số bài miễn phí còn và số dư lấy từ lượt xem của bài. */
  | { what: 'writing' | 'speaking'; cost: number; freeLeft: number; balance: number };

export type TurnStatus = { freeTurnsEnabled?: boolean; freeLeft?: number; rereadFreeLeft?: number; freePoolLeft?: number };

export type TurnView = {
  /** Công tắc "lượt miễn phí trước" đang bật; tắt thì mọi thứ như cũ: ghi giá, không dòng lượt, không hỏi. */
  on: boolean;
  /** Giá ghi trên nút; null là bấm không tốn Kim cương. */
  price: number | null;
  /** Số lượt (bài) miễn phí còn, để ghi "Còn n"; null khi không ghi. */
  left: number | null;
  /** Vì sao hết lượt; null khi chưa hết. */
  reason: Reason | null;
};

export function turnView(spec: TurnSpec, status: TurnStatus | undefined): TurnView {
  const price = spec.cost > 0 ? spec.cost : null;
  const on = !!status?.freeTurnsEnabled;
  const free: TurnView = { on, price: null, left: null, reason: null };
  if (!on) return { ...free, price };
  if (price === null || (spec.what === 'reread' && spec.first)) return free;
  let uses = 1;
  let left: number;
  let reason: Reason;
  if ('freeLeft' in spec) {
    left = spec.freeLeft;
    reason = spec.what === 'writing' ? 'WRITING' : 'SPEAKING';
  } else if (spec.what === 'reread') {
    left = status?.rereadFreeLeft ?? 0;
    reason = 'DAILY';
  } else {
    uses = spec.uses ?? 1;
    left = status?.freeLeft ?? 0;
    // Hết tổng theo mã xét trước như api: mai cũng không có thêm.
    reason = (status?.freePoolLeft ?? 0) < uses ? 'POOL' : 'DAILY';
  }
  return left >= uses ? { ...free, left } : { on, price, left: null, reason };
}

/** Ngày theo giờ của máy em: sự đồng ý dùng Kim cương chỉ có giá trị trong ngày. */
export function dayOf(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
}

/** Giá cao nhất em đã đồng ý trong ngày `day`; 0 khi chưa (hay dữ liệu lưu hỏng). */
export function agreedCost(raw: string | null, day: string): number {
  if (!raw) return 0;
  try {
    const saved = JSON.parse(raw) as { day?: unknown; cost?: unknown } | null;
    return saved?.day === day && typeof saved.cost === 'number' && saved.cost > 0 ? saved.cost : 0;
  } catch {
    return 0;
  }
}
