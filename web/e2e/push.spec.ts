import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * Thông báo đẩy (U18). Chromium không tới được dịch vụ đẩy thật và service worker chỉ chạy ở bản production, nên test thay `navigator.serviceWorker` và `PushManager`
 * bằng bản giả có cùng giao diện: kiểm cái app làm (không tự xin quyền, xin khi bấm, gửi đăng ký lên api, tắt thì xoá). Nội dung mã hoá và gửi do test api (`PushIT`) kiểm.
 */
const FAKE_PUSH = `
(() => {
  const state = { sub: null, subscribeCalls: 0, permissionAsked: 0 };
  window.__push = state;
  const b64 = (n) => btoa(String.fromCharCode(...new Uint8Array(n))).replace(/\\+/g, '-').replace(/\\//g, '_').replace(/=+$/, '');
  const make = (key) => {
    const p256 = new Uint8Array(65); p256[0] = 4; crypto.getRandomValues(p256.subarray(1));
    const auth = crypto.getRandomValues(new Uint8Array(16));
    const endpoint = 'https://fcm.googleapis.com/fcm/send/' + b64(crypto.getRandomValues(new Uint8Array(12)));
    return {
      endpoint,
      options: { applicationServerKey: key.buffer },
      toJSON: () => ({ endpoint, keys: { p256dh: b64(p256), auth: b64(auth) } }),
      unsubscribe: async () => { state.sub = null; return true; },
    };
  };
  const manager = {
    getSubscription: async () => state.sub,
    subscribe: async (options) => { state.subscribeCalls++; state.sub = make(new Uint8Array(options.applicationServerKey)); return state.sub; },
  };
  const registration = { pushManager: manager };
  Object.defineProperty(navigator, 'serviceWorker', { value: { ready: Promise.resolve(registration), getRegistration: async () => registration, register: () => Promise.reject(new Error('fake')), controller: null, addEventListener() {}, removeEventListener() {} }, configurable: true });
  window.PushManager = window.PushManager || function PushManager() {};
  // Quyền do test điều khiển (Chromium headless mặc định chặn): 'default' cho tới khi em bấm Bật.
  let permission = 'default';
  Object.defineProperty(Notification, 'permission', { get: () => permission, configurable: true });
  Notification.requestPermission = async () => { state.permissionAsked++; permission = 'granted'; return permission; };
})();
`;

test('nút Bật thông báo: không tự xin quyền, bấm mới xin, đăng ký gửi lên api, tắt thì xoá, đăng xuất cũng xoá', async ({ page, browser }, testInfo) => {
  test.setTimeout(120_000);
  const { student, home } = await studentWithCourse(page, browser, 1);
  await student.addInitScript(FAKE_PUSH);

  await student.goto(`${home}/me`);
  const card = student.getByRole('region', { name: 'Thông báo trên máy' });
  await expect(card).toBeVisible({ timeout: 30_000 });
  await expect(card.getByText('Em chỉ bật khi muốn.')).toBeVisible();
  // Chưa bấm thì chưa xin quyền và chưa đăng ký.
  expect(await student.evaluate(() => (window as unknown as { __push: { permissionAsked: number; subscribeCalls: number } }).__push)).toMatchObject({ permissionAsked: 0, subscribeCalls: 0 });
  await student.screenshot({ path: `${testInfo.outputPath('push-off')}.png` });

  await card.getByRole('button', { name: 'Bật thông báo' }).click();
  await expect(card.getByText('Đã bật trên trình duyệt này.')).toBeVisible();
  await expect(card.getByRole('button', { name: 'Tắt', exact: true })).toBeVisible();
  expect(await student.evaluate(() => (window as unknown as { __push: { permissionAsked: number; subscribeCalls: number } }).__push)).toMatchObject({ permissionAsked: 1, subscribeCalls: 1 });
  const endpoint = await student.evaluate(() => (window as unknown as { __push: { sub: { endpoint: string } | null } }).__push.sub?.endpoint ?? '');
  const status = async () => {
    const res = await student.request.post(`${home}/api/student/push/status`, { headers: { Origin: home }, data: { endpoint } });
    return (await res.json()) as { subscribed: boolean };
  };
  expect(await status()).toEqual({ subscribed: true });
  await student.screenshot({ path: `${testInfo.outputPath('push-on')}.png` });

  // Tắt: api xoá đăng ký.
  await card.getByRole('button', { name: 'Tắt', exact: true }).click();
  await expect(card.getByRole('button', { name: 'Bật thông báo' })).toBeVisible();
  expect(await status()).toEqual({ subscribed: false });

  // Bật lại rồi đăng xuất: đăng ký bị xoá khỏi api (máy dùng chung).
  await card.getByRole('button', { name: 'Bật thông báo' }).click();
  await expect(card.getByText('Đã bật trên trình duyệt này.')).toBeVisible();
  expect(await student.evaluate(() => (window as unknown as { __push: { sub: unknown } }).__push.sub !== null)).toBe(true);
  await student.getByRole('button', { name: 'Đăng xuất' }).click();
  await expect(student.getByRole('link', { name: 'Đăng nhập' }).or(student.getByLabel('Email', { exact: true }))).toBeVisible({ timeout: 30_000 });
  expect(await student.evaluate(() => (window as unknown as { __push: { sub: unknown } }).__push.sub)).toBeNull();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('trình duyệt chặn thông báo thì chỉ có lời hướng dẫn, không có nút bật', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { student, home } = await studentWithCourse(page, browser, 1);
  await student.addInitScript(FAKE_PUSH);
  await student.addInitScript(`Object.defineProperty(Notification, 'permission', { get: () => 'denied', configurable: true });`);
  await student.goto(`${home}/me`);
  const card = student.getByRole('region', { name: 'Thông báo trên máy' });
  await expect(card.getByText('Thông báo đang bị chặn.')).toBeVisible({ timeout: 30_000 });
  await expect(card.getByRole('button')).toHaveCount(0);
});
