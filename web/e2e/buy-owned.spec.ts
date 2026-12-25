import { expect, test, type Browser, type Page } from '@playwright/test';
import { resetRateLimits, setAccessEndInDays } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Một em đã có khoá, và trung tâm bán đúng khoá đó bằng chuyển khoản. */
async function studentAndShop(page: Page, browser: Browser) {
  const { center, student, home, courseId } = await studentWithCourse(page, browser, 1);
  const origin = new URL(page.url()).origin;
  const bank = await page.request.put(`${origin}/api/admin/payment-accounts/bank`, {
    headers: { Origin: origin },
    data: { bankCode: 'VCB', accountNumber: '0123456789', accountName: 'TRUNG TAM E2E' },
  });
  expect(bank.ok(), await bank.text()).toBeTruthy();
  const product = await page.request.post(`${origin}/api/admin/shop/products`, {
    headers: { Origin: origin },
    data: { sku: 'E2E-6', kind: 'SINGLE', name: 'Khoá bán lại', durationMonths: 6, priceVnd: 599000, active: true, courseIds: [courseId] },
  });
  expect(product.ok(), await product.text()).toBeTruthy();
  return { center, student, home, origin };
}

async function fillOrder(buyer: Page) {
  await buyer.getByLabel('Email phụ huynh').fill('email-khac@example.com');
  await buyer.getByLabel(/Tôi đồng ý/).check();
}

test('đang đăng nhập tài khoản đã có khoá: không mua lại được dù điền email khác; 7 ngày cuối thì mua gia hạn được', async ({ page, browser }) => {
  const { center, student, home } = await studentAndShop(page, browser);

  await student.goto(`${home}/buy`);
  await expect(student.getByText(/^Đã có khoá này, học đến/)).toBeVisible();
  await fillOrder(student);
  await expect(student.getByText(/Tài khoản đang đăng nhập .* đã có khoá này/)).toBeVisible();
  await expect(student.getByRole('button', { name: /^Chuyển khoản \d/ })).toBeDisabled();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  setAccessEndInDays(center.slug, 5);
  await student.reload();
  await expect(student.getByText(/^Đã có khoá này, học đến/)).toHaveCount(0);
  await fillOrder(student);
  await student.getByRole('button', { name: /^Chuyển khoản \d/ }).click();
  await expect(student).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
});

test('vừa có khoá ở máy khác: gói đang chọn không tự nhảy sang gói kế để lần bấm sau trả tiền nhầm khoá', async ({ page, browser }) => {
  const { center, student, home, origin } = await studentAndShop(page, browser);
  const course = await page.request.post(`${origin}/api/admin/courses`, { headers: { Origin: origin }, data: { title: 'Khoá chưa có' } });
  expect(course.ok(), await course.text()).toBeTruthy();
  const other = await page.request.post(`${origin}/api/admin/shop/products`, {
    headers: { Origin: origin },
    data: { sku: 'E2E-7', kind: 'SINGLE', name: 'Khoá khác', durationMonths: 6, priceVnd: 699000, active: true, sortOrder: 9, courseIds: [(await course.json()).id] },
  });
  expect(other.ok(), await other.text()).toBeTruthy();

  setAccessEndInDays(center.slug, 5);
  await student.goto(`${home}/buy`);
  await fillOrder(student);
  await expect(student.getByRole('radio', { name: /Khoá bán lại/ })).toBeChecked();
  setAccessEndInDays(center.slug, 60);
  await student.getByRole('button', { name: /^Chuyển khoản \d/ }).click();
  await expect(student.getByText(/^Đã có khoá này, học đến/)).toBeVisible();
  await expect(student.getByRole('radio', { name: /Khoá bán lại/ })).toBeChecked();
  await expect(student.getByRole('button', { name: /^Chuyển khoản \d/ })).toBeDisabled();
});

