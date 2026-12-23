/** Nước khách đang xem trang tìm khoá: cookie của host trang Moov, chỉ là lựa chọn hiển thị (không định danh ai). */
export const COUNTRY_COOKIE = 'moov_country';

export function rememberCountry(code: string): void {
  document.cookie = `${COUNTRY_COOKIE}=${code}; Path=/; Max-Age=31536000; SameSite=Lax`;
}
