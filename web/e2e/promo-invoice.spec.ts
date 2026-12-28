import { expect, test, type Browser, type Page } from '@playwright/test';
import { grantCredits, lapsePromoHold, latestOtp, moovPromo, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter, signInAsMoovAdmin, unique } from './helpers';
import { studentWithCourse } from './studentFlow';
import { payViaIpn } from './vnpay';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Thông tin người mua gõ cho hoá đơn: không được nằm trong trình duyệt hay console. */
const BUYER = { name: 'Nguyen Thi Bi Mat', taxCode: '079123456789', address: '12 Duong Kin Dao', email: 'ke-toan-rieng@example.com', note: 'Ghi chu rieng tu 42' };

/** Ảnh để người xem lại giao diện ở hai bề rộng: chỉ chụp khi đặt `E2E_SHOTS=<thư mục>`. */
async function shot(page: Page, name: string, widths = [1280, 390]) {
  if (!process.env.E2E_SHOTS) return;
  const before = page.viewportSize()!;
  for (const width of widths) {
    await page.setViewportSize({ width, height: before.height });
    await page.screenshot({ path: `${process.env.E2E_SHOTS}/${name}-${width}.png`, fullPage: true });
  }
  await page.setViewportSize(before);
}

const noOverflow = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

/** Trang mới (không đăng nhập) của người mua, ghi lại mọi dòng console. */
async function newBuyer(browser: Browser) {
  const context = await browser.newContext({ locale: 'vi-VN', viewport: test.info().project.use.viewport });
  const page = await context.newPage();
  const logs: string[] = [];
  page.on('console', (message) => logs.push(message.text()));
  return { context, page, logs };
}

async function expectNoBuyerDetails(page: Page, logs: string[]) {
  const dump = await page.evaluate(() => JSON.stringify(Object.entries(localStorage)) + JSON.stringify(Object.entries(sessionStorage)) + location.href);
  for (const value of Object.values(BUYER)) {
    expect(dump).not.toContain(value);
    expect(logs.join('\n')).not.toContain(value);
  }
}

