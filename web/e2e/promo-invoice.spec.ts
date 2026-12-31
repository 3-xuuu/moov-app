import { expect, test, type Browser, type Page } from '@playwright/test';
import { grantCredits, lapsePromoHold, latestOtp, moovPromo, resetRateLimits, setBillingCountry, setSetting, settingValue, setShopPrice } from './devDb';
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

/** Mở chế độ phụ huynh lần đầu: xác minh email rồi đặt PIN. */
async function openParentMode(student: Page, home: string, email: string) {
  await student.goto(`${home}/parent`);
  await student.getByRole('button', { name: 'Gửi mã xác minh' }).click();
  await student.getByLabel('Mã xác minh 6 số').fill(latestOtp(email, 'parent-pin-otp'));
  await student.getByLabel('PIN mới (4 số)').fill('4827');
  await student.getByLabel('Nhập lại PIN').fill('4827');
  await student.getByRole('button', { name: 'Lưu PIN' }).click();
}

/** Số tiền trên một nút hay dòng, bỏ mọi thứ không phải chữ số. */
const digits = async (target: ReturnType<Page['getByRole']>) => Number((await target.textContent())!.replace(/[^0-9]/g, ''));

/** Gọi API quản trị bằng phiên của chủ trung tâm đang mở ở `page`. */
async function adminPost(page: Page, path: string, data: unknown = {}) {
  const origin = new URL(page.url()).origin;
  const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
  expect(res.ok(), `${path}: ${await res.text()}`).toBeTruthy();
  return res.status() === 204 ? null : res.json();
}

/** Trả lời như thường (hay `json` giả) tới khi đặt `down`, sau đó lỗi 500: lượt ĐỌC LẠI hỏng khi màn đã có dữ liệu. */
async function breakable(page: Page, url: string, json?: unknown) {
  const state = { down: false, failed: 0 };
  await page.route(url, (route) => {
    if (state.down) {
      state.failed++;
      return route.fulfill({ status: 500, json: { code: 'HTTP_500', detail: 'down' } });
    }
    return json === undefined ? route.fallback() : route.fulfill({ json });
  });
  return state;
}

/** Mạng mất rồi có lại: React Query đọc lại các truy vấn đã cũ (quá 30 giây thì dùng `page.clock` để tua). */
const reconnect = (page: Page) =>
  page.evaluate(() => {
    window.dispatchEvent(new Event('offline'));
    window.dispatchEvent(new Event('online'));
  });

/** Đợi lượt đọc hỏng cả ba lần (hai lần thử lại) để React Query đặt trạng thái lỗi. */
async function allFailed(page: Page, ...states: Array<{ failed: number }>) {
  for (const state of states) await expect.poll(() => state.failed, { timeout: 40_000 }).toBeGreaterThanOrEqual(3);
  await page.waitForTimeout(500);
}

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
  // Người ở Việt Nam mua cá nhân: câu lỗi nói "số định danh" ở cả ô lẫn chỗ trên nút; sửa ô thì cả hai mất.
  await expect(buyer.getByText(/^Số định danh chưa đúng/)).toHaveCount(2);
  await expect(buyer.getByText('Mã số thuế chưa đúng.')).toHaveCount(0);
  await buyer.getByLabel('Số định danh (không bắt buộc)').fill(BUYER.taxCode);
  await expect(buyer.getByLabel('Số định danh (không bắt buộc)')).not.toHaveAttribute('aria-invalid', 'true');
  await expect(buyer.getByText(/^Số định danh chưa đúng/)).toHaveCount(0);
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

  // Lượt hỏi lại nền bị lỗi (cả hai lần thử lại): trang và mã QR vẫn còn.
  let failed = 0;
  await first.page.route('**/api/public/shop/orders/*', (route) => {
    failed++;
    return route.fulfill({ status: 500, json: { code: 'HTTP_500', detail: 'down' } });
  });
  await expect.poll(() => failed, { timeout: 40_000 }).toBeGreaterThanOrEqual(3);
  await first.page.waitForTimeout(1_000);
  await expect(qr(first.page)).toBeVisible();
  await first.page.unroute('**/api/public/shop/orders/*');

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
  const last = await orderWithCode(buyer, buy, 'mot-lan@example.com');
  await expect(qr(buyer)).toBeVisible();

  // Tiền vừa về trong lúc ô "mở hay huỷ" đang hiện: huỷ không được, và lời báo "đã thanh toán" ở lại để không trả lần nữa.
  resetRateLimits(); // bài này đã đặt nhiều đơn
  await buyer.goto(buy);
  await fillOrder(buyer, 'mot-lan@example.com');
  await buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();
  await expect(buyer.getByRole('link', { name: 'Mở đơn đó' })).toBeVisible();
  await adminPost(page, `/shop/orders/${last}/mark-paid`);
  await buyer.getByRole('button', { name: 'Huỷ đơn' }).click();
  await buyer.getByRole('dialog').getByRole('button', { name: 'Huỷ đơn' }).click();
  // Nói rõ đơn nào, gói nào đã trả: đó có thể là lần mua trước của một khoá khác, lần này vẫn phải trả tiền.
  await expect(buyer.getByText(/^Đơn [A-Z0-9]{6} \(Khoá giảm giá\) đã được thanh toán và đã dùng mã giảm giá này\. Không cần trả tiền thêm cho đơn đó\.$/)).toBeVisible();
  await expect(buyer.getByRole('link', { name: 'Mở đơn đó' })).toHaveAttribute('href', `/buy/orders/${last}`);
  await expect(buyer.getByRole('button', { name: 'Huỷ đơn' })).toHaveCount(0);
  await shot(buyer, 'buy-code-paid');
  await context.close();
});

