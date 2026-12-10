import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('link chạy thử của phụ huynh: token sai báo không còn dùng được, noindex, không đăng nhập', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.goto(`http://${center.slug}.app.localhost:3000/play/${'A'.repeat(43)}`);
  await expect(page.getByRole('heading', { name: 'Link không còn dùng được' })).toBeVisible();
  await expect(page.getByRole('status')).toContainText('hết hạn hoặc đã bị thu hồi');
  await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', /noindex/);
  await expect(page.locator('meta[name="referrer"]')).toHaveAttribute('content', 'no-referrer');
});
