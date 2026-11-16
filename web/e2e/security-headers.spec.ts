import { expect, test } from '@playwright/test';

/**
 * Header nền của web (next.config.mjs): có ở mọi phản hồi, kể cả đường dẫn nội bộ mà `proxy.ts` không chạy tới vì có dấu chấm
 * (matcher bỏ qua chúng nên không có CSP có nonce): X-Frame-Options chặn nhúng iframe ở đó.
 */
for (const path of ['/', '/parents', '/t/victim/courses/a.b', '/platform/whatever.x', '/no-such-page']) {
  test(`${path} có header chống nhúng và đoán loại`, async ({ request }) => {
    const response = await request.get(path, { maxRedirects: 0 });
    const headers = response.headers();

    expect(headers['x-frame-options']).toBe('DENY');
    expect(headers['x-content-type-options']).toBe('nosniff');
    expect(headers['referrer-policy']).toBe('strict-origin-when-cross-origin');
  });
}

test('trang thường vẫn có CSP có nonce từ proxy', async ({ request }) => {
  const csp = (await request.get('/parents')).headers()['content-security-policy'];

  expect(csp).toContain("script-src 'self' 'nonce-");
  expect(csp).toContain("frame-ancestors 'none'");
});