test('không hỏi được phiên thì chưa cho trả tiền; phiên vừa hết thì báo rồi mới cho mua như khách', async ({ page, browser }) => {
  const { center, student, home } = await studentAndShop(page, browser);
  await student.route('**/api/student/auth/me', (route) => route.fulfill({ status: 503, json: { code: 'HTTP_503', detail: 'down' } }));
  await student.goto(`${home}/buy`);
  await fillOrder(student);
  await expect(student.getByText(/Chưa kiểm tra được bé đã có khoá này chưa/)).toBeVisible({ timeout: 20_000 });
  await expect(student.getByRole('button', { name: /^Chuyển khoản \d/ })).toBeDisabled();
  await student.unroute('**/api/student/auth/me');
  await student.getByRole('button', { name: 'Thử lại' }).click();
  await expect(student.getByText(/Tài khoản đang đăng nhập .* đã có khoá này/)).toBeVisible();

  setAccessEndInDays(center.slug, 5);
  await student.reload();
  await fillOrder(student);
  await expect(student.getByRole('button', { name: /^Chuyển khoản \d/ })).toBeEnabled();
  await student.context().clearCookies();
  await student.getByRole('button', { name: /^Chuyển khoản \d/ }).click();
  await expect(student.getByText(/Phiên đăng nhập vừa hết/)).toBeVisible();
  await expect(student).toHaveURL(/\/buy$/);
  await student.getByRole('button', { name: /^Chuyển khoản \d/ }).click();
  await expect(student).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
});

test('đơn cổng chưa trả mà em đã có khoá: tiếp tục thanh toán bị chặn, trang chỉ cách trả tiền cho bé khác', async ({ page, browser }) => {
  const { center, student, home, origin } = await studentAndShop(page, browser);
  const vnpay = await page.request.put(`${origin}/api/admin/payment-accounts/gateways/vnpay`, {
    headers: { Origin: origin },
    data: { tmnCode: 'E2ETMN01', hashSecret: 'e2e-vnpay-hash-secret-9876' },
  });
  expect(vnpay.ok(), await vnpay.text()).toBeTruthy();
  // Không ra cổng thật: chặn trang VNPAY rồi quay lại trang đơn như phụ huynh bấm "quay lại".
  await student.route(/vnpayment\.vn/, (route) => route.fulfill({ status: 200, contentType: 'text/html', body: 'cong thanh toan' }));

  setAccessEndInDays(center.slug, 5);
  await student.goto(`${home}/buy`);
  await fillOrder(student);
  await student.getByText('Thẻ hoặc quét QR bằng app ngân hàng').click();
  await student.getByRole('button', { name: /^Trả tiền/ }).click();
  await expect(student).toHaveURL(/vnpayment\.vn/);

  setAccessEndInDays(center.slug, 60);
  await student.goto(`${home}/buy`);
  const orderId = await student.evaluate(() => Object.keys(localStorage).find((k) => k.startsWith('moov:buy:'))!.slice('moov:buy:'.length));
  await student.goto(`${home}/buy/orders/${orderId}`);
  await student.getByRole('button', { name: 'Tiếp tục thanh toán' }).click();
  await expect(student.getByText(/đã có khoá .*nên chưa trả tiền đơn này được.*đổi sang hồ sơ của bé đó, hoặc đăng xuất/)).toBeVisible();

  // Đăng xuất (đơn cho bé khác): trả tiền tiếp được.
  await student.context().clearCookies();
  await student.reload();
  await student.getByRole('button', { name: 'Tiếp tục thanh toán' }).click();
  await expect(student).toHaveURL(/vnpayment\.vn/);
});

test('khách không đăng nhập vẫn mua được như trước', async ({ page, browser }) => {
  const { home } = await studentAndShop(page, browser);
  const context = await browser.newContext({ locale: 'vi-VN' });
  const guest = await context.newPage();

  await guest.goto(`${home}/buy`);
  await fillOrder(guest);
  await expect(guest.getByText(/đã có khoá này/i)).toHaveCount(0);
  await guest.getByRole('button', { name: /^Chuyển khoản \d/ }).click();
  await expect(guest).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  await context.close();
});
