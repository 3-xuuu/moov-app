import { useMemo, useSyncExternalStore } from 'react';
import { api, apiRequest } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type PublicProduct = components['schemas']['ShopPublicProduct'];
export type CreatedOrder = components['schemas']['ShopOrderCreated'];
export type PublicOrder = components['schemas']['ShopPublicOrder'];
export type Transfer = components['schemas']['ShopTransfer'];
export type OrderRequest = components['schemas']['ShopCreateOrderRequest'];
/** Khoá em đang đăng nhập đã có, chưa tới lúc gia hạn (`renewFrom`). */
export type HeldCourse = components['schemas']['Held'];

export type Provider = 'VNPAY' | 'BANK_QR' | 'PAYPAL' | 'STRIPE';

/** Thứ tự hiện cách thanh toán: cổng tự xác nhận trước, chuyển khoản sau. */
export const PROVIDER_ORDER: Provider[] = ['VNPAY', 'PAYPAL', 'STRIPE', 'BANK_QR'];

/** Cổng tính bằng USD: cần giá USD của gói, và tổng tiền hiện bằng USD. */
export const isUsdProvider = (provider: Provider | null): boolean => provider === 'PAYPAL' || provider === 'STRIPE';

/**
 * Đặt đơn, hay gửi lại đơn đang chờ. Đang đăng nhập thì đi đường của em để api chặn mua lại khoá đã có. Phiên vừa hết thì ném `UNAUTHENTICATED`, KHÔNG tự
 * chuyển sang mua như khách: trang báo cho phụ huynh, họ bấm lần nữa mới là mua không đăng nhập (không hoàn tiền).
 */
export const placeOrder = (request: OrderRequest, signedIn: boolean): Promise<CreatedOrder> =>
  api.post<CreatedOrder>(signedIn ? '/api/student/course-store/orders' : '/api/public/shop/orders', request);

/**
 * Trình duyệt đã đặt đơn giữ token (quyền xem mã của đơn) và chính yêu cầu đã gửi ở localStorage, theo id đơn: link PayPal và VNPAY đưa khách về
 * đúng trình duyệt này, và "tiếp tục thanh toán" gửi lại cùng `requestId` để lấy link mới khi link cũ hết hạn. Token không đi vào URL (URL vào lịch sử
 * và log); phụ huynh mở link ở máy khác thì xem mã trong email.
 */
export type SavedOrder = {
  token: string;
  request: OrderRequest;
  /** Đơn nâng cấp ghi thêm em nào: máy dùng chung không được đưa đơn của anh chị em ra. */
  studentId?: string;
};

const KEY = (orderId: string) => `moov:buy:${orderId}`;

export function saveOrder(orderId: string, saved: SavedOrder): void {
  // Thông tin xuất hoá đơn (tên, mã số thuế, địa chỉ, email, ghi chú) KHÔNG BAO GIỜ ghi vào trình duyệt. Gửi lại cùng `requestId` thì api bỏ qua trường
  // này nên bỏ đi không mất gì.
  const request = { ...saved.request, invoice: undefined };
  try {
    window.localStorage.setItem(KEY(orderId), JSON.stringify({ token: saved.token, request, studentId: saved.studentId }));
  } catch {
    // Trình duyệt chặn lưu (chế độ riêng tư): vẫn đặt được đơn, chỉ không xem lại được ở trang đơn.
  }
}

function parseSaved(raw: string | null): SavedOrder | null {
  try {
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<SavedOrder>;
    return typeof parsed.token === 'string' && parsed.request ? (parsed as SavedOrder) : null;
  } catch {
    return null;
  }
}

function readRaw(orderId: string): string | null {
  try {
    return window.localStorage.getItem(KEY(orderId));
  } catch {
    return null;
  }
}

const noopSubscribe = () => () => undefined;

/** Đơn đã lưu của trình duyệt này: `undefined` khi chưa đọc được (render ở server), `null` khi không có hay hỏng. */
export function useSavedOrder(orderId: string): SavedOrder | null | undefined {
  const raw = useSyncExternalStore(noopSubscribe, () => readRaw(orderId), () => undefined);
  return useMemo(() => (raw === undefined ? undefined : parseSaved(raw)), [raw]);
}

const orderPath = (orderId: string) => `/api/public/shop/orders/${encodeURIComponent(orderId)}`;
const withToken = (token: string) => ({ 'X-Order-Token': token });

export const readOrder = (orderId: string, token: string): Promise<PublicOrder> => apiRequest<PublicOrder>(orderPath(orderId), { headers: withToken(token) });

/** Người mua tự huỷ đơn mua mới chưa trả của mình (để lượt mã giảm giá đang giữ được trả lại). */
export const cancelOrder = (orderId: string, token: string): Promise<PublicOrder> =>
  apiRequest<PublicOrder>(`${orderPath(orderId)}/cancel`, { method: 'POST', headers: withToken(token) });

export const saveOrderInvoice = (orderId: string, token: string, body: components['schemas']['InvoiceDetails']) =>
  apiRequest<components['schemas']['InvoiceSummary']>(`${orderPath(orderId)}/invoice`, { method: 'PUT', headers: withToken(token), json: body });

/** Rút yêu cầu hoá đơn của đơn còn chờ trả; chưa có yêu cầu nào cũng thành công. */
export const deleteOrderInvoice = (orderId: string, token: string) =>
  apiRequest<void>(`${orderPath(orderId)}/invoice`, { method: 'DELETE', headers: withToken(token) });

/** Đơn đã đặt trên trình duyệt này (mỗi tên miền một trung tâm) khớp `match`. */
function savedOrders(match: (saved: SavedOrder) => boolean): Array<{ orderId: string; token: string }> {
  const prefix = KEY('');
  const found: Array<{ orderId: string; token: string }> = [];
  try {
    for (let i = 0; i < window.localStorage.length; i++) {
      const name = window.localStorage.key(i);
      if (!name?.startsWith(prefix)) continue;
      const saved = parseSaved(window.localStorage.getItem(name));
      if (saved && match(saved)) found.push({ orderId: name.slice(prefix.length), token: saved.token });
    }
  } catch {
    // Trình duyệt chặn đọc: không đề nghị được gì.
  }
  return found;
}

/**
 * Đọc trạng thái các đơn đã lưu khớp `match`. Tối đa `limit` đơn: mỗi đơn một lượt đọc công khai, có hạn mức theo IP. Đơn đọc lỗi thì bỏ qua.
 */
export async function readSavedOrders(match: (saved: SavedOrder) => boolean, limit = 5): Promise<Array<{ orderId: string; token: string; order: PublicOrder }>> {
  const read = await Promise.allSettled(
    savedOrders(match)
      .slice(0, limit)
      .map(async (saved) => ({ ...saved, order: await readOrder(saved.orderId, saved.token) })),
  );
  return read.flatMap((r) => (r.status === 'fulfilled' ? [r.value] : []));
}

/** Số tiền của đơn theo đơn vị chính: VND tính theo đơn vị nhỏ nhất x 100, USD theo cent, nên cả hai chia 100. */
export const majorAmount = (minor: number): number => minor / 100;
