/** Chữ che của khoá đã đặt: chỉ 4 ký tự cuối, không bao giờ cả khoá (api cũng không trả khoá, chỉ trả 4 ký tự cuối). */
export function maskedSecret(last4: string | undefined): string {
  return `••••${last4 ?? ''}`;
}
