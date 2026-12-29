import { expect, test, type Page } from '@playwright/test';
import { mkdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { NextRequest } from 'next/server';
import { proxy } from '../src/proxy';
import { API_UNAVAILABLE, apiFetch } from '../src/shared/api/apiFetch';
import { failureKind } from '../src/shared/ui/RouteErrorScreen';
import { ERROR_TEXTS } from '../src/shared/errorTexts';
import en from '../messages/en.json';
import es from '../messages/es.json';
import fr from '../messages/fr.json';
import id from '../messages/id.json';
import vi from '../messages/vi.json';
import zh from '../messages/zh.json';
import { resetRateLimits } from './devDb';
import { registerCenter } from './helpers';

/**
 * Trang lỗi (Nhóm 17, E1). Địa chỉ sai phải trả HTTP 404 THẬT ở cả bốn khu: `loading.tsx` đặt trên một trang gọi `notFound()` sẽ làm Next trả 200.
 * `E2E_SHOTS=<thư mục>` thì chụp thêm ảnh 390px và 1440px cho người duyệt.
 */
test.use({ locale: 'vi-VN' });

const BASE = new URL(process.env.E2E_BASE_URL ?? 'http://app.localhost:3000');
const hostUrl = (host: string, path = '/') => `${BASE.protocol}//${host}${BASE.port ? `:${BASE.port}` : ''}${path}`;
const moov = (path: string) => hostUrl(BASE.hostname, path);

let slug = '';
const center = (path: string) => hostUrl(`${slug}.${BASE.hostname}`, path);
const nowhere = (path: string) => hostUrl(`khong-co-that.${BASE.hostname}`, path);

test.beforeAll(async ({ browser }) => {
  resetRateLimits();
  const page = await browser.newPage({ baseURL: BASE.origin, locale: 'vi-VN' });
  slug = (await registerCenter(page)).slug;
  await page.close();
});

/** Một tiêu đề, một câu nói việc cần làm, nút cao từ 44px, không cuộn ngang. */
async function expectScreen(page: Page, title: string, button: string) {
  await expect(page.getByRole('heading', { level: 1, name: title })).toBeVisible();
  await expect(page.getByRole('heading', { level: 1 })).toHaveCount(1);
  const action = page.getByRole('link', { name: button }).or(page.getByRole('button', { name: button }));
  await expect(action).toBeVisible();
  expect((await action.boundingBox())!.height).toBeGreaterThanOrEqual(44);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
}

async function shoot(page: Page, name: string) {
  const dir = process.env.E2E_SHOTS;
  if (!dir) return;
  mkdirSync(dir, { recursive: true });
  const viewport = page.viewportSize()!;
  for (const [width, height] of [
    [390, 844],
    [1440, 900],
  ]) {
    await page.setViewportSize({ width, height });
    await page.waitForFunction(() => [...document.images].every((image) => image.complete));
    await page.screenshot({ path: `${dir}/${name}-${width}.png`, fullPage: true });
  }
  await page.setViewportSize(viewport);
}

const NOT_FOUND = 'Không tìm thấy trang này';
const HOME = 'Về trang chủ';

const AREAS = [
  { area: 'trang Moov', shot: 'site-404', url: () => moov('/khong-co'), home: () => moov('/'), more: () => [moov('/khong/co/gi'), moov('/parents/khong-co'), moov('/parents/khong-co/courses/abc'), moov('/parents/category/abc'), moov('/worlds/abc')] },
  { area: 'Moov admin', shot: 'admin-moov-404', url: () => moov('/moov-admin/khong-co'), home: () => moov('/moov-admin'), more: () => [moov('/moov-admin/centers/1/khong-co')] },
  {
    area: 'app học sinh',
    shot: 'kid-404',
    url: () => center('/khong-co'),
    home: () => center('/'),
    more: () => [center('/map/khong-co'), center('/practice/abc'), center('/showcase/abc'), center('/showcase/free/abc'), center('/privacy-policy'), center('/buy/khong-co')],
  },
  { area: 'quản trị trung tâm', shot: 'admin-404', url: () => center('/admin/khong-co'), home: () => center('/admin'), more: () => [center('/admin/courses/a/b/c'), center('/admin/courses/abc/languages/zz')] },
];

for (const { area, shot, url, home, more } of AREAS) {
  test(`${area}: địa chỉ sai trả 404, có tiêu đề và nút về trang chủ của khu`, async ({ page }) => {
    for (const address of more()) {
      expect((await page.request.get(address, { headers: { Accept: 'text/html' } })).status(), address).toBe(404);
    }
    expect((await page.goto(url()))?.status()).toBe(404);
    await expectScreen(page, NOT_FOUND, HOME);
    await expect(page.getByText('Mã lỗi: 404')).toBeVisible();
    const link = page.getByRole('link', { name: HOME });
    expect(new URL((await link.getAttribute('href'))!, page.url()).href).toBe(home());
    await shoot(page, shot);
    // Bàn phím tới được nút và thấy viền focus.
    await page.keyboard.press('Tab');
    await expect(link).toBeFocused();
    expect(await link.evaluate((element) => getComputedStyle(element).outlineStyle)).not.toBe('none');
  });
}

test('địa chỉ đúng vẫn trả 200, route tĩnh không bị trang bắt hết che', async ({ page }) => {
  const real = [
    moov('/'),
    moov('/parents'),
    moov('/parents?view=all'),
    moov('/worlds'),
    moov('/sitemap.xml'),
    center('/'),
    center('/map'),
    center('/practice/speaking'),
    center('/admin'),
    center('/buy'),
    center('/play/abc'),
    center('/my-apps/abc'),
    center('/my-apps/sw.js'),
    center('/sw.js'),
    center('/manifest.webmanifest'),
    center('/robots.txt'),
  ];
  for (const address of real) {
    expect((await page.request.get(address, { headers: { Accept: 'text/html' } })).status(), address).toBe(200);
  }
  expect((await page.request.get(center('/moi/ABC'), { maxRedirects: 0 })).status()).toBe(307);
  // Màn "không tìm thấy" được dựng kèm mọi trang: ảnh của nó không được tải trước ở trang bình thường.
  expect(await (await page.request.get(center('/'), { headers: { Accept: 'text/html' } })).text()).not.toMatch(/:HL\[[^\]]*mascot-(empty|hint)/);
});

test('trung tâm không có thật: 404, dẫn sang trang tìm trung tâm của Moov', async ({ page }) => {
  for (const path of ['/khong-co', '/buy', '/privacy-policy', '/map']) {
    expect((await page.request.get(nowhere(path), { headers: { Accept: 'text/html' } })).status(), path).toBe(404);
  }
  expect((await page.goto(nowhere('/')))?.status()).toBe(404);
  await expectScreen(page, 'Không có trung tâm ở địa chỉ này', 'Tìm trung tâm');
  await shoot(page, 'site-no-center');
  await page.getByRole('link', { name: 'Tìm trung tâm' }).click();
  await expect(page).toHaveURL(moov('/parents'));
});

test('tiêu đề đúng ngôn ngữ của người mở', async ({ browser }) => {
  const page = await browser.newPage({ locale: 'en-US' });
  await page.goto(moov('/khong-co'));
  await expect(page.getByRole('heading', { level: 1, name: 'We could not find this page' })).toBeVisible();
  await page.context().addCookies([{ name: 'NEXT_LOCALE', value: 'zh', url: moov('/') }]);
  await page.goto(moov('/khong-co'));
  await expect(page.getByRole('heading', { level: 1, name: '找不到这个页面' })).toBeVisible();
  await page.close();
});

test('host lạ: trang HTML tĩnh 404 có CSP chặt, request không xin HTML thì thân rỗng', async ({ page }) => {
  const address = hostUrl('khong-phai-moov.localhost');
  const response = await page.goto(address);
  expect(response?.status()).toBe(404);
  expect(response?.headers()['content-security-policy']).toBe("default-src 'none'; style-src 'unsafe-inline'");
  await expectScreen(page, 'Không có trung tâm ở địa chỉ này', 'Tìm trung tâm');
  await expect(page.getByRole('link', { name: 'Tìm trung tâm' })).toHaveAttribute('href', moov('/parents'));
  await shoot(page, 'static-unknown-host');
  const bare = await page.request.get(address, { headers: { Accept: 'application/json' } });
  expect(bare.status()).toBe(404);
  expect(await bare.text()).toBe('');
});

test('api chưa trả lời: host riêng nhận 503 có trang tự tải lại', async ({ page }) => {
  // Gọi thẳng `proxy` với `fetch` hỏng: e2e không tắt được api đang dùng chung.
  const realFetch = globalThis.fetch;
  globalThis.fetch = () => Promise.reject(new Error('api tắt'));
  let response: Response;
  let bare: Response;
  try {
    const request = (accept: string) => new NextRequest('http://hoc.trungtam-e1.vn/', { headers: { host: 'hoc.trungtam-e1.vn', accept, 'accept-language': 'vi' } });
    response = await proxy(request('text/html'));
    bare = await proxy(request('application/json'));
  } finally {
    globalThis.fetch = realFetch;
  }
  expect(response.status).toBe(503);
  expect(response.headers.get('retry-after')).toBe('5');
  expect(response.headers.get('cache-control')).toBe('no-store');
  const html = await response.text();
  expect(html).toContain('<meta http-equiv="refresh" content="5">');
  expect(bare.status).toBe(503);
  expect(await bare.text()).toBe('');
  await page.setContent(html);
  await expectScreen(page, 'Hệ thống đang cập nhật', 'Tải lại');
  await shoot(page, 'static-updating');
});

test('api chưa trả lời lúc dựng trang ở server: màn lỗi nói đang cập nhật', async () => {
  const realFetch = globalThis.fetch;
  const digestOf = (answer: () => Promise<Response>) => {
    globalThis.fetch = answer;
    return apiFetch('http://api:8080/api/public/centers/current', {}).then(
      () => null,
      (error: { digest?: string }) => error.digest,
    );
  };
  try {
    expect(await digestOf(() => Promise.reject(new Error('api tắt')))).toBe(API_UNAVAILABLE);
    expect(await digestOf(async () => new Response(null, { status: 503 }))).toBe(API_UNAVAILABLE);
    // Lỗi của chính api và 404, 429 do người gọi tự xử lý.
    for (const status of [404, 429, 500]) expect(await digestOf(async () => new Response(null, { status }))).toBeNull();
  } finally {
    globalThis.fetch = realFetch;
  }
  // Bản production chỉ đưa xuống trình duyệt `digest`, không có message.
  expect(failureKind(Object.assign(new Error('An error occurred'), { digest: API_UNAVAILABLE }))).toBe('updating');
  expect(failureKind(Object.assign(new Error('An error occurred'), { digest: '3241314292' }))).toBe('error');
});

test('cổng quản trị: không thuộc trung tâm, đang cập nhật, lỗi thì thử lại được', async ({ page }) => {
  let answer = { status: 403, code: 'NOT_A_MEMBER' };
  let calls = 0;
  await page.route('**/api/admin/me', (route) => {
    calls += 1;
    return route.fulfill({ status: answer.status, contentType: 'application/problem+json', body: JSON.stringify({ code: answer.code }) });
  });
  await page.goto(center('/admin'));
  await expectScreen(page, 'Tài khoản này không mở được trang này', 'Đổi tài khoản');
  await shoot(page, 'admin-403');

  answer = { status: 503, code: 'HTTP_503' };
  await page.reload();
  await expectScreen(page, 'Hệ thống đang cập nhật', 'Tải lại');
  await shoot(page, 'admin-updating');

  answer = { status: 500, code: 'INTERNAL_ERROR' };
  await page.reload();
  await expectScreen(page, 'Trang này đang gặp lỗi', 'Thử lại');
  await expect(page.getByText('Mã lỗi: 500')).toBeVisible();
  await shoot(page, 'admin-500');
  const before = calls;
  await page.getByRole('button', { name: 'Thử lại' }).click();
  await expect.poll(() => calls).toBeGreaterThan(before);
});

test('chữ của global-error, trang tĩnh và Caddyfile giống hệt messages', () => {
  const caddyfile = readFileSync(join(__dirname, '../../infra/Caddyfile'), 'utf8');
  for (const [locale, messages] of Object.entries({ vi, en, zh, fr, es, id })) {
    const screen = messages.errorScreen;
    const texts = ERROR_TEXTS[locale as keyof typeof ERROR_TEXTS];
    for (const kind of ['noCenter', 'updating', 'error', 'offline'] as const) {
      expect(texts[kind], `${locale} ${kind}`).toEqual({ title: screen[kind].title, body: screen[kind].body });
    }
    expect([texts.home, texts.reload, texts.retry, texts.findCenter, texts.code], locale).toEqual([screen.home, screen.reload, messages.common.retry, screen.findCenter, screen.code]);
    // Trang "đang cập nhật" của Caddy (web tắt hẳn) chép thêm một lần nữa: một dòng `map` mỗi ngôn ngữ.
    expect(caddyfile, locale).toContain(`"${screen.updating.title}" "${screen.updating.body}" "${screen.reload}" "${screen.code.replace('{code}', '')}"`);
  }
});
