import { api, ApiError } from '@/shared/api/http';
import { REFERRAL_CODE, REFERRAL_COOKIE } from '@/shared/referralCookie';

/** Trạng thái lỗi của api là kết luận (khác 401, 429, 5xx là lỗi tạm thời). */
const FINAL_STATUSES = new Set([400, 403, 404, 409]);

function readCookie(): string | null {
  const match = document.cookie.split('; ').find((part) => part.startsWith(`${REFERRAL_COOKIE}=`));
  const value = match ? decodeURIComponent(match.slice(REFERRAL_COOKIE.length + 1)).toUpperCase() : '';
  return REFERRAL_CODE.test(value) ? value : null;
}

function clearCookie() {
  document.cookie = `${REFERRAL_COOKIE}=; Max-Age=0; path=/`;
}

/**
 * Sau khi bạn kích hoạt mã khoá học: nếu có mã mời trong cookie (từ link `/moi/<mã>`), dùng nó. Câu trả lời DỨT ĐIỂM của api (thành công, hay lỗi
 * nghiệp vụ 400, 403, 404, 409 như REFERRAL_TOO_LATE, REFERRAL_LIMIT, REFERRAL_CODE_INVALID: bạn đã học rồi, người mời hết lượt, mã sai...) thì
 * bỏ cookie, không thử lại và không báo lỗi lên màn kích hoạt (việc kích hoạt đã thành công, mời bạn chỉ là phần thêm). Lỗi tạm thời (mất mạng,
 * 401 chưa làm mới được phiên, 429 hạn mức, 5xx) thì GIỮ cookie để lần kích hoạt sau (hoặc lần mở app sau) thử lại.
 */
export async function claimPendingReferral(): Promise<void> {
  const code = readCookie();
  if (!code) return;
  try {
    await api.post<unknown>('/api/student/referrals', { code });
  } catch (error) {
    if (!(error instanceof ApiError) || !FINAL_STATUSES.has(error.status)) return;
  }
  clearCookie();
}