test('lượt cuối của mã đang giữ cho đơn của chính mình: báo lúc đặt hay lúc hỏi giá đều mở hay huỷ được đơn đó', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { buy } = await shopWithCode(page, 1);
  const { context, page: buyer } = await newBuyer(browser);
  await buyer.goto(buy);
  await fillOrder(buyer, 'luot-cuoi@example.com');
  const other = await context.newPage();
  const orderId = await orderWithCode(other, buy, 'luot-cuoi@example.com');
  await other.close();

  // Lúc đặt: báo giá ở tab này còn cũ.
  await buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();
  await expect(buyer.getByRole('link', { name: 'Mở đơn đó' })).toHaveAttribute('href', `/buy/orders/${orderId}`);

  // Lúc hỏi giá: mở lại trang rồi áp mã.
  await buyer.goto(buy);
  await buyer.getByLabel('Mã giảm giá', { exact: true }).fill('e2e20');
  await buyer.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(buyer.getByRole('link', { name: 'Mở đơn đó' })).toHaveAttribute('href', `/buy/orders/${orderId}`);
  await shot(buyer, 'buy-code-used-up');
  await buyer.getByRole('button', { name: 'Huỷ đơn' }).click();
  await buyer.getByRole('dialog').getByRole('button', { name: 'Huỷ đơn' }).click();
  // Lượt được trả lại: mức giảm hiện lại ngay.
  await expect(buyer.getByText('Đang dùng mã giảm giá E2E20')).toBeVisible();
  await expect(buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ })).toBeVisible();
  // Hỏi giá lại gỡ ô "mở hay huỷ", nhưng lời báo đã huỷ vẫn còn; đổi mã thì mất.
  await expect(buyer.getByText(/^Đã huỷ đơn/)).toBeVisible();
  await noOverflow(buyer);
  await shot(buyer, 'buy-cancelled-after-recheck');
  await buyer.getByRole('button', { name: 'Bỏ mã giảm giá' }).click();
  await expect(buyer.getByText(/^Đã huỷ đơn/)).toHaveCount(0);
  await context.close();
});

test('huỷ đơn xong hỏi lại giá vẫn hết lượt: lời báo đã huỷ vẫn còn cạnh lỗi hết lượt', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { buy } = await shopWithCode(page, 1);
  const { context, page: buyer } = await newBuyer(browser);
  await orderWithCode(buyer, buy, 'van-het-luot@example.com');
  await buyer.goto(buy);
  await buyer.getByLabel('Mã giảm giá', { exact: true }).fill('e2e20');
  await buyer.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(buyer.getByRole('link', { name: 'Mở đơn đó' })).toBeVisible();
  // Giả: người khác lấy mất lượt vừa được trả lại trước lượt hỏi giá.
  await buyer.route('**/api/public/shop/promo-quote', (route) => route.fulfill({ status: 409, json: { code: 'PROMO_USED_UP', detail: 'used up' } }));
  await buyer.getByRole('button', { name: 'Huỷ đơn' }).click();
  await Promise.all([
    buyer.waitForResponse((r) => r.url().endsWith('/promo-quote')),
    buyer.getByRole('dialog').getByRole('button', { name: 'Huỷ đơn' }).click(),
  ]);
  await expect(buyer.getByText(/^Mã giảm giá đã hết lượt/)).toBeVisible();
  await expect(buyer.getByText(/^Đã huỷ đơn/)).toBeVisible();
  await context.close();
});

test('huỷ đúng đơn vừa đổi giá: nút "tiếp tục trả" không quay lại khi áp lại mã', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { center, buy } = await shopWithCode(page, 1);
  const { context, page: buyer } = await newBuyer(browser);
  await buyer.goto(buy);
  await fillOrder(buyer, 'huy-doi-gia@example.com');
  setShopPrice(center.slug, 'E2E-6', 699000);
  await buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();
  const resume = buyer.getByRole('button', { name: /^Tiếp tục trả/ });
  await expect(resume).toBeVisible();

  // Đơn vừa tạo giữ lượt cuối: áp lại mã thì ra ô "mở hay huỷ" của chính đơn đó.
  await buyer.getByRole('button', { name: 'Bỏ mã giảm giá' }).click();
  await buyer.getByLabel('Mã giảm giá', { exact: true }).fill('e2e20');
  await buyer.getByRole('button', { name: 'Áp dụng' }).click();
  await buyer.getByRole('button', { name: 'Huỷ đơn' }).click();
  await buyer.getByRole('dialog').getByRole('button', { name: 'Huỷ đơn' }).click();
  await expect(buyer.getByText('Đang dùng mã giảm giá E2E20')).toBeVisible();
  await expect(buyer.getByRole('button', { name: /^Chuyển khoản 559\.200/ })).toBeVisible();
  await expect(resume).toHaveCount(0);
  await context.close();
});