/** Trung tâm có tài khoản ngân hàng, một khoá, một gói 599.000đ và một mã giảm 20%. */
async function shopWithCode(page: Page, maxUses: number | null = null) {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 5);
  const origin = new URL(page.url()).origin;
  const send = async (method: 'post' | 'put', path: string, data: unknown) => {
    const res = await page.request[method](`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await send('post', '/courses', { title: 'Khoa co ma giam gia' });
  await send('put', '/payment-accounts/bank', { bankCode: 'VCB', accountNumber: '0123456789', accountName: 'TRUNG TAM E2E' });
  await send('post', '/shop/products', { sku: 'E2E-6', kind: 'SINGLE', name: 'Khoá giảm giá', durationMonths: 6, priceVnd: 599000, active: true, courseIds: [course.id] });
  await send('post', '/shop/promo-codes', { scope: 'COURSE', code: 'E2E20', discountType: 'PERCENT', percent: 20, maxUses });
  return { center, buy: `http://${center.slug}.app.localhost:3000/buy` };
}

/** Điền form mua kèm mã E2E20 và đặt đơn chuyển khoản; trả id đơn. */
async function orderWithCode(page: Page, buy: string, email: string) {
  await page.goto(buy);
  await fillOrder(page, email);
  await page.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();
  await expect(page).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  return page.url().split('/').pop()!;
}

async function fillOrder(page: Page, email: string) {
  await page.getByLabel('Email phụ huynh').fill(email);
  await page.getByLabel(/Tôi đồng ý/).check();
  await page.getByLabel('Mã giảm giá', { exact: true }).fill('e2e20');
  await page.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(page.getByText('Đang dùng mã giảm giá E2E20')).toBeVisible();
}

const qr = (page: Page) => page.getByAltText('Mã QR chuyển khoản VietQR');

test('mua khoá bằng chuyển khoản kèm mã và yêu cầu hoá đơn; chủ trung tâm nhận tiền, ghi số hoá đơn; người mua thấy mã kích hoạt và số hoá đơn', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { buy } = await shopWithCode(page);
  const { context, page: buyer, logs } = await newBuyer(browser);

  await buyer.goto(buy);
  await expect(buyer.getByRole('button', { name: /^Chuyển khoản 599\.000/ })).toBeVisible();
  await fillOrder(buyer, 'phuhuynh@example.com');
  await expect(buyer.locator('s')).toContainText('599.000');
  await buyer.getByLabel('Tôi cần xuất hoá đơn').check();
  await buyer.getByLabel('Họ tên người mua').fill(BUYER.name);
  await buyer.getByLabel('Số định danh (không bắt buộc)').fill('123');
  await buyer.getByLabel('Địa chỉ (không bắt buộc)').fill(BUYER.address);
  await buyer.getByLabel('Email nhận hoá đơn').fill(BUYER.email);
  await buyer.getByLabel('Ghi chú (không bắt buộc)').fill(BUYER.note);
  // Api chỉ ra ô sai: con trỏ tới đó, chưa đặt đơn.
  await buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();
  await expect(buyer.getByLabel('Số định danh (không bắt buộc)')).toBeFocused();
  await expect(buyer.getByLabel('Số định danh (không bắt buộc)')).toHaveAttribute('aria-invalid', 'true');
  await buyer.getByLabel('Số định danh (không bắt buộc)').fill(BUYER.taxCode);
  await noOverflow(buyer);
  await shot(buyer, 'buy-code-invoice');
  await buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();

  await expect(buyer).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  await expect(qr(buyer)).toBeVisible();
  await expect(buyer.getByText(/^Mức giảm được giữ đến \d{2}:\d{2}/)).toBeVisible();
  await expect(buyer.getByText(/479\.200/).first()).toBeVisible();
  await expectNoBuyerDetails(buyer, logs);
  await noOverflow(buyer);
  await shot(buyer, 'order-transfer-held');
  const ref = (await buyer.getByText(/^MOOV[A-Z0-9]{6}$/).textContent())!.slice(4);

  const owner = new URL(page.url()).origin;
  await page.goto(`${owner}/admin/shop`);
  await page.getByRole('row').filter({ hasText: ref }).getByRole('button', { name: 'Đã nhận tiền' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Đã nhận tiền' }).click();
  await expect(page.getByText(`Đã xác nhận đơn ${ref}, mã đã gửi.`)).toBeVisible();
  await page.goto(`${owner}/admin/shop/invoices`);
  await page.getByRole('link', { name: new RegExp(ref) }).click();
  await expect(page.getByText(BUYER.name)).toBeVisible();
  await page.getByLabel('Số hoá đơn').fill('HD-0001');
  await page.getByRole('button', { name: 'Đã xuất hoá đơn' }).click();
  await expect(page.getByText(/Đã ghi hoá đơn/)).toBeVisible();

  await buyer.reload();
  await expect(buyer.getByText(/^[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$/)).toBeVisible();
  await expect(buyer.getByText('Số hoá đơn: HD-0001')).toBeVisible();
  await expectNoBuyerDetails(buyer, logs);
  await noOverflow(buyer);
  await shot(buyer, 'order-paid-invoice');
  await context.close();
});

test('hết thời gian giữ mức giảm: không có mã QR, "giữ mức giảm" đưa QR trở lại; lượt cuối đã sang đơn khác thì mời đặt đơn không mã', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { buy } = await shopWithCode(page, 1);
  const first = await newBuyer(browser);
  const orderId = await orderWithCode(first.page, buy, 'dau-tien@example.com');

  lapsePromoHold(orderId);
  await first.page.reload();
  await expect(first.page.getByRole('heading', { level: 1, name: 'Hết thời gian giữ mức giảm' })).toBeVisible();
  await expect(qr(first.page)).toHaveCount(0);
  await expect(first.page.getByText('0123456789')).toHaveCount(0);
  await noOverflow(first.page);
  await shot(first.page, 'order-hold-lapsed');
  await first.page.getByRole('button', { name: 'Giữ mức giảm và thanh toán' }).click();
  await expect(qr(first.page)).toBeVisible();

  lapsePromoHold(orderId);
  const second = await newBuyer(browser);
  await orderWithCode(second.page, buy, 'nguoi-sau@example.com');
  await first.page.reload();
  await first.page.getByRole('button', { name: 'Giữ mức giảm và thanh toán' }).click();
  await expect(first.page.getByText('Mã giảm giá đã hết lượt. Bạn có thể đặt đơn mới không dùng mã.')).toBeVisible();
  await expect(qr(first.page)).toHaveCount(0);
  await first.page.getByRole('link', { name: 'Đặt đơn mới không dùng mã' }).click();
  await expect(first.page.getByRole('button', { name: /^Chuyển khoản 599\.000/ })).toBeVisible();
  await first.context.close();
  await second.context.close();
});

test('mã đã dùng cho đơn chưa trả: mở hay huỷ đơn đó ngay ở trang mua; huỷ xong cùng email dùng lại được mã; huỷ ở trang đơn cũng vậy', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { buy } = await shopWithCode(page);
  const { context, page: buyer } = await newBuyer(browser);
  const orderId = await orderWithCode(buyer, buy, 'mot-lan@example.com');

  await buyer.goto(buy);
  await fillOrder(buyer, 'mot-lan@example.com');
  await buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();
  await expect(buyer.getByRole('link', { name: 'Mở đơn đó' })).toHaveAttribute('href', `/buy/orders/${orderId}`);
  await noOverflow(buyer);
  await shot(buyer, 'buy-code-used');
  await buyer.getByRole('button', { name: 'Huỷ đơn' }).click();
  await expect(buyer.getByRole('dialog')).toContainText('Đừng huỷ nếu bạn đã chuyển tiền');
  await buyer.getByRole('dialog').getByRole('button', { name: 'Huỷ đơn' }).click();
  await expect(buyer.getByText('Đã huỷ đơn. Bấm trả tiền để đặt đơn mới.')).toBeVisible();
  await buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();
  await expect(buyer).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  await expect(buyer).not.toHaveURL(new RegExp(orderId));

  await buyer.getByRole('button', { name: 'Huỷ đơn' }).click();
  await buyer.getByRole('dialog').getByRole('button', { name: 'Huỷ đơn' }).click();
  await expect(buyer.getByRole('heading', { level: 1, name: /huỷ/i })).toBeVisible();
  await expect(qr(buyer)).toHaveCount(0);
  await orderWithCode(buyer, buy, 'mot-lan@example.com');
  await expect(qr(buyer)).toBeVisible();
  await context.close();
});

test('nạp code kèm mã của Moov và hoá đơn: VNPAY thu đúng số đã giảm, ví nhận đủ code, Moov admin thấy yêu cầu', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const code = unique('NAP').toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 24);
  moovPromo('CENTER_CREDIT', code, 20);
  const center = await ownerOfNewCenter(page);
  await page.route('https://sandbox.vnpayment.vn/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>VNPAY sandbox (e2e)</h1>' }));

  await page.goto(adminUrl(center.slug, '/wallet/topup'));
  await page.getByRole('radio', { name: /^100 code/ }).check();
  const summary = page.getByRole('region', { name: 'Tóm tắt' });
  await summary.getByLabel('Mã giảm giá', { exact: true }).fill(code);
  await summary.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(summary.getByText(`Đang dùng mã giảm giá ${code}`)).toBeVisible();
  await expect(summary.locator('s')).toContainText('2.500.000');
  await page.getByLabel('Tôi cần xuất hoá đơn').check();
  await page.getByLabel('Tên đơn vị').fill(BUYER.name);
  await page.getByLabel('Mã số thuế').fill('0312345678');
  await page.getByLabel('Địa chỉ', { exact: true }).fill(BUYER.address);
  await page.getByLabel('Email nhận hoá đơn').fill(BUYER.email);
  await noOverflow(page);
  await shot(page, 'topup-code');
  await page.getByRole('button', { name: /^Thanh toán 2\.000\.000/ }).click();

  await page.waitForURL(/sandbox\.vnpayment\.vn/);
  expect(new URL(page.url()).searchParams.get('vnp_Amount')).toBe('200000000');
  const ref1 = new URL(page.url()).searchParams.get('vnp_TxnRef');

  // Bỏ dở rồi nhập lại mã: đang được giữ cho đơn đó, đi tiếp đúng đơn cũ (không có đơn thứ hai).
  await page.goto(adminUrl(center.slug, '/wallet/topup'));
  await page.getByRole('radio', { name: /^100 code/ }).check();
  await summary.getByLabel('Mã giảm giá', { exact: true }).fill(code);
  await summary.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(summary.getByText(/^Mã giảm giá đang được giữ tới \d{2}:\d{2}/)).toBeVisible();
  await summary.getByRole('button', { name: /^Tiếp tục đơn trước, trả 2\.000\.000/ }).click();
  await page.waitForURL(/sandbox\.vnpayment\.vn/);
  expect(new URL(page.url()).searchParams.get('vnp_TxnRef')).toBe(ref1);

  const orderId = await payViaIpn(page.request, page.url());
  await page.goto(`/payments/topup/${orderId}`);
  await page.waitForURL((url) => url.host === `${center.slug}.app.localhost:3000` && url.pathname === '/admin/wallet');
  await expect(page.getByRole('region', { name: 'Ví code (tạo mã)' })).toContainText('100 code');
  const history = page.getByRole('region', { name: 'Đơn nạp code' });
  await expect(history).toContainText(code);
  await expect(history).toContainText('2.000.000');
  await expect(history.getByText(/Đã gửi yêu cầu xuất hoá đơn/)).toBeVisible();
  await noOverflow(page);
  await shot(page, 'wallet-history');
  await expectNoBuyerDetails(page, []);

  const moov = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  await signInAsMoovAdmin(moov);
  await moov.goto('/moov-admin/invoices');
  const ref = orderId.replaceAll('-', '').slice(-6).toUpperCase();
  await expect(moov.locator('a').filter({ hasText: center.name }).or(moov.locator('a').filter({ hasText: ref })).first()).toBeVisible();
  await moov.context().close();
});

