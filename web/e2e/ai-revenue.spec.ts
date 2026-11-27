import { expect, test } from '@playwright/test';
import { grantAiRevenue, resetRateLimits, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('doanh thu AI: xem ví, đổi sang credit, xin rút tiền', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const perCredit = Number(settingValue('topup.vnd_per_credit'));
  const minPayout = Number(settingValue('ai.payout_min_vnd'));
  const start = minPayout + perCredit * 10;
  grantAiRevenue(center.slug, start);

  await page.goto(adminUrl(center.slug, '/wallet'));
  const card = page.getByRole('region', { name: /Ví doanh thu AI/ });
  await expect(card).toBeVisible();
  await expect(card.getByText(/Phần chia từ AI Credit/)).toBeVisible();

  // Đổi 3 credit theo giá nạp.
  await card.getByRole('button', { name: 'Đổi sang Pass Code' }).click();
  const convert = page.getByRole('dialog', { name: 'Đổi doanh thu sang credit' });
  await convert.getByLabel('Số credit muốn đổi').fill('3');
  await expect(convert.getByText(/Trừ .* khỏi doanh thu AI/)).toBeVisible();
  await convert.getByRole('button', { name: 'Đổi sang credit' }).click();
  await expect(card.getByText('Đã đổi 3 credit vào ví.')).toBeVisible();
  await expect(card.getByText('Đổi sang credit').first()).toBeVisible();

  // Rút đúng mức tối thiểu: tiền trừ ngay, yêu cầu hiện "Chờ Moov chuyển".
  await card.getByRole('button', { name: 'Rút tiền' }).click();
  const payout = page.getByRole('dialog', { name: 'Rút tiền doanh thu AI' });
  await payout.getByLabel('Số tiền muốn rút').fill(String(minPayout));
  await payout.getByLabel('Ngân hàng').fill('Vietcombank');
  await payout.getByLabel('Số tài khoản').fill('0123456789');
  await payout.getByLabel('Tên chủ tài khoản').fill('Nguyen Van A');
  await payout.getByRole('button', { name: 'Gửi yêu cầu rút' }).click();
  await expect(card.getByText(/Đã gửi yêu cầu rút/)).toBeVisible();
  await expect(card.getByText('Chờ Moov chuyển', { exact: true })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('trung tâm chưa có doanh thu thì thẻ vẫn hiện, hai nút khoá', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.goto(adminUrl(center.slug, '/wallet'));
  const card = page.getByRole('region', { name: /Ví doanh thu AI/ });
  await expect(card).toBeVisible();
  await expect(card.getByRole('button', { name: 'Rút tiền' })).toBeDisabled();
  await expect(card.getByRole('button', { name: 'Đổi sang Pass Code' })).toBeDisabled();
});