test('đọc lại hỏng không nuốt màn đang xem: trang mua, ví, form nạp code', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { center, buy } = await shopWithCode(page);
  const { context, page: buyer } = await newBuyer(browser);
  const products = await breakable(buyer, '**/api/public/shop/products?lang=*');
  const methods = await breakable(buyer, '**/api/public/shop/payment-methods');
  await buyer.clock.install();
  await buyer.goto(buy);
  await fillOrder(buyer, 'mang-chap-chon@example.com');
  products.down = methods.down = true;
  await buyer.clock.fastForward(31_000);
  await reconnect(buyer);
  await allFailed(buyer, products, methods);
  await expect(buyer.getByLabel('Email phụ huynh')).toHaveValue('mang-chap-chon@example.com');
  await expect(buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ })).toBeVisible();
  await context.close();

  // Form nạp code của chủ trung tâm.
  const options = await breakable(page, '**/api/admin/topups/options');
  const wallet = await breakable(page, '**/api/admin/wallet');
  await page.clock.install();
  await page.goto(adminUrl(center.slug, '/wallet/topup'));
  const summary = page.getByRole('region', { name: 'Tóm tắt' });
  await expect(summary).toBeVisible();
  options.down = wallet.down = true;
  await page.clock.fastForward(31_000);
  await reconnect(page);
  await allFailed(page, options, wallet);
  await expect(summary).toBeVisible();

  // Màn Ví: trạng thái đơn đang chờ và lịch sử nạp (giả: không có cổng thật để tạo đơn chờ).
  const id = '00000000-0000-4000-8000-000000000001';
  const order = { id, status: 'PENDING', credits: 123, amountMinor: 200_000_000, currency: 'VND', createdAt: new Date().toISOString() };
  const status = await breakable(page, `**/api/admin/topups/${id}`, order);
  const history = await breakable(page, '**/api/admin/topups?*', { items: [order], total: 1 });
  await page.goto(adminUrl(center.slug, `/wallet?order=${id}`));
  const waiting = page.getByText(/^Đang chờ VNPAY xác nhận đơn 123 code/);
  const row = page.getByRole('region', { name: 'Đơn nạp code' }).getByText('Nạp 123 code');
  await expect(waiting).toBeVisible();
  await expect(row).toBeVisible();
  status.down = history.down = true;
  await reconnect(page);
  await allFailed(page, status, history);
  await expect(waiting).toBeVisible();
  await expect(row).toBeVisible();
});

test('đọc lại hỏng không nuốt trang trả về của cổng và link trả tiền Kim cương (api giả)', async ({ page }) => {
  test.setTimeout(120_000);
  const platform = 'http://app.localhost:3000';
  const id = '00000000-0000-4000-8000-000000000002';
  await page.clock.install();

  const link = await breakable(page, '**/api/public/ai-pay/*', { centerName: 'TRUNG TAM E2E', credits: 100, amountVnd: 99000, currency: 'VND' });
  await page.goto(`${platform}/pay/ai/mot-token`);
  const pay = page.getByRole('button', { name: 'Thanh toán' });
  await expect(pay).toBeVisible();
  link.down = true;
  await page.clock.fastForward(31_000);
  await reconnect(page);
  await allFailed(page, link);
  await expect(pay).toBeVisible();

  // Bị từ chối vì mã: trang kết quả nạp code ở lại, không chuyển đi.
  const topup = await breakable(page, `**/api/public/payments/topups/${id}`, { status: 'PENDING', promoRefused: true, centerSlug: 'abc' });
  await page.goto(`${platform}/payments/topup/${id}`);
  const refused = page.getByText(/^Mã giảm giá đã hết lượt nên chưa thu tiền/);
  await expect(refused).toBeVisible();
  topup.down = true;
  await page.clock.fastForward(31_000);
  await reconnect(page);
  await allFailed(page, topup);
  await expect(refused).toBeVisible();

  const ai = await breakable(page, `**/api/public/payments/ai/${id}`, { status: 'PENDING', centerSlug: 'abc', credits: 100, amountMinor: 9_900_000, currency: 'VND' });
  await page.goto(`${platform}/payments/ai/${id}`);
  const pending = page.getByText(/^Đang chờ cổng thanh toán xác nhận/);
  await expect(pending).toBeVisible();
  ai.down = true;
  await page.clock.fastForward(4_000);
  await allFailed(page, ai);
  await expect(pending).toBeVisible();
});

