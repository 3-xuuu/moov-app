/**
 * Đơn nạp code, Kim cương đã đặt kèm mã giảm giá trên trình duyệt này: để khi mã đang được giữ cho đơn đó (409 `PROMO_HELD`), người mua đi tiếp được bằng cách
 * gửi lại đúng `requestId`. CHỈ có mã yêu cầu, gói, số tiền và cổng; không bao giờ có thông tin xuất hoá đơn.
 */
export type EarlierOrder = { requestId: string; credits: number; amountMinor: number; currency: string; provider?: string };

const key = (scope: string, code: string) => `moov:promo-order:${scope}:${code}`;

export function rememberOrder(scope: string, code: string, order: EarlierOrder): void {
  try {
    window.localStorage.setItem(key(scope, code), JSON.stringify(order));
  } catch {
    // Trình duyệt chặn lưu: chỉ mất nút "tiếp tục đơn trước".
  }
}

export function recallOrder(scope: string, code: string): EarlierOrder | null {
  try {
    const raw = window.localStorage.getItem(key(scope, code));
    const order = raw ? (JSON.parse(raw) as Partial<EarlierOrder>) : null;
    return order && typeof order.requestId === 'string' && typeof order.credits === 'number' && typeof order.amountMinor === 'number' ? (order as EarlierOrder) : null;
  } catch {
    return null;
  }
}

export function forgetOrder(scope: string, code: string): void {
  try {
    window.localStorage.removeItem(key(scope, code));
  } catch {
    // Không xoá được thì thôi.
  }
}
