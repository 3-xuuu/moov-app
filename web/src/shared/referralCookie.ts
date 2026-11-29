/** Mã mời: 8 ký tự, cùng bảng chữ với `Referrals.ALPHABET` của api (không có 0, 1, I, L, O). Hằng thuần, import được ở cả server (route `/moi/<mã>`). */
export const REFERRAL_CODE = /^[A-HJKMNP-Z2-9]{8}$/;
export const REFERRAL_COOKIE = 'moov_ref';
export const REFERRAL_COOKIE_DAYS = 30;