test('thử mã quá nhiều lần: báo chờ một phút, mã đã gõ vẫn còn; giá đổi giữa chừng: dòng tổng, lời báo và nút cùng một số', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { center, buy } = await shopWithCode(page);
  const { context, page: buyer } = await newBuyer(browser);

  const limit = settingValue('promo.checks_per_minute');
  try {
    setSetting('promo.checks_per_minute', '1');
    await buyer.goto(buy);
    const field = buyer.getByLabel('Mã giảm giá', { exact: true });
    await field.fill('saima');
    await buyer.getByRole('button', { name: 'Áp dụng' }).click();
    await expect(buyer.locator('[aria-invalid="true"]')).toBeVisible();
    await field.fill('e2e20');
    await buyer.getByRole('button', { name: 'Áp dụng' }).click();
    await expect(buyer.getByText('Bạn thử quá nhiều lần. Chờ một phút rồi thử lại.')).toBeVisible();
    await expect(field).toHaveValue('e2e20');
    await shot(buyer, 'buy-code-too-many', [390]);
  } finally {
    setSetting('promo.checks_per_minute', limit);
  }
  resetRateLimits();

  await buyer.goto(buy);
  await fillOrder(buyer, 'doi-gia@example.com');
  setShopPrice(center.slug, 'E2E-6', 699000);
  await buyer.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click();
  const summary = buyer.getByRole('complementary', { name: 'Đơn của bạn' });
  await expect(summary.getByText(/^Giá vừa thay đổi\. Đơn này phải trả 559\.200/)).toBeVisible();
  await expect(summary.getByText('Tổng cộng', { exact: true }).locator('xpath=..')).toContainText('559.200');
  await expect(summary.locator('s')).toContainText('699.000');
  await expect(summary.getByText(/479\.200/)).toHaveCount(0);
  await noOverflow(buyer);
  await shot(buyer, 'buy-repriced');
  await summary.getByRole('button', { name: /^Tiếp tục trả 559\.200/ }).click();
  await expect(buyer).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  await expect(buyer.getByText(/559\.200/).first()).toBeVisible();
  await context.close();
});

