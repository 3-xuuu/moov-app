import { createHmac } from 'node:crypto';
import { expect, type APIRequestContext } from '@playwright/test';

/**
 * Giả VNPAY gọi IPN cho api dev: ký bằng khoá dev (`moovapp.vnpay.hash-secret` ở application-dev.yml), cùng thuật toán với
 * `VnPayLibrary` của api (các trường vnp_* khác rỗng, sắp theo tên, mã hoá như URLEncoder của Java, HMAC-SHA512). Api dev
 * nhận IPN từ localhost (`ipn-allowed-ips`).
 */
const SECRET = process.env.E2E_VNPAY_SECRET ?? 'dev-only-vnpay-hash-secret';
const API = process.env.E2E_API_URL ?? 'http://localhost:8080';

/** URLEncoder.encode của Java: như encodeURIComponent nhưng khoảng trắng là '+'. Đủ cho các giá trị test dùng. */
const encode = (value: string) => encodeURIComponent(value).replace(/%20/g, '+');

function sign(params: Record<string, string>): Record<string, string> {
  const data = Object.keys(params)
    .filter((name) => name.startsWith('vnp_') && params[name] !== '')
    .sort()
    .map((name) => `${encode(name)}=${encode(params[name])}`)
    .join('&');
  return { ...params, vnp_SecureHash: createHmac('sha512', SECRET).update(data).digest('hex') };
}

/**
 * Đọc link thanh toán web vừa chuyển tới, gọi IPN đúng số tiền; trả id đơn (dạng có gạch). `responseCode` khác `00` là VNPAY báo không thu được (`24`: khách
 * huỷ).
 */
export async function payViaIpn(request: APIRequestContext, paymentUrl: string, responseCode = '00'): Promise<string> {
  const link = new URL(paymentUrl);
  const ref = link.searchParams.get('vnp_TxnRef') ?? '';
  const params = sign({
    vnp_TmnCode: link.searchParams.get('vnp_TmnCode') ?? '',
    vnp_Amount: link.searchParams.get('vnp_Amount') ?? '',
    vnp_BankCode: 'NCB',
    vnp_OrderInfo: 'Nap code',
    vnp_PayDate: '20261115101500',
    vnp_ResponseCode: responseCode,
    vnp_TransactionNo: String(Date.now() % 100_000_000),
    vnp_TransactionStatus: responseCode === '00' ? '00' : '02',
    vnp_TxnRef: ref,
  });
  const res = await request.get(`${API}/api/public/payments/vnpay/ipn`, { params });
  expect(res.ok()).toBeTruthy();
  expect((await res.json()).RspCode).toBe('00');
  return `${ref.slice(0, 8)}-${ref.slice(8, 12)}-${ref.slice(12, 16)}-${ref.slice(16, 20)}-${ref.slice(20)}`;
}