test('mua Kim cương ở chế độ phụ huynh kèm mã giảm giá: nút và cổng thu cùng một số; đơn hiện trong danh sách', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const code = unique('KC').toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 24);
  moovPromo('STUDENT_AI', code, 50);
  const { student, home, email } = await studentWithCourse(page, browser, 1);
  await student.route('https://sandbox.vnpayment.vn/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>VNPAY sandbox (e2e)</h1>' }));

  await student.goto(`${home}/parent`);
  await student.getByRole('button', { name: 'Gửi mã xác minh' }).click();
  await student.getByLabel('Mã xác minh 6 số').fill(latestOtp(email, 'parent-pin-otp'));
  await student.getByLabel('PIN mới (4 số)').fill('4827');
  await student.getByLabel('Nhập lại PIN').fill('4827');
  await student.getByRole('button', { name: 'Lưu PIN' }).click();

  const section = student.getByRole('region', { name: 'Kim cương', exact: true });
  const pay = section.getByRole('button', { name: /^Trả \d/ });
  await expect(pay).toBeVisible();
  const money = async () => Number((await pay.textContent())!.replace(/[^0-9]/g, ''));
  const full = await money();
  await section.getByLabel('Mã giảm giá', { exact: true }).fill(code);
  await section.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(section.getByText(`Đang dùng mã giảm giá ${code}`)).toBeVisible();
  const discounted = await money();
  expect(discounted).toBe(full - Math.floor(full / 2));
  await noOverflow(student);
  await shot(student, 'parent-diamonds-code');
  await pay.click();

  await student.waitForURL(/sandbox\.vnpayment\.vn/);
  expect(new URL(student.url()).searchParams.get('vnp_Amount')).toBe(String(discounted * 100));
  await payViaIpn(student.request, student.url());
  await student.goto(`${home}/parent`);
  const orders = student.getByRole('region', { name: 'Đơn mua Kim cương' });
  await expect(orders).toContainText('Đã trả');
  await expect(orders).toContainText(code);
});