test('học sinh đang đăng nhập mua kèm mã; nâng cấp lên Combo kèm hoá đơn: giá đổi, sửa email hay hoá đơn sau khi đơn đã tạo', async ({ page, browser }) => {
  test.setTimeout(240_000);
  const { center, student, home, email } = await studentWithCourse(page, browser, 1);
  const origin = new URL(page.url()).origin;
  const bank = await page.request.put(`${origin}/api/admin/payment-accounts/bank`, { headers: { Origin: origin }, data: { bankCode: 'VCB', accountNumber: '0123456789', accountName: 'TRUNG TAM E2E' } });
  expect(bank.ok()).toBeTruthy();
  const courseB = await adminPost(page, '/courses', { title: 'Khoa B' });
  const courseC = await adminPost(page, '/courses', { title: 'Khoa C' });
  await adminPost(page, '/shop/products', { sku: 'LE-B', kind: 'SINGLE', name: 'Khoá lẻ B', durationMonths: 6, priceVnd: 599000, active: true, courseIds: [courseB.id] });
  await adminPost(page, '/shop/products', { sku: 'COMBO-BC', kind: 'COMBO', name: 'Combo B và C', durationMonths: 6, priceVnd: 999000, active: true, sortOrder: 9, courseIds: [courseB.id, courseC.id] });
  await adminPost(page, '/shop/promo-codes', { scope: 'COURSE', code: 'E2E20', discountType: 'PERCENT', percent: 20 });

  // Đang đăng nhập: báo giá và đặt đơn đều kèm mã, đơn đi đường của em.
  await student.goto(`${home}/buy`);
  await student.getByRole('radio', { name: /Khoá lẻ B/ }).check();
  await fillOrder(student, 'con-dang-nhap@example.com');
  await expect(student.getByRole('button', { name: /^Chuyển khoản 479\.200/ })).toBeVisible();
  const [placed] = await Promise.all([
    student.waitForResponse((r) => r.request().method() === 'POST' && r.url().endsWith('/orders')),
    student.getByRole('button', { name: /^Chuyển khoản 479\.200/ }).click(),
  ]);
  expect(new URL(placed.url()).pathname).toBe('/api/student/course-store/orders');
  expect(await placed.json()).toMatchObject({ amountMinor: 47_920_000, promoCode: 'E2E20', discountMinor: 11_980_000 });
  await expect(student).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  const singleOrder = student.url().split('/').pop()!;
  await expect(student.getByText(/E2E20/)).toBeVisible();
  await adminPost(page, `/shop/orders/${singleOrder}/mark-paid`);
  await student.reload();
  await student.getByRole('link', { name: 'Kích hoạt cho bé' }).click();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(student.getByRole('link', { name: 'Vào thế giới' })).toBeVisible();

  await openParentMode(student, home, email);
  const card = student.getByRole('region', { name: 'Nâng lên Combo' });
  await expect(card.getByText('Trả thêm 519.800')).toBeVisible();
  await card.getByRole('button', { name: 'Nâng lên Combo' }).click();
  const mail = card.getByLabel('Email phụ huynh');
  await mail.fill('phu-huynh@example.com');
  await card.getByLabel(/Tôi đồng ý/).check();
  await card.getByLabel('Tôi cần xuất hoá đơn').check();
  await card.getByLabel('Họ tên người mua').fill(BUYER.name);
  await card.getByLabel('Số định danh (không bắt buộc)').fill('123');
  await card.getByLabel('Email nhận hoá đơn').fill(BUYER.email);
  const submit = card.getByRole('button', { name: /và nâng cấp$/ });
  await submit.click();
  await expect(card.getByText(/^Số định danh chưa đúng/)).toHaveCount(2);
  await card.getByLabel('Số định danh (không bắt buộc)').fill(BUYER.taxCode);
  await expect(card.getByText(/^Số định danh chưa đúng/)).toHaveCount(0);
  await noOverflow(student);
  await shot(student, 'parent-upgrade-invoice');

  // Giá đổi sau khi trang đã mở: đơn tạo ra khác số trên nút nên hỏi lại.
  setShopPrice(center.slug, 'COMBO-BC', 1_099_000);
  const [first] = await Promise.all([student.waitForResponse((r) => r.url().endsWith('/shop/upgrade-orders') && r.ok()), submit.click()]);
  const orderId = ((await first.json()) as { id: string }).id;
  await expect(card.getByText(/^Giá vừa thay đổi\. Đơn này phải trả 619\.800/)).toBeVisible();
  await expect(card.getByText('Trả thêm 619.800')).toBeVisible();
  const confirm = card.getByRole('button', { name: /^Tiếp tục trả 619\.800/ });
  await expect(confirm).toBeVisible();
  await shot(student, 'parent-upgrade-repriced');

  // Đổi email: nút của đơn cũ không còn; đơn mới bị api từ chối nên dẫn tới đơn chưa trả.
  await mail.fill('email-khac@example.com');
  await expect(confirm).toHaveCount(0);
  await submit.click();
  await expect(card.getByRole('link', { name: 'Mở đơn đó' })).toHaveAttribute('href', `/buy/orders/${orderId}`);
  await shot(student, 'parent-upgrade-unpaid');

  // Đơn chưa trả là của ĐÚNG em này, gói nào cũng được; đơn của anh chị em hay đơn ghi từ bản cũ (không rõ của ai) thì không đưa ra.
  const savedKey = `moov:buy:${orderId}`;
  const original = await student.evaluate((key) => localStorage.getItem(key)!, savedKey);
  const unpaidLink = card.getByRole('link', { name: 'Mở đơn đó' });
  const retryWith = async (email: string, change: (saved: { studentId?: string; request: { productId: string } }) => void) => {
    const saved = JSON.parse(original);
    change(saved);
    await student.evaluate(([key, value]) => localStorage.setItem(key, value), [savedKey, JSON.stringify(saved)]);
    resetRateLimits();
    await mail.fill(email);
    await Promise.all([student.waitForResponse((r) => r.url().endsWith('/shop/upgrade-orders') && r.status() === 409), submit.click()]);
  };
  await retryWith('goi-khac@example.com', (saved) => void (saved.request.productId = '00000000-0000-4000-8000-000000000003'));
  await expect(unpaidLink).toHaveAttribute('href', `/buy/orders/${orderId}`);
  for (const [email, change] of [
    ['anh-chi@example.com', (saved: { studentId?: string }) => void (saved.studentId = '00000000-0000-4000-8000-000000000004')],
    ['ban-cu@example.com', (saved: { studentId?: string }) => void delete saved.studentId],
  ] as const) {
    await retryWith(email, change);
    await expect(card.getByRole('alert')).toBeVisible();
    await expect(unpaidLink).toHaveCount(0);
  }
  await student.evaluate(([key, value]) => localStorage.setItem(key, value), [savedKey, original]);
  resetRateLimits();

  // Ghi hoá đơn cho đơn đã tạo. Cổng giả trả 204 nên "đi trả" không rời trang: thấy được từng bước trước khi đi.
  const calls: string[] = [];
  student.on('request', (r) => {
    if (r.url().endsWith(`/orders/${orderId}/invoice`)) calls.push(r.method());
    if (r.url().endsWith('/__gateway')) calls.push('PAY');
  });
  await student.route('**/__gateway', (route) => route.fulfill({ status: 204 }));
  await student.route('**/api/student/parent/shop/upgrade-orders', async (route) => {
    const response = await route.fetch();
    const body = await response.json();
    return route.fulfill({ response, json: response.ok() ? { ...body, paymentUrl: `${home}/__gateway` } : body });
  });
  const name = card.getByLabel('Họ tên người mua');
  const taxCode = card.getByLabel('Số định danh (không bắt buộc)');
  const resume = card.getByRole('button', { name: /^Tiếp tục trả 619\.800/ });
  const sent = async (steps: string[]) => {
    await expect.poll(() => calls).toEqual(steps);
    calls.length = 0;
  };
  await mail.fill('phu-huynh@example.com');
  await name.fill('Nguyen Van Ten Hai');
  await submit.click();
  await sent(['PUT', 'PAY']);
  // Gửi lại y nguyên: không ghi lần nữa (tốn hạn mức, và hạn xin hoá đơn có trần).
  await submit.click();
  await sent(['PAY']);

  // Ghi hỏng (ô sai): đơn còn đó, lỗi hiện, vẫn trả được; chưa tự đi trả.
  await taxCode.fill('123');
  await submit.click();
  await expect(card.getByText(/^Đơn đã tạo nhưng chưa lưu được thông tin hoá đơn/)).toBeVisible();
  await expect(card.getByText(/^Số định danh chưa đúng/)).toHaveCount(2);
  await expect(resume).toBeVisible();
  await expect(submit).toBeVisible();
  await sent(['PUT']);
  await noOverflow(student);
  await shot(student, 'parent-upgrade-invoice-failed');
  await resume.click();
  await sent(['PAY']);

  // Bỏ tích: rút yêu cầu rồi mới đi trả; rút không được thì nói ra và đứng lại.
  await card.getByLabel('Tôi cần xuất hoá đơn').uncheck();
  await student.route(`**/api/public/shop/orders/${orderId}/invoice`, (route) => route.fulfill({ status: 500, json: { code: 'HTTP_500', detail: 'down' } }));
  await resume.click();
  await expect(card.getByText(/^Chưa bỏ được yêu cầu xuất hoá đơn/)).toBeVisible();
  await expect(resume).toHaveCount(0);
  await sent(['DELETE']);
  // Gửi lại bằng nút trả tiền cũng rút trước; câu lỗi cũ còn trên màn nên đợi đúng câu trả lời của lượt này.
  await Promise.all([student.waitForResponse((r) => r.request().method() === 'DELETE'), submit.click()]);
  await expect(card.getByText(/^Chưa bỏ được yêu cầu xuất hoá đơn/)).toBeVisible();
  await sent(['DELETE']);
  await student.unroute(`**/api/public/shop/orders/${orderId}/invoice`);
  const [removed] = await Promise.all([
    student.waitForResponse((r) => r.request().method() === 'DELETE' && r.url().endsWith(`/orders/${orderId}/invoice`)),
    submit.click(),
  ]);
  expect(removed.status()).toBe(204);
  await sent(['DELETE', 'PAY']);
  await student.unroute('**/api/student/parent/shop/upgrade-orders');

  // Chỉ sửa hoá đơn: vẫn là đơn đó, thông tin mới đi qua đường hoá đơn của đơn rồi mới sang trang đơn.
  await card.getByLabel('Tôi cần xuất hoá đơn').check();
  await taxCode.fill(BUYER.taxCode);
  await name.fill('Nguyen Van Ten Moi');
  const [saved] = await Promise.all([
    student.waitForResponse((r) => r.request().method() === 'PUT' && r.url().endsWith(`/api/public/shop/orders/${orderId}/invoice`)),
    submit.click(),
  ]);
  expect(saved.ok()).toBeTruthy();
  expect(saved.request().postDataJSON()).toMatchObject({ name: 'Nguyen Van Ten Moi' });
  await expect(student).toHaveURL(new RegExp(`/buy/orders/${orderId}$`));
  await expect(qr(student)).toBeVisible();
  await expectNoBuyerDetails(student, []);
  await student.context().close();
});

