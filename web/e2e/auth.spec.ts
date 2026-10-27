import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, login, ownerOfNewCenter, registerCenter } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

test('chủ trung tâm đăng ký, đặt mật khẩu, đăng nhập rồi vào thẳng trang quản trị', async ({ page }) => {
  const center = await ownerOfNewCenter(page);

  await expect(page.getByRole('heading', { level: 1, name: center.name })).toBeVisible();
  await expect(page.getByText('vai trò Chủ trung tâm')).toBeVisible();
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
