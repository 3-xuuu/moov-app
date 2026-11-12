import { expect, test, type Page } from '@playwright/test';
import { latestEmailLink, resetRateLimits } from './devDb';
import { login, ownerOfNewCenter, PASSWORD, registerCenter } from './helpers';

/** Moov admin đầu tiên của dev (MoovBootstrap, application-dev.yml). */
const ADMIN = 'admin@moov.localhost';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

/** Đặt lại mật khẩu Moov admin qua luồng quên mật khẩu thật, rồi đăng nhập và mở Moov admin. */
async function signInAsMoovAdmin(page: Page) {
  await page.goto('/forgot-password');
  await page.getByLabel('Email').fill(ADMIN);
  await page.getByRole('button', { name: 'Gửi link' }).click();
  await expect(page.getByText(`Nếu ${ADMIN} có tài khoản`, { exact: false })).toBeVisible();
  await page.goto(latestEmailLink(ADMIN, 'resetUrl'));
  await page.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await page.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await page.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(page.getByText('Đã lưu mật khẩu')).toBeVisible();

  await page.goto('/login');
  await login(page, ADMIN);
  await page.waitForURL('http://app.localhost:3000/centers');
  await page.getByRole('link', { name: /Moov admin/ }).click();
  await page.waitForURL('http://app.localhost:3000/moov-admin');
  // exact: "Chọn trung tâm" của trang trước cũng chứa chữ "trung tâm".
  await expect(page.getByRole('heading', { level: 1, name: 'Trung tâm', exact: true })).toBeVisible();
}

/** Mở một mục menu: trên điện thoại phải mở menu trước. */
async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name, exact: true }).click();
}

test('Moov admin tìm trung tâm, cộng credit, số dư và sổ đúng; trừ quá số dư bị từ chối', async ({ page, browser, isMobile }) => {
  const center = await registerCenter(await (await browser.newContext({ locale: 'vi-VN' })).newPage());
  await signInAsMoovAdmin(page);

  await page.getByLabel('Tìm theo tên hoặc địa chỉ').fill(center.slug);
  await page.getByLabel('Tìm theo tên hoặc địa chỉ').press('Enter');
  await expect(page.getByText('1–1 / 1 trung tâm')).toBeVisible();
  await page.getByRole('link', { name: center.name }).click();

  await expect(page.getByRole('heading', { level: 1, name: center.name })).toBeVisible();
  await page.getByRole('button', { name: 'Cộng hoặc trừ credit' }).click();
  await page.getByLabel('Số credit').fill('50');
  await page.getByLabel('Lý do').first().fill('Tặng trung tâm pilot');
  await page.getByRole('button', { name: 'Ghi vào sổ' }).click();
  await expect(page.getByText('Đã ghi +50 credit. Số dư mới: 50.')).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Tặng trung tâm pilot' })).toContainText('+50');

  await page.getByRole('button', { name: 'Cộng hoặc trừ credit' }).click();
  await page.getByLabel('Số credit').fill('-80');
  await page.getByLabel('Lý do').first().fill('Trừ thử quá số dư');
  await page.getByRole('button', { name: 'Ghi vào sổ' }).click();
  await expect(page.getByText('Số dư không đủ để trừ chừng này credit.')).toBeVisible();

  await openNav(page, isMobile, 'Nhật ký thao tác');
  await expect(page.getByRole('heading', { level: 1, name: 'Nhật ký thao tác' })).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Cộng trừ credit tay' }).first()).toBeVisible();
});

test('Moov admin đổi trạng thái trung tâm, bắt buộc ghi lý do', async ({ page, browser }) => {
  const center = await registerCenter(await (await browser.newContext({ locale: 'vi-VN' })).newPage());
  await signInAsMoovAdmin(page);
  await page.getByLabel('Tìm theo tên hoặc địa chỉ').fill(center.slug);
  await page.getByLabel('Tìm theo tên hoặc địa chỉ').press('Enter');
  await page.getByRole('link', { name: center.name }).click();

  await page.getByLabel('Trạng thái mới').selectOption('SUSPENDED');
  await page.getByLabel('Lý do').fill('Chậm thanh toán');
  await page.getByRole('button', { name: 'Đổi trạng thái' }).click();

  await expect(page.getByText('Đã đổi trạng thái thành Tạm ngưng.')).toBeVisible();
  await expect(page.getByText('Tạm ngưng', { exact: true }).first()).toBeVisible();
});