test('mã giữ cho đơn nạp cũ không còn link: nút của mã khác vẫn hiện', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.route('**/api/admin/topups/promo-quote', (route) =>
    route.fulfill({ status: 409, json: { code: 'PROMO_HELD', detail: 'held', until: new Date(Date.now() + 600_000).toISOString() } }),
  );
  await page.route('**/api/admin/topups', (route) => (route.request().method() === 'POST' ? route.fulfill({ json: { order: {}, created: false } }) : route.fallback()));
  await page.goto(adminUrl(center.slug, '/wallet/topup'));
  await page.evaluate(() => {
    for (const code of ['CU-MOT', 'CU-HAI']) {
      localStorage.setItem(`moov:promo-order:topup:${code}`, JSON.stringify({ requestId: `req-${code}`, credits: 100, amountMinor: 200_000_000, currency: 'VND' }));
    }
  });
  const summary = page.getByRole('region', { name: 'Tóm tắt' });
  const field = summary.getByLabel('Mã giảm giá', { exact: true });
  const resume = summary.getByRole('button', { name: /^Tiếp tục đơn trước/ });
  await field.fill('cu-mot');
  await summary.getByRole('button', { name: 'Áp dụng' }).click();
  await resume.click();
  await expect(summary.getByText(/^Đơn trước không còn link thanh toán/)).toBeVisible();
  await expect(resume).toHaveCount(0);
  await field.fill('cu-hai');
  await summary.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(resume).toBeEnabled();
  await expect(summary.getByText(/^Đơn trước không còn link thanh toán/)).toHaveCount(0);
});

