import { expect, test, type Page } from '@playwright/test';
import { latestOtp, resetRateLimits, setSetting, settingValue } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

async function openApp(student: Page, home: string) {
  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });
}

/** Em sửa chữ của nút (tự lưu) rồi mở hộp "Cài app của em lên điện thoại". */
async function openPublishDialog(student: Page, home: string) {
  await openApp(student, home);
  await student.getByRole('button', { name: 'Button1 Nút' }).click();
  await student.getByLabel('Chữ').fill('Bấm app');
  // Trình lập trình toàn màn hình (15/12) xếp hai nút này vào mục thu gọn cuối màn.
  await student.getByText('Chạy trên điện thoại & xuất bản').click();
  await student.getByRole('button', { name: 'Cài app của em lên điện thoại' }).click();
  const dialog = student.getByRole('dialog', { name: 'Cài app của em lên điện thoại' });
  await expect(dialog).toBeVisible();
  return dialog;
}

/** Link app đang hiện trong hộp, đổi sang đường dẫn tương đối (origin của test chạy ở app.localhost). */
async function shownPath(dialog: ReturnType<Page['getByRole']>): Promise<string> {
  const text = await dialog.getByTestId('publication-url').innerText();
  return new URL(text).pathname;
}

const screenButton = (page: Page, name: string) => page.getByRole('group', { name: 'Màn hình Screen1' }).getByRole('button', { name });

