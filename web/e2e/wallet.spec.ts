import { expect, test, type Page } from '@playwright/test';
import { blockForMinTopup, resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';
import { payViaIpn } from './vnpay';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Trang VNPAY sandbox không gọi thật: trả trang giả để test đọc link thanh toán web vừa dựng. */
async function stubVnpay(page: Page) {
  await page.route('https://sandbox.vnpayment.vn/**', (route) =>
    route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>VNPAY sandbox (e2e)</h1>' }),
  );
}

/** Một dòng sổ credit: dòng bảng ở máy tính, thẻ ở điện thoại. */
function ledgerEntry(page: Page, text: string) {
  return page.getByRole('region', { name: 'Sổ credit' }).locator('tr:visible, li:visible').filter({ hasText: text });
}

/** Bấm thanh toán, giả VNPAY gọi IPN, rồi đi đường VNPAY trả khách về (trang Moov chuyển sang Ví của trung tâm). */
async function payAndReturn(page: Page, slug: string) {
  await page.getByRole('button', { name: /^Thanh toán/ }).click();
  await page.waitForURL(/sandbox\.vnpayment\.vn/);
  const orderId = await payViaIpn(page.request, page.url());
  // VNPAY gắn tham số vnp_* vào link quay về; web bỏ qua chúng (kết quả thật là IPN).
  await page.goto(`/payments/topup/${orderId}?vnp_ResponseCode=00&vnp_TxnRef=${orderId.replaceAll('-', '')}`);
  await page.waitForURL((url) => url.host === `${slug}.app.localhost:3000` && url.pathname === '/admin/wallet' && url.searchParams.get('order') === orderId);
}

test('chủ trung tâm nạp credit qua VNPAY, ví và sổ cập nhật', async ({ page }, testInfo) => {
  const center = await ownerOfNewCenter(page);
  await stubVnpay(page);

  await page.goto(adminUrl(center.slug, '/wallet'));
  await expect(page.getByRole('heading', { name: 'Ví & Thanh toán', level: 1 })).toBeVisible();
  const balance = page.getByRole('region', { name: 'Ví credit (tạo mã)' });
  await expect(balance).toContainText('0 credit');
  await expect(page.getByText('Chưa có giao dịch nào.', { exact: false })).toBeVisible();

  await page.getByRole('link', { name: 'Nạp thêm credit' }).click();
  await expect(page.getByRole('heading', { name: 'Nạp credit', level: 1 })).toBeVisible();
  await page.getByRole('radio', { name: /^100 credit/ }).check();
  const summary = page.getByRole('region', { name: 'Tóm tắt' });
  await expect(summary).toContainText('2.500.000 ₫');

  await payAndReturn(page, center.slug);
  await expect(page.getByText('Đã cộng 100 credit vào ví.')).toBeVisible();
  await expect(balance).toContainText('100 credit');
  const row = ledgerEntry(page, 'Nạp VNPAY');
  await expect(row).toContainText('+100');
  await expect(row).toContainText('Nguyễn Văn E2E');
  // Chip credit trên thanh trên (cùng số dư) cũng đã mới. Điện thoại: chip nằm trong menu đang đóng.
  if (testInfo.project.name === 'desktop') await expect(page.getByRole('link', { name: /Credit\s*100/ })).toBeVisible();

  // Lọc sổ theo loại (trên URL).
  await page.getByRole('button', { name: 'Tạo lô', exact: true }).click();
  await expect(page).toHaveURL(/type=CODE_ISSUE/);
  await expect(page.getByText('Không có giao dịch loại này.')).toBeVisible();
  await page.getByRole('button', { name: 'Nạp', exact: true }).click();
  await expect(ledgerEntry(page, 'Nạp VNPAY')).toBeVisible();

  // Đóng thông báo kết quả thì bỏ ?order= khỏi URL.
  await page.getByRole('button', { name: 'Đóng' }).click();
  await expect(page.getByText('Đã cộng 100 credit vào ví.')).toHaveCount(0);
  await expect(page).not.toHaveURL(/order=/);
});

test('trung tâm bị khoá vì chưa nạp mức tối thiểu thấy lý do và mở lại ngay khi nạp đủ', async ({ page }) => {
  const original = settingValue('min_topup');
  setSetting('min_topup', '{"period": "MONTH", "credits": 50, "grace_days": 30}');
  try {
    const center = await ownerOfNewCenter(page);
    await stubVnpay(page);
    blockForMinTopup(center.slug);

    await page.goto(adminUrl(center.slug, '/codes'));
    await expect(page.getByRole('heading', { name: 'Nạp tối thiểu để mở lại nút Tạo mã' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Tạo lô mã' })).toBeDisabled();
    await expect(page.getByText('Còn thiếu 50 credit', { exact: false })).toBeVisible();

    await page.getByRole('region').getByRole('link', { name: 'Nạp 50 credit' }).click();
    await expect(page).toHaveURL(/\/admin\/wallet\/topup\?credits=50/);
    await expect(page.getByRole('radio', { name: /^50 credit/ })).toBeChecked();
    await expect(page.getByText('Tối thiểu tháng', { exact: true })).toBeVisible();

    await payAndReturn(page, center.slug);
    await expect(page.getByText('Đã cộng 50 credit vào ví.')).toBeVisible();
    // Tạo 70 ngày trước: 50 credit đủ cho kỳ đầu (đã quá hạn), kỳ thứ hai đang trong 30 ngày chờ nên vẫn còn thiếu 50.
    await expect(page.getByRole('region', { name: 'Mức nạp tối thiểu' })).toContainText('Nạp thêm 50 credit trước');

    // Api gỡ khoá ngay trong lần cộng credit, không chờ job.
    await page.goto(adminUrl(center.slug, '/codes'));
    await expect(page.getByRole('button', { name: 'Tạo lô mã' })).toBeEnabled();
    await expect(page.getByRole('heading', { name: 'Nạp tối thiểu để mở lại nút Tạo mã' })).toHaveCount(0);
  } finally {
    setSetting('min_topup', original);
  }
});

test('chủ trung tâm bật tắt bảng xếp hạng của app học sinh', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.goto(adminUrl(center.slug, '/branding'));
  const toggle = page.getByRole('switch', { name: 'Hiện bảng xếp hạng tuần trong app học sinh' });
  const before = await toggle.isChecked();

  await toggle.click();
  await expect(toggle).toBeChecked({ checked: !before });
  await page.reload();
  await expect(page.getByRole('switch', { name: 'Hiện bảng xếp hạng tuần trong app học sinh' })).toBeChecked({ checked: !before });

  await page.getByRole('switch', { name: 'Hiện bảng xếp hạng tuần trong app học sinh' }).click();
  await expect(page.getByRole('switch', { name: 'Hiện bảng xếp hạng tuần trong app học sinh' })).toBeChecked({ checked: before });
});
