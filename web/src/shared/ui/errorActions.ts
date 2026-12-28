import { isApiError } from '@/shared/api/http';
import { loginUrl } from '@/shared/urls';

/**
 * Lỗi nào thì màn đưa thêm nút gì (Nhóm 17, E2). Hàm thuần, kiểm ở `e2e/error-actions.spec.ts`. Chỉ đưa nút khi người đang đứng đó làm được
 * việc ấy. `PAYMENT_NOT_CONFIGURED` cố ý không có nút: ở khu quản trị mã này chỉ đến từ việc nạp code (cổng của Moov, trung tâm không sửa
 * được), còn cổng nhận tiền khoá học chỉ lỗi ở trang mua của phụ huynh.
 */
export type ErrorActionKind = 'retry' | 'topup' | 'askOwnerTopup' | 'quota' | 'signIn';

/** Trung tâm đang quản trị (từ `AdminContext`). Ngoài khu quản trị trung tâm là `null`: học sinh, phụ huynh, Moov admin không thấy nút ví. */
export type CenterArea = { role: 'OWNER' | 'TEACHER'; isMoov: boolean } | null;

const RETRYABLE = new Set(['NETWORK', 'HTTP_502', 'HTTP_503', 'HTTP_504', 'INTERNAL_ERROR']);
const TOPUP = new Set(['INSUFFICIENT_CREDIT', 'CODE_ISSUING_BLOCKED']);
const QUOTA = new Set(['QUOTA_EXCEEDED', 'AI_QUOTA_EXCEEDED', 'AI_COURSE_QUOTA_EXCEEDED']);

export const ERROR_ACTION_PATHS = { topup: '/admin/wallet/topup', quota: '/admin/wallet' } as const;

/** @param canRetry nơi gọi có việc an toàn để làm lại (`onRetry`) */
export function errorAction(error: unknown, center: CenterArea, canRetry: boolean): ErrorActionKind | null {
  if (!isApiError(error)) return null;
  if (RETRYABLE.has(error.code)) return canRetry ? 'retry' : null;
  if (error.code === 'UNAUTHENTICATED') return 'signIn';
  // Trung tâm MOOV (kho giáo trình) không có ví.
  if (!center || center.isMoov) return null;
  if (TOPUP.has(error.code)) return center.role === 'OWNER' ? 'topup' : 'askOwnerTopup';
  if (QUOTA.has(error.code)) return center.role === 'OWNER' ? 'quota' : null;
  return null;
}

/** Trang của nhân sự ở host của Moov, ngoài `/moov-admin`. Host của trung tâm không có các đường dẫn này. */
const PLATFORM_STAFF_PATHS = ['/moov-admin', '/centers', '/register', '/accept-invite', '/set-password', '/forgot-password'];

const under = (pathname: string, path: string) => pathname === path || pathname.startsWith(`${path}/`);

/** Khu của nhân sự (quản trị trung tâm, Moov admin): form dài, tự lưu ít, nên nút trong thông báo lỗi không được rời trang. */
export function isStaffPath(pathname: string): boolean {
  return under(pathname, '/admin') || under(pathname, '/moov-admin');
}

/**
 * Nơi đăng nhập lại của khu đang đứng, kèm đường quay lại. Nhân sự đăng nhập ở trang Moov; học sinh đăng nhập ở trang chủ của trung tâm
 * (`StudentHome` đọc `next`).
 */
export function signInUrl(current: string): string {
  const url = new URL(current);
  // Đang ở chính trang đăng nhập (trình duyệt chặn cookie): tải lại nó, đừng lồng `next` trỏ về chính nó.
  if (url.pathname === '/login') return url.pathname + url.search;
  if (PLATFORM_STAFF_PATHS.some((path) => under(url.pathname, path))) return loginUrl(current, false);
  if (under(url.pathname, '/admin')) return loginUrl(current, true);
  return `/?next=${encodeURIComponent(url.pathname + url.search)}`;
}
