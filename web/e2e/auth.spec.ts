import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { MOOV_ADMIN, adminUrl, login, ownerOfNewCenter, registerCenter, signInAsMoovAdmin } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

test('chủ trung tâm đăng ký, đặt mật khẩu, đăng nhập rồi vào thẳng trang quản trị', async ({ page }) => {
  const center = await ownerOfNewCenter(page);

  await expect(page.getByRole('heading', { level: 1, name: center.name })).toBeVisible();
  // Vai trò hiện ở chip thanh trên (máy tính) và ở dòng tài khoản của menu (điện thoại: menu đóng, nên chỉ kiểm có trong trang).
  const role = page.getByText('Chủ trung tâm', { exact: true });
  if (test.info().project.name === 'desktop') await expect(role.filter({ visible: true }).first()).toBeVisible();
  else await expect(role.first()).toBeAttached();
});

test('mở trang quản trị khi chưa đăng nhập thì về trang đăng nhập, đăng nhập xong quay lại đúng trang', async ({ page, context }) => {
  const center = await registerCenter(page);
  await context.clearCookies();

  await page.goto(adminUrl(center.slug));
  await page.waitForURL(/app\.localhost:3000\/login\?next=/);
  await login(page, center.email);

  await page.waitForURL(adminUrl(center.slug));
  await expect(page.getByRole('heading', { level: 1, name: center.name })).toBeVisible();
});

test('hết phiên ở Moov admin và ở trang chọn nơi làm việc thì về đăng nhập, đăng nhập xong quay lại đúng trang', async ({ page, context }) => {
  await signInAsMoovAdmin(page);

  await context.clearCookies();
  const before = await page.evaluate(() => history.length);
  await page.goto('/moov-admin/topups');
  await page.waitForURL(/\/login\?next=.*moov-admin%2Ftopups/);
  // Trang đăng nhập THAY chỗ trang vừa bị đẩy ra (một mục lịch sử cho cả hai): Back không quay về trang kẹt "Đang tải".
  expect(await page.evaluate(() => history.length)).toBe(before + 1);
  await login(page, MOOV_ADMIN);
  await page.waitForURL('http://app.localhost:3000/moov-admin/topups');
  await expect(page.getByRole('heading', { level: 1, name: 'Đơn nạp' })).toBeVisible();

  await context.clearCookies();
  await page.goto('/centers');
  await page.waitForURL(/\/login\?next=.*%2Fcenters$/);
  await login(page, MOOV_ADMIN);
  await page.waitForURL('http://app.localhost:3000/centers');
  await expect(page.getByRole('heading', { level: 1, name: 'Chọn nơi làm việc' })).toBeVisible();
  await expect(page.getByRole('link', { name: /Moov admin/ })).toBeVisible();
});

test('chủ trung tâm khác không vào được trang quản trị của trung tâm này', async ({ page }) => {
  const first = await registerCenter(page);
  await ownerOfNewCenter(page);

  await page.goto(adminUrl(first.slug));

  await expect(page.getByRole('heading', { name: 'Không vào được trung tâm này' })).toBeVisible();
});

test('đăng xuất thì về trang đăng nhập, mở lại trang quản trị phải đăng nhập lại', async ({ page, isMobile }) => {
  const center = await ownerOfNewCenter(page);

  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('button', { name: 'Đăng xuất' }).click();
  await page.waitForURL('http://app.localhost:3000/login');

  await page.goto(adminUrl(center.slug));
  await page.waitForURL(/\/login\?next=/);
});

test('sai mật khẩu báo một câu chung, quên mật khẩu không nói email có tồn tại hay không', async ({ page }) => {
  await page.goto('/login');
  await login(page, 'khong-co-ai@example.com', 'sai-mat-khau-1');
  // Next cũng có một vùng role=alert (route announcer): tìm theo nội dung.
  await expect(page.getByText('Email hoặc mật khẩu không đúng.')).toBeVisible();

  await page.goto('/forgot-password');
  await page.getByLabel('Email').fill('khong-co-ai@example.com');
  await page.getByRole('button', { name: 'Gửi link' }).click();
  await expect(page.getByText('Nếu khong-co-ai@example.com có tài khoản', { exact: false })).toBeVisible();
});

test('địa chỉ app tự gợi ý từ tên trung tâm, bỏ dấu tiếng Việt', async ({ page }) => {
  await page.goto('/register');
  await page.getByLabel('Tên trung tâm').fill('Anh Ngữ Đông Á');
  await expect(page.getByLabel('Địa chỉ app')).toHaveValue('anh-ngu-dong-a');
  // Địa chỉ đầy đủ nằm trong mô tả gắn với ô nhập (aria-describedby), trình đọc màn hình cũng đọc được.
  await expect(page.getByLabel('Địa chỉ app')).toHaveAccessibleDescription(/anh-ngu-dong-a\.app\.localhost/);
});
