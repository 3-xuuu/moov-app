import { api, ApiError } from '@/shared/api/http';
import { REFERRAL_CODE, REFERRAL_COOKIE } from '@/shared/referralCookie';

/** Trạng thái lỗi của api là kết luận (khác 401, 429, 5xx là lỗi tạm thời). */
const FINAL_STATUSES = new Set([400, 403, 404, 409]);
/** Chưa có khoá ở trung tâm (bạn mở link mời rồi đăng nhập nhưng chưa kích hoạt mã): chưa phải kết luận, bạn sẽ kích hoạt sau. */
const NOT_YET = 'PROFILE_NOT_FOUND';

function readCookie(): string | null {
  const match = document.cookie.split('; ').find((part) => part.startsWith(`${REFERRAL_COOKIE}=`));
  if (!match) return null;
  try {
    const value = decodeURIComponent(match.slice(REFERRAL_COOKIE.length + 1)).toUpperCase();
    if (REFERRAL_CODE.test(value)) return value;
  } catch {
    // giá trị hỏng (sai mã hoá phần trăm): bỏ luôn bên dưới
  }
  clearCookie();
  return null;
}

function clearCookie() {
  document.cookie = `${REFERRAL_COOKIE}=; Max-Age=0; path=/`;
}

/**
 * Sau khi bạn kích hoạt mã khoá học: nếu có mã mời trong cookie (từ link `/moi/<mã>`), dùng nó. Câu trả lời DỨT ĐIỂM của api (thành công, hay lỗi
 * nghiệp vụ 400, 403, 404, 409 như REFERRAL_TOO_LATE, REFERRAL_LIMIT, REFERRAL_CODE_INVALID: bạn đã học rồi, người mời hết lượt, mã sai...) thì
 * bỏ cookie, không thử lại và không báo lỗi lên màn kích hoạt (việc kích hoạt đã thành công, mời bạn chỉ là phần thêm). Lỗi tạm thời (mất mạng,
 * 401 chưa làm mới được phiên, 429 hạn mức, 5xx) và `PROFILE_NOT_FOUND` (chưa kích hoạt mã) thì GIỮ cookie để lần sau thử lại: ngoài lúc kích hoạt, `ReferralClaimer` thử lại mỗi lần học sinh đã đăng nhập mở app.
 */
export async function claimPendingReferral(): Promise<void> {
  const code = readCookie();
  if (!code) return;
  try {
    await api.post<unknown>('/api/student/referrals', { code });
  } catch (error) {
    if (!(error instanceof ApiError) || !FINAL_STATUSES.has(error.status) || error.code === NOT_YET) return;
  }
  clearCookie();
}
