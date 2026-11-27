import { expect, test, type Page } from '@playwright/test';
import { grantAiRevenue, resetRateLimits, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter, signInAsMoovAdmin } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name, exact: true }).click();
}

test('Moov admin xử lý yêu cầu rút tiền AI: đã chuyển khoản và từ chối (hoàn tiền, trung tâm thấy lý do)', async ({ page, browser, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  const min = Number(settingValue('ai.payout_min_vnd'));
  grantAiRevenue(center.slug, min * 2);
  const origin = new URL(page.url()).origin;
  const request = async (account: string) => {
    const res = await page.request.post(`${origin}/api/admin/ai-revenue/payouts`, {
      headers: { Origin: origin },
      data: { amountVnd: min, bankName: 'Vietcombank', accountNumber: account, accountName: 'Nguyen Van A', requestId: crypto.randomUUID() },
    });
    expect(res.ok(), await res.text()).toBeTruthy();
  };
  // Số tài khoản riêng mỗi lần chạy: hàng chờ của Moov admin gom yêu cầu của mọi trung tâm (cả các lần chạy trước).
  const stamp = String(Date.now()).slice(-8);
  const accountA = `11${stamp}`;
  const accountB = `22${stamp}`;
  await request(accountA);
  await request(accountB);

  // Moov admin ở phiên riêng; chủ trung tâm giữ phiên của mình để xem kết quả ở cuối.
  const moov = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? undefined, isMobile })).newPage();
  await signInAsMoovAdmin(moov);
  await openNav(moov, isMobile, 'Doanh thu AI');
  await expect(moov.getByRole('heading', { level: 1, name: 'Doanh thu AI' })).toBeVisible();

  const queue = moov.getByRole('list', { name: 'Yêu cầu rút tiền' });
  // Hàng chờ: thấy đủ thông tin ngân hàng để chuyển khoản.
  const first = queue.getByRole('listitem').filter({ hasText: accountA });
  await expect(first).toContainText('Vietcombank');
  await expect(first).toContainText('Nguyen Van A');
  await first.getByRole('button', { name: 'Đã chuyển khoản' }).click();
  const paid = moov.getByRole('dialog', { name: 'Xác nhận đã chuyển khoản' });
  await paid.getByLabel(/Ghi chú/).fill('GD 998877');
  await paid.getByRole('button', { name: 'Đã chuyển khoản' }).click();
  await expect(moov.getByText(/Đã ghi chuyển/)).toBeVisible();

  // Từ chối bắt buộc có lý do.
  const second = queue.getByRole('listitem').filter({ hasText: accountB });
  await second.getByRole('button', { name: 'Từ chối' }).click();
  const reject = moov.getByRole('dialog', { name: 'Từ chối yêu cầu rút tiền' });
  await reject.getByLabel(/Lý do/).fill('Sai tên chủ tài khoản');
  await reject.getByRole('button', { name: 'Từ chối và hoàn tiền' }).click();
  await expect(moov.getByText(/Đã từ chối và hoàn/)).toBeVisible();

  await moov.getByRole('button', { name: 'Đã chuyển', exact: true }).click();
  await expect(queue.getByRole('listitem').filter({ hasText: accountA })).toContainText('GD 998877');
  await moov.getByRole('button', { name: 'Đã từ chối' }).click();
  await expect(queue.getByRole('listitem').filter({ hasText: accountB })).toContainText('Sai tên chủ tài khoản');
  expect(await moov.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Trung tâm thấy yêu cầu bị từ chối kèm lý do, tiền đã hoàn.
  await page.goto(adminUrl(center.slug, '/wallet'));
  await expect(page.getByText(/Sai tên chủ tài khoản/).first()).toBeVisible();
});

test('Moov admin sửa gói AI Credit và giá gợi ý, lưu rồi trả lại giá trị cũ; gói sai bị api từ chối', async ({ page, isMobile }) => {
  await signInAsMoovAdmin(page);
  await openNav(page, isMobile, 'Cài đặt');

  const packs = page.getByLabel('Các gói bán');
  const originalPacks = await packs.inputValue();
  const costHint = page.getByLabel('Giá một gợi ý (AI Credit)');
  const originalCost = await costHint.inputValue();
  const panel = page.locator('form').filter({ has: packs });
  const costPanel = page.locator('form').filter({ has: costHint });

  // Gói trùng số credit: api từ chối, giá trị cũ vẫn giữ.
  await packs.fill('100 79000\n100 99000');
  await panel.getByRole('button', { name: 'Lưu' }).click();
  await expect(panel.getByRole('alert')).toBeVisible();

  await packs.fill(`${originalPacks}\n5000 3500000`);
  await panel.getByRole('button', { name: 'Lưu' }).click();
  await expect(panel.getByText('Đã lưu.')).toBeVisible();
  await costHint.fill(originalCost === '2' ? '3' : '2');
  await costPanel.getByRole('button', { name: 'Lưu' }).click();
  await expect(costPanel.getByText('Đã lưu.')).toBeVisible();

  await page.reload();
  await expect(page.getByLabel('Các gói bán')).toHaveValue(`${originalPacks}\n5000 3500000`);
  await page.getByLabel('Các gói bán').fill(originalPacks);
  await page.locator('form').filter({ has: page.getByLabel('Các gói bán') }).getByRole('button', { name: 'Lưu' }).click();
  await expect(page.getByText('Đã lưu.').first()).toBeVisible();
  await page.getByLabel('Giá một gợi ý (AI Credit)').fill(originalCost);
  await page.locator('form').filter({ has: page.getByLabel('Giá một gợi ý (AI Credit)') }).getByRole('button', { name: 'Lưu' }).click();
  await expect(page.getByText('Đã lưu.').first()).toBeVisible();
});