test('cổng từ chối vì mã hết lượt: trang đơn và hai trang kết quả nói chưa thu tiền, không "đang chờ xác nhận"', async ({ page, browser }) => {
  const { buy } = await shopWithCode(page);
  const { context, page: buyer } = await newBuyer(browser);
  await orderWithCode(buyer, buy, 'bi-tu-choi@example.com');
  // Chỉ PayPal mới ra trạng thái này (từ chối capture); dev không gọi PayPal nên giả câu trả lời đọc đơn.
  await buyer.route('**/api/public/shop/orders/*', async (route) => {
    const response = await route.fetch();
    await route.fulfill({ response, json: { ...(await response.json()), provider: 'PAYPAL', transfer: null, promoRefused: true } });
  });
  await buyer.reload();
  await expect(buyer.getByRole('heading', { level: 1, name: 'Chưa thu tiền' })).toBeVisible();
  await expect(buyer.getByRole('link', { name: 'Đặt đơn mới' })).toHaveAttribute('href', /^\/buy\?product=/);
  await expect(qr(buyer)).toHaveCount(0);
  await expect(buyer.getByText(/Đang chờ|chờ xác nhận/)).toHaveCount(0);
  await shot(buyer, 'order-refused');

  const id = '00000000-0000-4000-8000-000000000001';
  await buyer.route(`**/api/public/payments/ai/${id}`, (route) => route.fulfill({ json: { status: 'PENDING', credits: 100, centerSlug: 'trung-tam', promoRefused: true } }));
  await buyer.goto(`http://app.localhost:3000/payments/ai/${id}`);
  await expect(buyer.getByText(/Mã giảm giá đã hết lượt nên chưa thu tiền/)).toBeVisible();
  await expect(buyer.getByRole('link', { name: 'Đặt đơn mới' })).toHaveAttribute('href', /\/\/trung-tam\.app\.localhost:\d+\/parent$/);
  await buyer.route(`**/api/public/payments/topups/${id}`, (route) => route.fulfill({ json: { centerSlug: 'khong-co', status: 'PENDING', promoRefused: true } }));
  await buyer.goto(`http://app.localhost:3000/payments/topup/${id}`);
  await expect(buyer.getByText(/Mã giảm giá đã hết lượt nên chưa thu tiền/)).toBeVisible();
  await expect(buyer).toHaveURL(new RegExp(`/payments/topup/${id}$`));
  await context.close();
});
