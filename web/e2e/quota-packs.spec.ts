import { expect, test } from '@playwright/test';
import { grantCredits, resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => {
  resetRateLimits();
});

/** Gói nâng hạn mức (V148): mua dung lượng và lượt AI ở Ví, số dư, sổ và thư viện media theo kịp mà không phải tải lại. */
test('chủ trung tâm mua thêm dung lượng và lượt AI bằng credit', async ({ page }, testInfo) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 30);
  await page.goto(adminUrl(center.slug, '/wallet'));
  const card = page.getByRole('region', { name: 'Nâng hạn mức' });
  await expect(card).toContainText('0/');

  await card.getByRole('button', { name: /^Mua thêm 1 GB/ }).click();
  const dialog = page.getByRole('dialog', { name: 'Mua thêm dung lượng' });
  await dialog.getByLabel('Số gói').fill('0');
  await expect(dialog.getByRole('alert')).toContainText('Nhập từ 1 đến 20 gói.');
  await expect(dialog.getByRole('button', { name: /^Trả/ })).toBeDisabled();
  await dialog.getByLabel('Số gói').fill('2');
  await expect(dialog).toContainText('6 credit');
  await dialog.getByRole('button', { name: 'Trả 24 credit' }).click();
  await expect(card.getByText('Đã mua xong, hạn mức mới dùng được ngay.')).toBeVisible();
  await expect(card).toContainText('2,5 GB');
  await expect(card).toContainText('Gói 2 GB, dùng đến');
  // Sổ: hàng của bảng ở máy tính, thẻ ở điện thoại.
  await expect(page.locator('tr:visible, li:visible').filter({ hasText: 'Mua dung lượng' }).filter({ hasText: '2 gói' })).toHaveCount(1);
  if (testInfo.project.name === 'desktop') await expect(page.getByRole('link', { name: /^Credit/ })).toContainText('6');

  await card.getByRole('button', { name: /^Mua thêm lượt AI/ }).click();
  const ai = page.getByRole('dialog', { name: 'Mua thêm lượt AI' });
  await ai.getByLabel('Số gói').fill('2');
  await expect(ai).toContainText('Còn thiếu 4 credit.');
  await expect(ai.getByRole('link', { name: 'Nạp credit' })).toBeVisible();
  await ai.getByLabel('Số gói').fill('1');
  await page.screenshot({ path: testInfo.outputPath('hop-mua.png') });
  await ai.getByRole('button', { name: 'Trả 5 credit' }).click();
  await expect(card).toContainText('còn 10 lượt mua thêm');
  await expect(card).toContainText('còn 100 lượt mua thêm');
  await page.screenshot({ path: testInfo.outputPath('vi.png'), fullPage: true });
  await expect(page.getByRole('region', { name: 'Ví credit (tạo mã)' })).toContainText('1 credit');

  await page.goto(adminUrl(center.slug, '/media'));
  await expect(page.getByText(/2,5 GB/)).toBeVisible();
});

test('giá gói đổi giữa chừng thì không trừ tiền, hộp hiện giá mới', async ({ page }) => {
  const price = settingValue('quota.storage_pack_credits');
  try {
    const center = await ownerOfNewCenter(page);
    grantCredits(center.slug, 30);
    await page.goto(adminUrl(center.slug, '/wallet'));
    await page.getByRole('button', { name: /^Mua thêm 1 GB/ }).click();
    const dialog = page.getByRole('dialog', { name: 'Mua thêm dung lượng' });
    await expect(dialog.getByRole('button', { name: 'Trả 12 credit' })).toBeEnabled();
    setSetting('quota.storage_pack_credits', '15');
    await dialog.getByRole('button', { name: 'Trả 12 credit' }).click();
    await expect(dialog).toContainText('Giá gói vừa thay đổi');
    await dialog.getByRole('button', { name: 'Trả 15 credit' }).click();
    await expect(page.getByText('Đã mua xong, hạn mức mới dùng được ngay.')).toBeVisible();
    await expect(page.getByRole('region', { name: 'Ví credit (tạo mã)' })).toContainText('15 credit');
  } finally {
    setSetting('quota.storage_pack_credits', price);
  }
});
