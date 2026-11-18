import { expect, test } from '@playwright/test';

/**
 * Header nền của web (next.config.mjs): có ở mọi phản hồi, kể cả 404. Đường dẫn nội bộ (/t, /platform) không mở trực tiếp được,
 * kể cả khi đoạn cuối có dấu chấm (từng lọt qua proxy, ra trang không CSP có nonce): proxy trả 404.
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

for (const path of ['/t/victim/courses/a.b', '/t/victim', '/t/victim/admin', '/platform/whatever.x', '/platform/login']) {
  test(`${path} (đường dẫn nội bộ) trả 404`, async ({ request }) => {
    expect((await request.get(path, { maxRedirects: 0 })).status()).toBe(404);
  });
}

test('file tĩnh có đuôi vẫn phục vụ được', async ({ request }) => {
  expect((await request.get('/favicon.ico')).status()).toBe(200);
});

test('trang thường vẫn có CSP có nonce từ proxy', async ({ request }) => {
  const csp = (await request.get('/parents')).headers()['content-security-policy'];

  expect(csp).toContain("script-src 'self' 'nonce-");
  expect(csp).toContain("frame-ancestors 'none'");
});