test('Moov admin sửa một cài đặt, rồi trả lại giá trị cũ', async ({ page, isMobile }) => {
  await signInAsMoovAdmin(page);
  await openNav(page, isMobile, 'Cài đặt');
  await expect(page.getByRole('heading', { level: 1, name: 'Cài đặt' })).toBeVisible();

  const field = page.getByLabel('Số thiết bị tối đa');
  const original = await field.inputValue();
  const panel = page.locator('form').filter({ has: field });
  await field.fill(original === '3' ? '4' : '3');
  await panel.getByRole('button', { name: 'Lưu' }).click();
  await expect(panel.getByText('Đã lưu.')).toBeVisible();

  await page.reload();
  await expect(page.getByLabel('Số thiết bị tối đa')).toHaveValue(original === '3' ? '4' : '3');
  await page.getByLabel('Số thiết bị tối đa').fill(original);
  await page.locator('form').filter({ has: page.getByLabel('Số thiết bị tối đa') }).getByRole('button', { name: 'Lưu' }).click();
  await expect(page.getByText('Đã lưu.')).toBeVisible();
});

test('chủ trung tâm không vào được Moov admin', async ({ page }) => {
  await ownerOfNewCenter(page);

  await page.goto('http://app.localhost:3000/moov-admin');

  await expect(page.getByRole('heading', { name: 'Không vào được Moov admin' })).toBeVisible();
});

test('Moov admin gỡ một trung tâm khỏi danh bạ công khai, rồi cho hiện lại', async ({ page, browser }) => {
  const ownerPage = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  const center = await ownerOfNewCenter(ownerPage);
  await ownerPage.goto(`http://${center.slug}.app.localhost:3000/admin/directory`);
  await ownerPage.getByLabel('Hiện trung tâm trên danh bạ').check();
  await ownerPage.getByLabel('Giới thiệu ngắn').fill('Toán tư duy cho học sinh tiểu học.');
  await ownerPage.getByLabel('Khu vực').fill(`Khu ${center.slug}`);
  await ownerPage.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(ownerPage.getByText('Đã lưu.')).toBeVisible();

  await signInAsMoovAdmin(page);
  await page.getByLabel('Tìm theo tên hoặc địa chỉ').fill(center.slug);
  await page.getByLabel('Tìm theo tên hoặc địa chỉ').press('Enter');
  await page.getByRole('link', { name: center.name }).filter({ visible: true }).first().click();
  const panel = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Danh bạ công khai' }) });
  await expect(panel.getByText('Trung tâm đang hiện trên danh bạ cho phụ huynh.')).toBeVisible();
  await panel.getByLabel('Ghi chú danh bạ').fill('Nội dung quảng cáo sai');
  await panel.getByRole('button', { name: 'Gỡ khỏi danh bạ' }).click();
  await expect(panel.getByText('Đã gỡ khỏi danh bạ.', { exact: false })).toBeVisible();

  await page.goto(`/parents?q=${center.slug}`);
  await expect(page.getByText('Không có trung tâm nào khớp bộ lọc này.')).toBeVisible();
  // Chủ trung tâm thấy lý do thẻ không hiện.
  await ownerPage.reload();
  await expect(ownerPage.getByText('Moov đã gỡ trung tâm khỏi danh bạ.', { exact: false })).toBeVisible();

  await page.goBack();
  await panel.getByLabel('Ghi chú danh bạ').fill('Đã sửa nội dung');
  await panel.getByRole('button', { name: 'Cho hiện lại' }).click();
  await expect(panel.getByText('Trung tâm đang hiện trên danh bạ cho phụ huynh.')).toBeVisible();
  await page.goto(`/parents?q=${center.slug}`);
  await expect(page.getByRole('heading', { name: '1 trung tâm' })).toBeVisible();
});