test('xuất bản app: SELF chỉ chủ app mở, LINK mở không cần đăng nhập và cần PIN phụ huynh, manifest đúng scope, đổi link và gỡ (E2)', async ({ page, browser }, testInfo) => {
  test.setTimeout(240_000);
  const link = settingValue('workshop.link_publish_enabled');
  setSetting('workshop.link_publish_enabled', 'true');
  try {
    const { student, home, email } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
    const stranger = await (await browser.newContext({ locale: 'vi-VN', viewport: { width: 390, height: 844 } })).newPage();

    const dialog = await openPublishDialog(student, home);
    await dialog.getByLabel('Tên app (tối đa 30 ký tự)').fill('App đếm');
    await dialog.getByRole('radio', { name: 'Mèo' }).click();
    await dialog.getByRole('button', { name: 'Xuất bản app' }).click();
    await expect(dialog.getByTestId('publication-url')).toBeVisible({ timeout: 15_000 });
    await expect(dialog.getByRole('img', { name: 'Mã QR để mở app trên điện thoại' })).toBeVisible();
    const selfPath = await shownPath(dialog);
    expect(selfPath).toMatch(/^\/my-apps\/[0-9a-f]{32}$/);

    // Chính em mở app (cùng tài khoản): chạy được, có manifest riêng và không bị index.
    const app = await student.context().newPage();
    await app.goto(`${home}${selfPath}`);
    await expect(app.getByRole('heading', { name: 'App đếm' })).toBeVisible({ timeout: 20_000 });
    await screenButton(app, 'Bấm app').click();
    await expect(app.getByText('Đã bấm!')).toBeVisible();
    await expect(app.locator('link[rel="manifest"]')).toHaveAttribute('href', `${selfPath}/manifest.webmanifest`);
    await expect(app.locator('meta[name="robots"]')).toHaveAttribute('content', /noindex/);
    await expect(app.locator('meta[name="referrer"]')).toHaveAttribute('content', 'no-referrer');
    await expect(app.locator('link[rel="apple-touch-icon"]')).toHaveAttribute('href', '/app-icons/cat-180.png');

    // Manifest: id, start_url, scope đều là đường dẫn app (không có "/" cuối), không đụng scope "/" của app học sinh.
    const manifest = await (await student.request.get(`${home}${selfPath}/manifest.webmanifest`)).json();
    expect(manifest).toMatchObject({ id: selfPath, start_url: selfPath, scope: selfPath, name: 'App đếm', display: 'standalone' });
    expect(manifest.icons.map((icon: { src: string }) => icon.src)).toContain('/app-icons/cat-512.png');
    expect((await student.request.get(`${home}/my-apps/${'0'.repeat(32)}/manifest.webmanifest`)).status()).toBe(404);
    expect((await student.request.get(`${home}/my-apps/khong-phai-token/manifest.webmanifest`)).status()).toBe(404);

    // Người lạ (chưa đăng nhập) không mở được app SELF.
    await stranger.goto(`${home}${selfPath}`);
    // Giống hệt link đã gỡ hay link sai (không lộ app có tồn tại hay không): chưa đăng nhập thì 401 của đường học sinh cũng thành "không tìm thấy".
    await expect(stranger.getByText('Link này không còn dùng được')).toBeVisible({ timeout: 20_000 });

    // Chuyển sang LINK: cần phụ huynh. Bố mẹ có PIN nhưng chưa mở khoá: hộp hỏi PIN rồi xuất bản tiếp.
    expect((await student.request.post(`${home}/api/student/parent/pin/otp`, { headers: { Origin: home }, data: { locale: 'vi' } })).ok()).toBeTruthy();
    expect((await student.request.post(`${home}/api/student/parent/pin`, { headers: { Origin: home }, data: { code: latestOtp(email, 'parent-pin-otp'), pin: '4827' } })).ok()).toBeTruthy();
    await student.request.post(`${home}/api/student/parent/lock`, { headers: { Origin: home } });
    await dialog.getByRole('radio', { name: /Ai có link cũng mở được/ }).check();
    await dialog.getByRole('button', { name: 'Cập nhật app theo bản đang làm' }).click();
    await expect(dialog.getByRole('textbox', { name: 'Bố mẹ nhập PIN' })).toBeVisible();
    await dialog.getByRole('textbox', { name: 'Bố mẹ nhập PIN' }).fill('1234');
    await dialog.getByRole('button', { name: 'Mở khoá' }).click();
    await expect(dialog.getByText('PIN chưa đúng.')).toBeVisible();
    await dialog.getByRole('textbox', { name: 'Bố mẹ nhập PIN' }).fill('4827');
    await dialog.getByRole('button', { name: 'Mở khoá' }).click();
    await expect(dialog.getByRole('textbox', { name: 'Bố mẹ nhập PIN' })).toBeHidden({ timeout: 15_000 });
    const linkPath = await shownPath(dialog);
    await dialog.screenshot({ path: `${testInfo.outputPath('publish-dialog')}.png` });

    // Người lạ mở app LINK không cần đăng nhập, chạy được, và không thấy gì ngoài chính app.
    await stranger.goto(`${home}${linkPath}`);
    await expect(stranger.getByRole('heading', { name: 'App đếm' })).toBeVisible({ timeout: 20_000 });
    await screenButton(stranger, 'Bấm app').click();
    await expect(stranger.getByText('Đã bấm!')).toBeVisible();
    await stranger.screenshot({ path: `${testInfo.outputPath('published-app')}.png` });
    expect(await stranger.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

    // Đổi link: link cũ chết ngay, link mới chạy.
    await dialog.getByRole('button', { name: 'Đổi link mới' }).click();
    await student.getByRole('dialog', { name: 'Đổi link app?' }).getByRole('button', { name: 'Đổi link' }).click();
    await expect(dialog.getByTestId('publication-url')).not.toHaveText(new RegExp(linkPath), { timeout: 15_000 });
    const rotated = await shownPath(dialog);
    expect(rotated).not.toBe(linkPath);
    await stranger.goto(`${home}${linkPath}`);
    await expect(stranger.getByText('Link này không còn dùng được')).toBeVisible({ timeout: 20_000 });
    await stranger.goto(`${home}${rotated}`);
    await expect(stranger.getByRole('heading', { name: 'App đếm' })).toBeVisible({ timeout: 20_000 });

    // Gỡ app: link mới cũng chết.
    await dialog.getByRole('button', { name: 'Gỡ app' }).click();
    await student.getByRole('dialog', { name: 'Gỡ app khỏi điện thoại?' }).getByRole('button', { name: 'Gỡ app' }).click();
    await expect(dialog.getByTestId('publication-url')).toBeHidden({ timeout: 15_000 });
    await stranger.goto(`${home}${rotated}`);
    await expect(stranger.getByText('Link này không còn dùng được')).toBeVisible({ timeout: 20_000 });
    expect((await stranger.request.get(`${home}${rotated}/manifest.webmanifest`)).status()).toBe(404);
  } finally {
    setSetting('workshop.link_publish_enabled', link);
  }
});

test('app LINK chạy offline sau lần mở đầu (service worker riêng, scope theo token) và hết chạy khi bị gỡ (E2)', async ({ page, browser, request }) => {
  test.setTimeout(240_000);
  // `next dev` đợi websocket HMR nên trang cache không dựng lại được khi mất mạng: ca này chỉ có nghĩa với bản build (`next build` + `next start`, api qua một proxy giống Caddy).
  const html = await (await request.get('http://app.localhost:3000/')).text();
  test.skip(html.includes('hmr-client'), 'cần bản production, máy chủ dev không dựng lại trang khi offline');
  const link = settingValue('workshop.link_publish_enabled');
  setSetting('workshop.link_publish_enabled', 'true');
  try {
    const { student, home, email } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
    expect((await student.request.post(`${home}/api/student/parent/pin/otp`, { headers: { Origin: home }, data: { locale: 'vi' } })).ok()).toBeTruthy();
    expect((await student.request.post(`${home}/api/student/parent/pin`, { headers: { Origin: home }, data: { code: latestOtp(email, 'parent-pin-otp'), pin: '4827' } })).ok()).toBeTruthy();
    expect((await student.request.post(`${home}/api/student/parent/unlock`, { headers: { Origin: home }, data: { pin: '4827' } })).ok()).toBeTruthy();

    const dialog = await openPublishDialog(student, home);
    await dialog.getByRole('radio', { name: /Ai có link cũng mở được/ }).check();
    await dialog.getByRole('button', { name: 'Xuất bản app' }).click();
    await expect(dialog.getByTestId('publication-url')).toBeVisible({ timeout: 15_000 });
    const path = await shownPath(dialog);

    // Máy khác, chưa đăng nhập: chỉ mở MỘT lần. Service worker nhận trang rồi tự giữ app (bản chụp, trang) cho lần mở offline, không cần mở lần hai.
    const context = await browser.newContext({ locale: 'vi-VN', viewport: { width: 390, height: 844 } });
    const phone = await context.newPage();
    await phone.goto(`${home}${path}`);
    await expect(screenButton(phone, 'Bấm app')).toBeVisible({ timeout: 20_000 });
    const token = path.split('/').pop()!;
    await expect
      .poll(
        () => phone.evaluate(async (name) => (await (await caches.open(name)).keys()).map((request) => new URL(request.url).pathname), `moov-myapp-${token}`),
        { timeout: 20_000 },
      )
      .toEqual(expect.arrayContaining([path, `/api/public/apps/${token}`]));
    expect(await phone.evaluate(() => navigator.serviceWorker.controller?.scriptURL ?? '')).toContain('/my-apps/sw.js');

    await context.setOffline(true);
    await phone.reload();
    await expect(screenButton(phone, 'Bấm app')).toBeVisible({ timeout: 20_000 });
    await screenButton(phone, 'Bấm app').click();
    await expect(phone.getByText('Đã bấm!')).toBeVisible();
    await context.setOffline(false);

    // Gỡ app: lần mở có mạng kế tiếp báo hết dùng được và xoá bản đã giữ, nên mất mạng lại cũng không còn app.
    await dialog.getByRole('button', { name: 'Gỡ app' }).click();
    await student.getByRole('dialog', { name: 'Gỡ app khỏi điện thoại?' }).getByRole('button', { name: 'Gỡ app' }).click();
    await expect(dialog.getByTestId('publication-url')).toBeHidden({ timeout: 15_000 });
    await phone.reload();
    await expect(phone.getByText('Link này không còn dùng được')).toBeVisible({ timeout: 20_000 });
    await context.setOffline(true);
    await phone.reload().catch(() => undefined);
    await expect(screenButton(phone, 'Bấm app')).toHaveCount(0);
  } finally {
    setSetting('workshop.link_publish_enabled', link);
  }
});
