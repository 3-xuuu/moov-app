import { expect, test } from '@playwright/test';
import { isUsdProvider, PROVIDER_ORDER } from '../src/features/buy/buyApi';
import { maskedSecret } from '../src/features/center-admin/ui/shop/gatewayFormat';
import { draftCourse, grantCredits, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

// Phần thuần (không cần trình duyệt, api hay DB).
test.describe('logic thuần của cổng riêng', () => {
  test('chữ che chỉ hiện 4 ký tự cuối', () => {
    expect(maskedSecret('1234')).toBe('••••1234');
    expect(maskedSecret(undefined)).toBe('••••');
  });

  test('PayPal và Stripe tính bằng USD, VNPAY và chuyển khoản bằng VND; cổng tự xác nhận xếp trước chuyển khoản', () => {
    expect(isUsdProvider('PAYPAL')).toBe(true);
    expect(isUsdProvider('STRIPE')).toBe(true);
    expect(isUsdProvider('VNPAY')).toBe(false);
    expect(isUsdProvider('BANK_QR')).toBe(false);
    expect(isUsdProvider(null)).toBe(false);
    expect(PROVIDER_ORDER).toEqual(['VNPAY', 'PAYPAL', 'STRIPE', 'BANK_QR']);
  });
});

const VNPAY_SECRET = 'e2e-vnpay-hash-secret-9876';
const STRIPE_KEY = 'rk_test_e2eStripeRestrictedKey4321';
const STRIPE_HOOK = 'whsec_e2eStripeWebhookSecret5555';

test.describe('màn nhận tiền và trang mua (cần stack dev)', () => {
  test.beforeEach(() => resetRateLimits());

  test('chủ trung tâm kết nối VNPAY và Stripe: khoá chỉ ghi, màn chỉ hiện 4 ký tự cuối; trang mua hiện các cách trả tiền đã kết nối', async ({ page, browser }) => {
    const center = await ownerOfNewCenter(page);
    grantCredits(center.slug, 5);
    draftCourse(center.slug, 'Khoa hoc lap trinh thu');

    await page.goto(adminUrl(center.slug, '/shop/payments'));
    await expect(page.getByRole('heading', { name: 'VNPAY của trung tâm' })).toBeVisible();
    await expect(page.getByText('Chưa kết nối')).toHaveCount(3);
    // Không tràn ngang ở điện thoại, kể cả khi mở hướng dẫn (địa chỉ IPN dài tự xuống dòng).
    await page.getByText('Hướng dẫn kết nối').first().click();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

    // VNPAY: nhập, lưu; ô khoá được xoá và màn chỉ hiện "đã đặt ••••9876".
    const vnpay = page.getByRole('article').filter({ hasText: 'VNPAY của trung tâm' });
    await vnpay.getByLabel('Mã website (TmnCode)').fill('E2ETMN01');
    await vnpay.getByLabel('Chuỗi bí mật (HashSecret)').fill(VNPAY_SECRET);
    await vnpay.getByRole('button', { name: 'Kết nối' }).click();
    await expect(vnpay.getByText('Đã lưu. Khoá được mã hoá và không hiện lại.')).toBeVisible();
    await expect(vnpay.getByText('đã đặt ••••9876')).toBeVisible();
    await expect(vnpay.getByLabel('Chuỗi bí mật (HashSecret)')).toHaveValue('');
    await expect(vnpay.getByLabel('Chuỗi bí mật (HashSecret)')).toHaveAttribute('type', 'password');
    await vnpay.getByText('Hướng dẫn kết nối').click();
    await expect(vnpay.getByTestId('gw-url-VNPAY')).toContainText('/api/public/payments/centers/');
    await expect(vnpay.getByTestId('gw-url-VNPAY')).toContainText('/vnpay/ipn');

    // Tải lại trang: khoá không có trong trang (cả chữ lẫn giá trị ô nhập).
    await page.reload();
    await expect(page.getByText('đã đặt ••••9876')).toBeVisible();
    expect(await page.content()).not.toContain(VNPAY_SECRET);

    // Stripe: secret key đầy đủ bị từ chối; restricted key nhận, nhưng chưa dùng được cho tới khi có signing secret.
    const stripe = page.getByRole('article').filter({ hasText: 'Stripe của trung tâm' });
    await stripe.getByLabel('Restricted key (rk_...)').fill('sk_live_' + 'A'.repeat(30));
    await stripe.getByRole('button', { name: 'Kết nối' }).click();
    await expect(stripe.getByText(/Không nhận secret key đầy đủ/)).toBeVisible();
    await stripe.getByLabel('Restricted key (rk_...)').fill(STRIPE_KEY);
    await stripe.getByRole('button', { name: 'Kết nối' }).click();
    await expect(stripe.getByText('Thiếu signing secret')).toBeVisible();
    await stripe.getByLabel('Signing secret của webhook (whsec_...)').fill(STRIPE_HOOK);
    await stripe.getByRole('button', { name: 'Cập nhật khoá' }).click();
    await expect(stripe.getByText('Đã kết nối')).toBeVisible();
    await expect(stripe.getByText('đã đặt ••••4321')).toBeVisible();
    await stripe.getByText('Hướng dẫn kết nối').click();
    await expect(stripe.getByTestId('gw-url-STRIPE')).toContainText('/api/public/payments/stripe/webhook/');
    expect(await page.content()).not.toContain(STRIPE_KEY);
    expect(await page.content()).not.toContain(STRIPE_HOOK);

    // Sản phẩm có giá USD.
    await page.goto(adminUrl(center.slug, '/shop/products'));
    await page.getByRole('button', { name: 'Thêm sản phẩm' }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Mã nội bộ').fill('E2E-GW');
    await dialog.getByLabel('Tên hiện cho phụ huynh').fill('Sân khấu thử');
    await dialog.getByText('Khoa hoc lap trinh thu').click();
    await dialog.getByLabel('Giá (đồng)').fill('599000');
    await dialog.getByLabel(/Giá USD cho PayPal và Stripe/).fill('2400');
    await dialog.getByRole('button', { name: 'Lưu', exact: true }).click();
    await expect(page.getByText('Đã lưu sản phẩm.')).toBeVisible();

    // Phụ huynh: thấy VNPAY và Stripe (không có chuyển khoản vì chưa đặt tài khoản, không có PayPal vì chưa kết nối); chọn Stripe thì giá là USD.
    const parentContext = await browser.newContext({ locale: 'vi-VN' });
    const parent = await parentContext.newPage();
    await parent.goto(`http://${center.slug}.app.localhost:3000/buy`);
    await expect(parent.getByText('Thẻ hoặc quét QR bằng app ngân hàng')).toBeVisible();
    await expect(parent.getByText('Thẻ quốc tế (Stripe, thanh toán bằng USD)')).toBeVisible();
    await expect(parent.getByText('PayPal (thanh toán bằng USD)')).toHaveCount(0);
    await expect(parent.getByText('Chuyển khoản ngân hàng (VietQR)')).toHaveCount(0);
    await parent.getByText('Thẻ quốc tế (Stripe, thanh toán bằng USD)').click();
    // Định dạng USD theo ngôn ngữ trình duyệt (vi: "24,00 US$"); tổng tiền theo USD, không phải 599.000 đồng.
    await expect(parent.getByText(/24,00\s*US\$|\$24\.00/).first()).toBeVisible();
    await expect(parent.getByRole('button', { name: /^Trả tiền .*(US\$|\$)/ })).toBeVisible();
    await parentContext.close();

    // Gỡ VNPAY: cửa hàng chỉ còn Stripe.
    await page.goto(adminUrl(center.slug, '/shop/payments'));
    await page.getByRole('article').filter({ hasText: 'VNPAY của trung tâm' }).getByRole('button', { name: 'Gỡ kết nối' }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Gỡ kết nối' }).click();
    await expect(page.getByText('Đã gỡ kết nối. Cửa hàng ngừng nhận đơn qua cổng này.')).toBeVisible();
  });
});
