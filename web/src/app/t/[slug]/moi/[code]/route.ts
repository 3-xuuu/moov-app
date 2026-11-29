import { NextResponse } from 'next/server';
import { requestOrigin } from '@/shared/api/server';
import { REFERRAL_COOKIE, REFERRAL_COOKIE_DAYS, REFERRAL_CODE } from '@/shared/referralCookie';

type Props = { params: Promise<{ code: string }> };

/**
 * <slug>.app.moovpark.com/moi/<mã>: đích của link mời bạn (B23, Figma V2-18). Ghi mã mời vào cookie rồi đưa bạn tới trang kích hoạt; SAU khi bạn
 * kích hoạt mã khoá học đầu tiên, app gọi `POST /api/student/referrals` với mã trong cookie (`claimPendingReferral`). Mã sai dạng không ghi gì (vẫn
 * tới trang kích hoạt, không lộ mã nào có thật). Cookie đọc được bằng JS (không HttpOnly) vì chính app đọc nó; nó chỉ chứa mã mời công khai.
 */
export async function GET(_request: Request, { params }: Props) {
  const { code } = await params;
  const clean = code.trim().toUpperCase();
  const origin = await requestOrigin();
  const response = NextResponse.redirect(`${origin}/activate`, 307);
  if (REFERRAL_CODE.test(clean)) {
    response.cookies.set(REFERRAL_COOKIE, clean, { path: '/', maxAge: REFERRAL_COOKIE_DAYS * 86_400, sameSite: 'lax', secure: origin.startsWith('https:') });
  }
  response.headers.set('Cache-Control', 'no-store');
  return response;
}