/** Chữ trong thẻ gói không tràn ra ngoài thẻ, nút chọn không đè lên chữ. */
async function expectPacksFit(page: Page) {
  const before = page.viewportSize()!;
  for (const width of [390, 1024, 1280, 1536]) {
    await page.setViewportSize({ width, height: before.height });
    const bad = await page.locator('label:has(input[name="credits"])').evaluateAll((labels) =>
      labels.flatMap((label) => {
        const box = label.getBoundingClientRect();
        const radio = label.querySelector('input')!.getBoundingClientRect();
        const walker = document.createTreeWalker(label, NodeFilter.SHOW_TEXT);
        const out: string[] = [];
        for (let node = walker.nextNode(); node; node = walker.nextNode()) {
          const range = document.createRange();
          range.selectNodeContents(node);
          for (const r of range.getClientRects()) {
            const outside = r.left < box.left - 0.5 || r.right > box.right + 0.5;
            const covered = r.left < radio.right && r.right > radio.left && r.top < radio.bottom && r.bottom > radio.top;
            if (outside || covered) out.push(`${node.textContent} ${outside ? 'tràn' : 'bị đè'}`);
          }
        }
        return out;
      }),
    );
    expect(bad, `bề rộng ${width}`).toEqual([]);
    await noOverflow(page);
  }
  await page.setViewportSize(before);
}

test('nạp code: thẻ gói không tràn ở mọi bề rộng; giá đổi giữa chừng thì tổng và nút cùng số; lịch sử đổi theo khi đơn thôi chờ', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.route('https://sandbox.vnpayment.vn/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>VNPAY sandbox (e2e)</h1>' }));
  await page.goto(adminUrl(center.slug, '/wallet/topup'));
  await page.getByRole('radio', { name: /^100 code/ }).check();
  await expectPacksFit(page);
  await shot(page, 'topup-packs', [1280, 1024, 390]);

  const price = settingValue('topup.vnd_per_credit');
  const summary = page.getByRole('region', { name: 'Tóm tắt' });
  try {
    setSetting('topup.vnd_per_credit', '26000');
    await summary.getByRole('button', { name: /^Thanh toán 2\.500\.000/ }).click();
    await expect(summary.getByText(/^Giá vừa thay đổi\. Đơn này phải trả 2\.600\.000/)).toBeVisible();
    await expect(summary.getByRole('button', { name: /^Thanh toán 2\.600\.000/ })).toBeVisible();
    await expect(summary.getByText(/2\.500\.000/)).toHaveCount(0);
    await shot(page, 'topup-repriced');
    await summary.getByRole('button', { name: /^Thanh toán 2\.600\.000/ }).click();
    await page.waitForURL(/sandbox\.vnpayment\.vn/);
  } finally {
    setSetting('topup.vnd_per_credit', price);
  }
  const paymentUrl = page.url();
  const ref = new URL(paymentUrl).searchParams.get('vnp_TxnRef')!;
  const id = `${ref.slice(0, 8)}-${ref.slice(8, 12)}-${ref.slice(12, 16)}-${ref.slice(16, 20)}-${ref.slice(20)}`;
  await page.goto(adminUrl(center.slug, `/wallet?order=${id}`));
  const history = page.getByRole('region', { name: 'Đơn nạp code' });
  await expect(history).toContainText('Chờ thanh toán');
  await payViaIpn(page.request, paymentUrl, '24');
  await expect(history).not.toContainText('Chờ thanh toán');
});

test('trung tâm tính USD: số tiền và báo giá ở form nạp code và form Kim cương', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const topupCode = unique('USN').toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 24);
  const gemCode = 'KIMCUONG50';
  moovPromo('CENTER_CREDIT', topupCode, 20);
  const { center, student, home, email } = await studentWithCourse(page, browser, 1);
  setBillingCountry(center.slug, 'US');

  // Dev không có khoá PayPal nên api báo chưa nạp được: giả riêng cờ đó, mọi số tiền và báo giá là của api.
  await page.route('**/api/admin/topups/options', async (route) => {
    const response = await route.fetch();
    await route.fulfill({ response, json: { ...(await response.json()), available: true } });
  });
  await page.goto(adminUrl(center.slug, '/wallet/topup'));
  await page.getByRole('radio', { name: /^100 code/ }).check();
  const summary = page.getByRole('region', { name: 'Tóm tắt' });
  await expect(summary.getByRole('button', { name: /^Thanh toán 100,00/ })).toBeVisible();
  await summary.getByLabel('Mã giảm giá', { exact: true }).fill(topupCode);
  await summary.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(summary.getByText(`Đang dùng mã giảm giá ${topupCode}`)).toBeVisible();
  await expect(summary.locator('s')).toContainText('100,00');
  await expect(summary.getByRole('button', { name: /^Thanh toán 80,00/ })).toBeVisible();
  await noOverflow(page);
  await shot(page, 'topup-usd');

  await openParentMode(student, home, email);
  const section = student.getByRole('region', { name: 'Kim cương', exact: true });
  const pay = section.getByRole('button', { name: /^Trả \d/ });
  await expect(pay).toContainText('US$');
  const full = await digits(pay); // "4,99 US$" đọc thành 499 cent
  // Báo giá Kim cương đòi cổng PayPal đã cấu hình (dev không có khoá): giả câu trả lời, kiểm web viết đúng cent thành USD.
  await student.route('**/api/student/parent/ai-credit/promo-quote', (route) =>
    route.fulfill({ json: { code: gemCode, currency: 'USD', listMinor: full, discountMinor: Math.floor(full / 2), payableMinor: full - Math.floor(full / 2) } }),
  );
  await section.getByLabel('Mã giảm giá', { exact: true }).fill(gemCode);
  await section.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(section.getByText(`Đang dùng mã giảm giá ${gemCode}`)).toBeVisible();
  await expect(pay).toContainText('US$');
  expect(await digits(pay)).toBe(full - Math.floor(full / 2));
  await noOverflow(student);
  await shot(student, 'parent-diamonds-usd');
  await student.context().close();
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

