import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { signInAsMoovAdmin, solidPng } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('Moov admin thêm thế giới, tải ảnh hành tinh, sửa tên, ẩn và hiện lại', async ({ page, isMobile }) => {
  await signInAsMoovAdmin(page);
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name: 'Thế giới', exact: true }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Thư viện thế giới' })).toBeVisible();

  // Tám thế giới có sẵn.
  const list = page.getByRole('list', { name: 'Thư viện thế giới' });
  await expect(list.getByRole('listitem').first()).toBeVisible();

  const slug = `e2e${String(Date.now()).slice(-8)}`;
  await page.getByRole('button', { name: 'Thêm thế giới' }).click();
  const create = page.getByRole('dialog', { name: 'Thêm thế giới' });
  await create.getByLabel('Mã thế giới').fill(slug);
  await create.getByLabel('Tên tiếng Việt').fill('Đảo thử nghiệm');
  await create.getByLabel('Tên tiếng Anh').fill('Test Island');
  await create.getByRole('button', { name: 'Thêm', exact: true }).click();

  const card = list.getByRole('listitem').filter({ hasText: slug });
  await expect(card).toContainText('Đảo thử nghiệm');
  await expect(card.getByText('Đang hiện')).toBeVisible();

  // Tải ảnh hành tinh: ảnh hiện thay cho "Ảnh mặc định".
  await expect(card.getByText('Ảnh mặc định')).toHaveCount(3);
  await card.locator('input[type="file"]').first().setInputFiles({ name: 'planet.png', mimeType: 'image/png', buffer: solidPng(300, 300, [20, 120, 220]) });
  await expect(card.getByText('Ảnh mặc định')).toHaveCount(2);
  await expect(card.getByRole('img', { name: /Hành tinh của Đảo thử nghiệm/ })).toBeVisible();

  // Sửa tên.
  await card.getByRole('button', { name: 'Sửa Đảo thử nghiệm' }).click();
  const edit = page.getByRole('dialog', { name: /Sửa Đảo thử nghiệm/ });
  await edit.getByLabel('Tên tiếng Việt').fill('Đảo đã đổi tên');
  await edit.getByRole('button', { name: 'Lưu' }).click();
  await expect(card).toContainText('Đảo đã đổi tên');

  // Ẩn rồi hiện lại.
  await card.getByRole('switch', { name: 'Hiện cho giáo viên chọn' }).click();
  await expect(card.getByText('Đã ẩn')).toBeVisible();
  await card.getByRole('switch', { name: 'Hiện cho giáo viên chọn' }).click();
  await expect(card.getByText('Đang hiện')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
