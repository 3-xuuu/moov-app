import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('trang xác thực chứng chỉ: ô nhập mã, mã sai báo không tìm thấy, noindex, không cần đăng nhập', async ({ page }) => {
  await page.goto('http://app.localhost:3000/verify');
  await expect(page.getByRole('heading', { level: 1, name: 'Xác thực chứng chỉ' })).toBeVisible();
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', /noindex/);

  await page.getByLabel('Mã chứng chỉ').fill('mp-aaaa-bbbb-cccc');
  await page.getByRole('button', { name: 'Kiểm tra' }).click();
  await expect(page).toHaveURL(/\/verify\/MP-AAAA-BBBB-CCCC$/);
  await expect(page.getByRole('status')).toContainText('Không tìm thấy chứng chỉ');
  // Mã sai định dạng cũng là cùng một thông báo, không lộ gì thêm.
  await page.goto('http://app.localhost:3000/verify/khong-phai-ma');
  await expect(page.getByRole('status')).toContainText('Không tìm thấy chứng chỉ');
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', /noindex/);
});