test('mua Kim cương ở chế độ phụ huynh kèm mã giảm giá: đổi gói lúc đang gửi, giá đổi giữa chừng, đi tiếp đơn cũ; nút và cổng thu cùng một số', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const code = unique('KC').toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 24);
  moovPromo('STUDENT_AI', code, 50);
  const { student, home, email } = await studentWithCourse(page, browser, 1);
  await student.route('https://sandbox.vnpayment.vn/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>VNPAY sandbox (e2e)</h1>' }));
  await openParentMode(student, home, email);

  const section = student.getByRole('region', { name: 'Kim cương', exact: true });
  const pay = section.getByRole('button', { name: /^Trả \d/ });
  await expect(pay).toBeVisible();
  const full = await digits(pay);
  const amountAtGate = () => new URL(student.url()).searchParams.get('vnp_Amount');

  // Đổi gói trong lúc đơn đang gửi: vẫn đưa đi trả đúng đơn đã bấm, không gắn nó vào gói vừa chọn.
  let release = () => {};
  const gate = new Promise<void>((resolve) => (release = resolve));
  await student.route('**/api/student/parent/ai-credit/orders', async (route) => {
    if (route.request().method() === 'POST') await gate;
    await route.fallback();
  });
  await pay.click();
  await section.getByRole('radio').nth(1).check();
  release();
  await student.waitForURL(/sandbox\.vnpayment\.vn/);
  expect(amountAtGate()).toBe(String(full * 100));
  await student.unroute('**/api/student/parent/ai-credit/orders');

  await student.goto(`${home}/parent`);
  await expect(pay).toBeVisible();
  await section.getByLabel('Mã giảm giá', { exact: true }).fill(code);
  await section.getByRole('button', { name: 'Áp dụng' }).click();
  await expect(section.getByText(`Đang dùng mã giảm giá ${code}`)).toBeVisible();
  const discounted = await digits(pay);
  expect(discounted).toBe(full - Math.floor(full / 2));
  await noOverflow(student);
  await shot(student, 'parent-diamonds-code');

  // Giá gói đổi sau khi đã báo giá: dòng tổng, lời báo và nút cùng số của đơn vừa tạo.
  const packs = settingValue('ai.packs');
  let expected = 0;
  try {
    const changed = JSON.parse(packs) as Array<{ vnd: number }>;
    changed[0].vnd += 10_000;
    expected = changed[0].vnd - Math.floor(changed[0].vnd / 2);
    setSetting('ai.packs', JSON.stringify(changed));
    await pay.click();
    await expect(section.getByText(/^Giá vừa thay đổi/)).toBeVisible();
    await expect(pay).toBeVisible();
    expect(await digits(pay)).toBe(expected);
    expect(await digits(section.getByText('Phải trả', { exact: true }).locator('xpath=..'))).toBe(expected);
    await noOverflow(student);
    await shot(student, 'parent-diamonds-repriced');
    await pay.click();
    await student.waitForURL(/sandbox\.vnpayment\.vn/);
  } finally {
    setSetting('ai.packs', packs);
  }
  expect(amountAtGate()).toBe(String(expected * 100));
  const ref = new URL(student.url()).searchParams.get('vnp_TxnRef');

  // Bỏ dở rồi nhập lại mã: đi tiếp đúng đơn đó.
  await student.goto(`${home}/parent`);
  await section.getByLabel('Mã giảm giá', { exact: true }).fill(code);
  await section.getByRole('button', { name: 'Áp dụng' }).click();
  await shot(student, 'parent-diamonds-held');
  await section.getByRole('button', { name: /^Tiếp tục đơn trước, trả/ }).click();
  await student.waitForURL(/sandbox\.vnpayment\.vn/);
  expect(new URL(student.url()).searchParams.get('vnp_TxnRef')).toBe(ref);
  expect(amountAtGate()).toBe(String(expected * 100));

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
