import { expect, test, type Browser, type Page } from '@playwright/test';
import { addStaffNotice, latestEmailLink, resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, login, MOOV_ADMIN, ownerOfNewCenter, PASSWORD, registerCenter, signInAsMoovAdmin, unique, type Center } from './helpers';
import { payViaIpn } from './vnpay';

// Chuông và trang thông báo của nhân sự (Nhóm 17, N2). Một sự kiện thật đi trọn đường (nạp code), các loại còn lại ghi thẳng vào hộp thư;
// loại web chưa biết và params hỏng dựng bằng `page.route` (DB không nhận loại lạ).
test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const phone = () => test.info().project.name === 'phone';

/** Chuông đang nhìn thấy (mỗi khổ màn một cái): nút ở máy tính, link ở điện thoại. */
const bell = (page: Page) => page.getByRole(phone() ? 'link' : 'button', { name: /^Thông báo(, \d[\d.]* chưa đọc)?$/ });
const bellName = (unread: number) => (unread === 0 ? 'Thông báo' : `Thông báo, ${unread} chưa đọc`);
const panel = (page: Page) => page.getByRole('dialog', { name: 'Thông báo' });
/** Các dòng thông báo ở trang (không kể mục menu). */
const rows = (page: Page) => page.getByRole('main').getByRole('listitem');
const row = (page: Page, title: string | RegExp) => rows(page).filter({ hasText: title });
const markAll = (page: Page) => page.getByRole('button', { name: 'Đánh dấu đọc hết' });

const COURSE = '11111111-1111-4111-8111-111111111111';
const LESSON = '22222222-2222-4222-8222-222222222222';
const JOB = '33333333-3333-4333-8333-333333333333';
const OTHER_ID = '44444444-4444-4444-8444-444444444444';

const feed = (items: Record<string, unknown>[], unread = items.length) => ({
  status: 200,
  contentType: 'application/json',
  body: JSON.stringify({ items, page: 0, size: 20, total: items.length, unread }),
});

const item = (id: number, kind: string, params: unknown = {}) => ({ id, kind, params, count: 1, createdAt: new Date().toISOString(), updatedAt: new Date().toISOString(), read: false });

const isList = (url: URL) => url.pathname === '/api/admin/notifications';

async function inviteTeacher(browser: Browser, owner: Page, center: Center): Promise<{ page: Page; email: string }> {
  const email = `${unique('gv')}@example.com`;
  const invited = await owner.request.post(adminUrl(center.slug).replace('/admin', '/api/admin/members'), {
    headers: { Origin: new URL(adminUrl(center.slug)).origin },
    data: { email, fullName: 'Cô Lan' },
  });
  expect(invited.status()).toBe(201);
  const page = await (await browser.newContext({ locale: 'vi-VN', viewport: owner.viewportSize() })).newPage();
  await page.goto(latestEmailLink(email, 'acceptUrl'));
  await page.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await page.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await page.getByRole('button', { name: 'Nhận lời mời' }).click();
  await page.getByRole('link', { name: 'Đăng nhập' }).click();
  await login(page, email);
  await page.waitForURL(adminUrl(center.slug));
  return { page, email };
}

test('nạp code báo chủ trung tâm: chuông có số, bấm dòng thì sang Ví và đã đọc', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.route('https://sandbox.vnpayment.vn/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>VNPAY sandbox (e2e)</h1>' }));
  await page.goto(adminUrl(center.slug, '/wallet/topup'));
  await page.getByRole('radio', { name: /^100 code/ }).check();
  await page.getByRole('button', { name: /^Thanh toán/ }).click();
  await page.waitForURL(/sandbox\.vnpayment\.vn/);
  await payViaIpn(page.request, page.url());

  await page.goto(adminUrl(center.slug, '/courses'));
  await expect(bell(page)).toHaveAccessibleName(bellName(1));
  await bell(page).click();
  let entry;
  if (phone()) {
    await page.waitForURL(adminUrl(center.slug, '/notifications'));
    await expect(page.getByRole('heading', { name: 'Thông báo', level: 1 })).toBeVisible();
    entry = row(page, 'Đã nạp code vào ví').getByRole('link');
  } else {
    entry = panel(page).getByRole('link', { name: /Đã nạp code vào ví/ });
  }
  await expect(entry).toContainText('+100 code');
  await expect(entry).toContainText('2.500.000 ₫');
  await expect(entry).toContainText('Số dư 100 code');
  await expect(entry).toContainText('Chưa đọc:');
  await expect(entry).toHaveAttribute('href', '/admin/wallet');

  await entry.click();
  await page.waitForURL(adminUrl(center.slug, '/wallet'));
  await expect(panel(page)).toHaveCount(0);
  await expect(bell(page)).toHaveAccessibleName(bellName(0));
  await page.goto(adminUrl(center.slug, '/notifications'));
  await expect(row(page, 'Đã nạp code vào ví')).toBeVisible();
  await expect(row(page, 'Đã nạp code vào ví')).not.toContainText('Chưa đọc:');
});

test('AI soạn bài xong: chuông mở lại bản nháp; đã lưu rồi thì không cho lưu lần nữa', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  const minSeconds = settingValue('notice.ai_job_min_seconds');
  setSetting('ai.enabled', 'true');
  // Lượt chạy ngắn thì không có chuông (người bấm còn đang nhìn màn hình), mà AI giả của dev xong ngay.
  setSetting('notice.ai_job_min_seconds', '0');
  try {
    const center = await ownerOfNewCenter(page);
    const origin = new URL(page.url()).origin;
    const post = async (path: string, data: unknown) => {
      const response = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
      expect(response.ok(), `${path}: ${response.status()} ${await response.text()}`).toBeTruthy();
      return response.json();
    };
    const course = (await post('/courses', { title: 'Khoá chuông AI' })).id as string;
    let tree = await post(`/courses/${course}/modules`, { title: 'Chương 1' });
    tree = await post(`/courses/${course}/modules/${tree.modules[0].id}/lessons`, { title: 'Con mèo', kind: 'STANDARD' });
    const lesson = tree.modules[0].lessons[0].id as string;
    await post('/ai/generate', { courseId: course, lessonId: lesson, types: ['MCQ'], topic: 'Cats', instructions: '', sourceText: '', sourceUrl: '' });

    const openDraft = async () => {
      await page.goto(adminUrl(center.slug, '/notifications'));
      await row(page, 'Khoá chuông AI').getByRole('link').click();
      await page.waitForURL(new RegExp(`/lessons/${lesson}/ai\\?job=`));
    };
    await expect(async () => {
      await page.goto(adminUrl(center.slug, '/notifications'));
      await expect(row(page, 'Khoá chuông AI')).toBeVisible({ timeout: 2_000 });
    }).toPass({ timeout: 60_000 });
    await openDraft();
    const save = page.getByRole('button', { name: /^Lưu 1 bài/ });
    await save.click();
    await page.waitForURL(adminUrl(center.slug, `/courses/${course}/lessons/${lesson}`));

    await openDraft();
    await expect(page.getByText('Các bài của lượt này đã được lưu vào bài học.')).toBeVisible();
    await expect(save).toHaveCount(0);
  } finally {
    setSetting('ai.enabled', enabled);
    setSetting('notice.ai_job_min_seconds', minSeconds);
  }
});

test('mọi loại ở khu trung tâm hiện đúng chữ và đường mở', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const job = { jobId: JOB, courseId: COURSE, courseTitle: 'Movers lớp tối thứ Bảy của trung tâm, học phần nghe và nói nâng cao' };
  const cases: { kind: string; params: Record<string, unknown>; count?: number; title: string; body?: string[]; href: string }[] = [
    { kind: 'ORDER_PAID', params: { orderId: OTHER_ID, ref: 'MP-AB12', productName: 'Movers 12 tháng', amountMinor: 120000000, currency: 'VND' }, title: 'Có đơn mua khoá đã trả tiền', body: ['Movers 12 tháng', '1.200.000 ₫', 'Mã đơn MP-AB12'], href: '/admin/shop' },
    { kind: 'INQUIRY_NEW', params: {}, count: 3, title: '3 đăng ký tư vấn mới', href: '/admin/shop/inquiries' },
    { kind: 'CAPSTONE_WAITING', params: {}, count: 30, title: '30 dự án tốt nghiệp chờ chấm', href: '/admin/capstones' },
    { kind: 'CERTIFICATE_WAITING', params: {}, count: 2, title: '2 yêu cầu chứng chỉ chờ duyệt', href: '/admin/certificates' },
    { kind: 'WRITING_WAITING', params: {}, count: 5, title: '5 bài viết chờ chấm', href: '/admin/exam-writings' },
    { kind: 'AI_JOB_DONE', params: { ...job, jobKind: 'GENERATE', lessonId: LESSON }, title: 'AI soạn bài tập: đã xong', body: [job.courseTitle], href: `/admin/courses/${COURSE}/lessons/${LESSON}/ai?job=${JOB}` },
    { kind: 'AI_JOB_DONE', params: { jobId: JOB, jobKind: 'OUTLINE' }, title: 'AI lập dàn bài: đã xong', href: `/admin/courses/new/ai?job=${JOB}` },
    { kind: 'AI_JOB_DONE', params: { ...job, jobKind: 'COURSE', failedItems: 2 }, title: 'AI soạn khoá học: xong, còn phần lỗi', body: ['2 phần bị lỗi'], href: `/admin/courses/${COURSE}/ai?job=${JOB}` },
    { kind: 'AI_JOB_DONE', params: { ...job, jobKind: 'TRANSLATE' }, title: 'AI dịch khoá học: đã xong', href: `/admin/courses/${COURSE}/translate?job=${JOB}` },
    { kind: 'AI_JOB_DONE', params: { ...job, jobKind: 'TTS' }, title: 'Tạo giọng đọc: đã xong', href: `/admin/courses/${COURSE}` },
    { kind: 'AI_JOB_FAILED', params: { ...job, jobKind: 'TTS', errorCode: 'FAILED' }, title: 'Tạo giọng đọc: không thành công', body: ['Mở để xem chi tiết.'], href: `/admin/courses/${COURSE}` },
    { kind: 'AI_JOB_FAILED', params: { ...job, jobKind: 'EXAM', errorCode: 'UPSTREAM_ERROR' }, title: 'AI soạn đề thi: không thành công', body: ['Dịch vụ AI đang gặp sự cố'], href: `/admin/courses/${COURSE}/ai-exam?job=${JOB}` },
    { kind: 'TOPUP_PAID', params: { topupId: OTHER_ID, credits: 40, currency: 'USD', amountMinor: 4000, balanceAfter: 55 }, title: 'Đã nạp code vào ví', body: ['+40 code', '40,00 US$', 'Số dư 55 code'], href: '/admin/wallet' },
    { kind: 'CREDIT_LOW', params: { balance: 7, threshold: 20 }, title: 'Ví sắp hết code', body: ['Còn 7 code.'], href: '/admin/wallet/topup' },
    { kind: 'MIN_TOPUP_DUE', params: { periodCredits: 50, requiredCredits: 100, toppedUpCredits: 30, deadline: '2027-01-15', blocked: false }, title: 'Sắp tới hạn nạp mức tối thiểu', body: ['Đã nạp 30/100 code', '15 thg 1, 2027'], href: '/admin/wallet' },
    { kind: 'STORAGE_EXPIRING', params: { bytes: 10737418240, expiresAt: '2027-02-01T03:00:00Z', packs: 1 }, title: 'Dung lượng mua thêm sắp hết hạn', body: ['10 GB', 'Hết hạn'], href: '/admin/wallet' },
    { kind: 'PAYMENT_MISMATCH', params: { paymentId: OTHER_ID, courseOrderId: OTHER_ID, provider: 'VNPAY', currency: 'VND', expectedMinor: 50000000, gatewayMinor: 5000000 }, title: 'Tiền về lệch số', body: ['VNPAY', 'Cần 500.000 ₫', 'Cổng báo 50.000 ₫'], href: '/admin/shop' },
  ];
  cases.forEach((entry, index) => addStaffNotice(center.slug, center.email, entry.kind, entry.params, { count: entry.count ?? 1, minutesAgo: index }));

  const errors: string[] = [];
  page.on('pageerror', (error) => errors.push(error.message));
  await page.goto(adminUrl(center.slug, '/notifications'));
  await expect(rows(page)).toHaveCount(cases.length);
  for (const [index, entry] of cases.entries()) {
    const line = rows(page).nth(index);
    await expect(line).toContainText(entry.title);
    for (const part of entry.body ?? []) await expect(line).toContainText(part);
    await expect(line.getByRole('link')).toHaveAttribute('href', entry.href);
  }
  if (!phone()) await expect(page.locator('p', { hasText: /^Thông báo$/ }).first()).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  expect(errors).toEqual([]);
});

test('loại web chưa biết, params thiếu hay lạ: vẫn hiện, không đoán số tiền, không hỏng trang', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const kinds = ['ORDER_PAID', 'INQUIRY_NEW', 'CAPSTONE_WAITING', 'CERTIFICATE_WAITING', 'WRITING_WAITING', 'AI_JOB_DONE', 'AI_JOB_FAILED', 'TOPUP_PAID', 'CREDIT_LOW', 'MIN_TOPUP_DUE', 'STORAGE_EXPIRING', 'PAYMENT_MISMATCH', 'ANNOUNCEMENT'];
  const odd = { courseId: '../x', jobKind: 7, amountMinor: 'nhiều', currency: 'EUR', deadline: 'mai', expiresAt: 12, errorCode: 'KHONG_CO', credits: null };
  const items = [
    item(1, 'MOT_LOAI_MOI', { title: 'x' }),
    item(2, 'toString'),
    ...kinds.map((kind, index) => item(10 + index, kind, {})),
    ...kinds.map((kind, index) => item(40 + index, kind, odd)),
    item(70, 'ORDER_PAID', null),
  ];
  await page.route(isList, (route) => route.fulfill(feed(items)));
  const errors: string[] = [];
  page.on('pageerror', (error) => errors.push(error.message));
  await page.goto(adminUrl(center.slug, '/notifications'));
  await expect(rows(page)).toHaveCount(items.length);
  for (const index of [0, 1]) {
    await expect(rows(page).nth(index)).toContainText('Bạn có thông báo mới');
    await expect(rows(page).nth(index).getByRole('link')).toHaveCount(0);
  }
  const main = page.getByRole('main');
  for (const bad of ['₫', 'US$', '€', 'NaN', 'undefined', 'null', 'Invalid', '{']) await expect(main).not.toContainText(bad);
  for (const link of await main.getByRole('link').all()) expect(await link.getAttribute('href')).not.toContain('..');
  expect(errors).toEqual([]);
});

test('đọc một, đọc hết, lọc Chưa đọc và phân trang', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  for (let index = 1; index <= 21; index++) addStaffNotice(center.slug, center.email, 'CAPSTONE_WAITING', {}, { count: index, minutesAgo: index });
  // Trang đích chưa được tải trước và về chậm: danh sách Chưa đọc rỗng TRƯỚC khi trang mới tới, không được kéo người dùng lại trang thông báo.
  await page.route(/\/admin\/capstones\?.*_rsc=/, async (route) => {
    if (route.request().headers()['next-router-prefetch']) return route.abort();
    await new Promise((resolve) => setTimeout(resolve, 1_000));
    return route.continue();
  });
  await page.goto(adminUrl(center.slug, '/notifications'));
  await expect(rows(page)).toHaveCount(20);
  await expect(page.getByText('Trang 1 / 2')).toBeVisible();
  await expect(bell(page)).toHaveAccessibleName(bellName(21));

  await page.getByRole('button', { name: 'Chưa đọc', exact: true }).click();
  await expect(page).toHaveURL(/filter=unread/);
  await page.getByRole('button', { name: 'Sau' }).click();
  await expect(page).toHaveURL(/page=1/);
  await expect(rows(page)).toHaveCount(1);

  // Đọc dòng duy nhất của trang cuối rồi Back: trang 2 không còn nữa thì về trang 1.
  await rows(page).getByRole('link').click();
  await page.waitForURL(adminUrl(center.slug, '/capstones'));
  await expect(bell(page)).toHaveAccessibleName(bellName(20));
  await page.goBack();
  await expect(page).toHaveURL(/notifications\?filter=unread$/);
  await expect(rows(page)).toHaveCount(20);
  await expect(page.getByRole('navigation', { name: 'Phân trang thông báo' })).toHaveCount(0);

  await markAll(page).click();
  await expect(page.getByText('Không còn thông báo chưa đọc.')).toBeVisible();
  await expect(bell(page)).toHaveAccessibleName(bellName(0));
  await expect(markAll(page)).toBeDisabled();
  await expect(markAll(page)).toBeFocused();

  await page.getByRole('button', { name: 'Tất cả' }).click();
  await expect(rows(page)).toHaveCount(20);
  await expect(page.getByRole('main').getByText('Chưa đọc:')).toHaveCount(0);
});

test('bảng ở chuông: 10 dòng mới nhất, bàn phím, Esc, bấm ra ngoài, Xem tất cả', async ({ page }) => {
  test.skip(phone(), 'Điện thoại không có bảng: chuông sang thẳng trang.');
  const center = await ownerOfNewCenter(page);
  for (let index = 1; index <= 12; index++) addStaffNotice(center.slug, center.email, 'CAPSTONE_WAITING', {}, { count: index, minutesAgo: index });
  await page.route('**/api/admin/notifications/unread-count', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: '{"unread":120}' }));
  await page.goto(adminUrl(center.slug, '/courses'));
  await expect(bell(page)).toHaveAccessibleName(bellName(120));
  await expect(bell(page)).toContainText('99+');
  await page.unroute('**/api/admin/notifications/unread-count');
  const box = await bell(page).boundingBox();
  expect(Math.min(box!.width, box!.height)).toBeGreaterThanOrEqual(44);

  await bell(page).focus();
  await page.keyboard.press('Enter');
  await expect(panel(page)).toBeFocused();
  await expect(bell(page)).toHaveAttribute('aria-expanded', 'true');
  await expect(panel(page).getByRole('listitem')).toHaveCount(10);
  // Danh sách vừa tải mang số mới hơn số chuông đang giữ.
  await expect(bell(page)).toHaveAccessibleName(bellName(12));
  expect((await panel(page).boundingBox())!.width).toBe(380);
  await page.keyboard.press('Escape');
  await expect(panel(page)).toHaveCount(0);
  await expect(bell(page)).toBeFocused();

  // Khổ máy tính hẹp nhất: bảng vẫn nằm trọn trong màn hình.
  const viewport = page.viewportSize()!;
  await page.setViewportSize({ width: 1024, height: 600 });
  await bell(page).click();
  const narrow = (await panel(page).boundingBox())!;
  expect(narrow.x).toBeGreaterThanOrEqual(0);
  expect(narrow.x + narrow.width).toBeLessThanOrEqual(1024);
  expect(narrow.y + narrow.height).toBeLessThanOrEqual(600);
  await page.keyboard.press('Escape');
  await page.setViewportSize(viewport);

  await bell(page).click();
  // Góc trái tiêu đề: chỗ trống của trang, không bị bảng che.
  await page.getByRole('heading', { level: 1 }).click({ position: { x: 4, y: 4 } });
  await expect(panel(page)).toHaveCount(0);
  await expect(bell(page)).toBeFocused();

  // Bấm vào một ô nhập: bảng đóng, focus ở lại ô vừa bấm.
  await bell(page).click();
  await page.getByLabel('Tên khoá học').click({ position: { x: 4, y: 4 } });
  await expect(panel(page)).toHaveCount(0);
  await expect(page.getByLabel('Tên khoá học')).toBeFocused();

  // Tab đi qua hết bảng thì bảng đóng.
  await bell(page).focus();
  await page.keyboard.press('Enter');
  await expect(panel(page).getByRole('listitem')).toHaveCount(10);
  await panel(page).getByRole('link', { name: 'Xem tất cả' }).focus();
  await page.keyboard.press('Tab');
  await expect(panel(page)).toHaveCount(0);

  // Bấm giữa: mở tab mới, bảng còn đó, dòng đã đọc.
  await bell(page).click();
  const opened = page.context().waitForEvent('page');
  await panel(page).getByRole('link', { name: /1 dự án tốt nghiệp/ }).first().click({ button: 'middle' });
  const tab = await opened;
  await expect(tab).toHaveURL(adminUrl(center.slug, '/capstones'));
  await tab.close();
  await expect(panel(page)).toBeVisible();
  await expect(bell(page)).toHaveAccessibleName(bellName(11));

  // Đánh dấu hỏng không cản việc mở trang.
  const failing = (route: import('@playwright/test').Route) => route.fulfill({ status: 500, contentType: 'application/problem+json', body: '{"code":"INTERNAL_ERROR","ref":"abcd1234"}' });
  await page.route('**/api/admin/notifications/read', failing);
  await markAll(page).click();
  await expect(panel(page).getByRole('alert')).toBeVisible();
  await panel(page).getByRole('link', { name: /2 dự án tốt nghiệp/ }).first().click();
  await page.waitForURL(adminUrl(center.slug, '/capstones'));
  await expect(panel(page)).toHaveCount(0);
  await page.unroute('**/api/admin/notifications/read', failing);

  await bell(page).click();
  await markAll(page).click();
  await expect(bell(page)).toHaveAccessibleName(bellName(0));
  await expect(panel(page).getByText('Chưa đọc:')).toHaveCount(0);
  await panel(page).getByRole('link', { name: 'Xem tất cả' }).click();
  await page.waitForURL(adminUrl(center.slug, '/notifications'));
  await expect(panel(page)).toHaveCount(0);
  await expect(page.getByRole('main').getByText('Chưa đọc:')).toHaveCount(0);
});

test('điện thoại: chuông ở thanh trên cạnh nút menu, bấm sang thẳng trang', async ({ page }) => {
  test.skip(!phone(), 'Chỉ khổ điện thoại.');
  const center = await ownerOfNewCenter(page);
  addStaffNotice(center.slug, center.email, 'CAPSTONE_WAITING', {}, { count: 4 });
  await page.goto(adminUrl(center.slug, '/courses'));
  await expect(bell(page)).toHaveAccessibleName(bellName(1));
  const menu = page.getByRole('button', { name: 'Mở menu' });
  const [bellBox, menuBox] = [await bell(page).boundingBox(), await menu.boundingBox()];
  expect(Math.min(bellBox!.width, bellBox!.height)).toBeGreaterThanOrEqual(44);
  expect(bellBox!.x + bellBox!.width).toBeLessThanOrEqual(menuBox!.x);
  expect(Math.abs(bellBox!.y - menuBox!.y)).toBeLessThan(2);

  await menu.click();
  await expect(page.locator('#app-menu').getByRole('link', { name: /Thông báo/ })).toHaveCount(0);
  await bell(page).click();
  await page.waitForURL(adminUrl(center.slug, '/notifications'));
  await expect(page.locator('#app-menu')).toHaveCount(0);
  await expect(panel(page)).toHaveCount(0);
  await expect(page.getByRole('banner')).toContainText('Thông báo');
  await expect(row(page, '4 dự án tốt nghiệp chờ chấm')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('tải lỗi: chuông không hiện số, trang có Thử lại; mất quyền thì thôi hỏi', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  addStaffNotice(center.slug, center.email, 'CAPSTONE_WAITING');
  let status = 500;
  let counted = 0;
  await page.route('**/api/admin/notifications/unread-count', (route) => {
    counted++;
    return status === 200 ? route.continue() : route.fulfill({ status, contentType: 'application/problem+json', body: JSON.stringify({ code: status === 403 ? 'FORBIDDEN' : 'INTERNAL_ERROR' }) });
  });
  await page.route(isList, (route) => route.abort('internetdisconnected'));
  await page.clock.install();
  await page.goto(adminUrl(center.slug, '/notifications'));
  const alert = page.getByRole('main').getByRole('alert');
  await expect(async () => {
    await page.clock.runFor(5_000);
    await expect(alert).toBeVisible({ timeout: 500 });
  }).toPass();
  await expect(bell(page)).toHaveAccessibleName(bellName(0));
  await expect(rows(page)).toHaveCount(0);

  await page.unroute(isList);
  await page.getByRole('button', { name: 'Thử lại' }).click();
  await expect(row(page, '1 dự án tốt nghiệp chờ chấm')).toBeVisible();

  // Lỗi thường thì phút sau hỏi lại; 403 thì dừng. Mất quyền thì cả đếm lẫn danh sách cùng bị từ chối.
  status = 403;
  let listed = 0;
  await page.route(isList, (route) => {
    listed++;
    return route.fulfill({ status: 403, contentType: 'application/problem+json', body: '{"code":"FORBIDDEN"}' });
  });
  let before = counted;
  await page.clock.runFor(61_000);
  await expect.poll(() => counted).toBeGreaterThan(before);
  await page.clock.runFor(2_000);
  await page.waitForTimeout(500);
  before = counted;
  const listedBefore = listed;
  await page.clock.runFor(5 * 60_000);
  await page.waitForTimeout(500);
  expect(counted).toBe(before);
  expect(listed).toBe(listedBefore);
  // Lượt hỏi lại ở nền bị lỗi không xoá các dòng đang đọc.
  await expect(row(page, '1 dự án tốt nghiệp chờ chấm')).toBeVisible();
  await expect(alert).toHaveCount(0);
});

test('giáo viên: không thấy dòng của chủ trung tâm, không có link sang màn chỉ chủ mở được', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  const teacher = await inviteTeacher(browser, page, center);
  addStaffNotice(center.slug, teacher.email, 'CAPSTONE_WAITING', {}, { count: 2, minutesAgo: 1 });
  addStaffNotice(center.slug, teacher.email, 'ORDER_PAID', { ref: 'MP-AN', productName: 'Đơn ẩn', amountMinor: 100, currency: 'VND' }, { ownerOnly: true, minutesAgo: 2 });
  // Không có đường nào tạo dòng này thật; kiểm web không dẫn giáo viên sang màn sẽ từ chối.
  addStaffNotice(center.slug, teacher.email, 'CERTIFICATE_WAITING', {}, { count: 3, minutesAgo: 3 });
  await teacher.page.goto(adminUrl(center.slug, '/notifications'));
  await expect(rows(teacher.page)).toHaveCount(2);
  await expect(teacher.page.getByRole('main')).not.toContainText('Đơn ẩn');
  await expect(row(teacher.page, '2 dự án tốt nghiệp').getByRole('link')).toHaveAttribute('href', '/admin/capstones');
  const locked = row(teacher.page, '3 yêu cầu chứng chỉ');
  await expect(locked.getByRole('link')).toHaveCount(0);
  await expect(bell(teacher.page)).toHaveAccessibleName(bellName(2));
  // Dòng không link: bấm để đánh dấu đã đọc, focus ở lại dòng.
  await locked.getByRole('button').click();
  await expect(bell(teacher.page)).toHaveAccessibleName(bellName(1));
  await expect(locked.getByRole('button')).toHaveCount(0);
  await expect(locked).toBeFocused();
  await teacher.page.context().close();
});

test('khu Moov admin: trung tâm mới đăng ký và các loại của Moov', async ({ page, browser }) => {
  // Sự kiện thật: đăng ký một trung tâm thì Moov admin được báo.
  const visitor = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  const center = await registerCenter(visitor);
  await visitor.context().close();

  await signInAsMoovAdmin(page);
  await page.goto('/moov-admin/notifications');
  await expect(page.getByRole('heading', { name: 'Thông báo', level: 1 })).toBeVisible();
  const registered = row(page, center.name);
  await expect(registered).toContainText('Có trung tâm mới đăng ký');
  await expect(registered).toContainText('Việt Nam');
  const centerHref = await registered.getByRole('link').getAttribute('href');
  expect(centerHref).toMatch(/^\/moov-admin\/centers\/[0-9a-f-]{36}$/);
  const centerId = centerHref!.split('/').pop()!;

  // Hộp thư Moov dùng chung giữa các lượt chạy: đọc hết trước để đếm được.
  if (await markAll(page).isEnabled()) await markAll(page).click();
  await expect(bell(page)).toHaveAccessibleName(bellName(0));
  addStaffNotice(null, MOOV_ADMIN, 'TOPUP_LARGE', { topupId: OTHER_ID, centerId, credits: 200, currency: 'VND', amountMinor: 500000000 });
  addStaffNotice(null, MOOV_ADMIN, 'PAYMENT_MISMATCH', { topupId: OTHER_ID, centerId, orderKind: 'STUDENT_AI', currency: 'USD', expectedMinor: 1000, gatewayMinor: 100 });
  addStaffNotice(null, MOOV_ADMIN, 'AI_FAILURES', { count: 12, threshold: 10 });
  await page.reload();
  await expect(bell(page)).toHaveAccessibleName(bellName(3));
  await page.getByRole('button', { name: 'Chưa đọc', exact: true }).click();
  await expect(rows(page)).toHaveCount(3);
  const large = row(page, 'Có đơn nạp lớn');
  await expect(large).toContainText('200 code');
  await expect(large).toContainText('5.000.000 ₫');
  await expect(large).toContainText(center.name);
  await expect(large.getByRole('link')).toHaveAttribute('href', `/moov-admin/topups?center=${centerId}`);
  await expect(row(page, 'Tiền nạp về lệch số')).toContainText('Cần 10,00 US$');
  await expect(row(page, 'Tiền nạp về lệch số')).toContainText('Cổng báo 1,00 US$');
  await expect(row(page, 'Nhiều lượt AI bị lỗi')).toContainText('12 lượt lỗi trong một giờ (ngưỡng 10)');
  await expect(row(page, 'Nhiều lượt AI bị lỗi').getByRole('link')).toHaveAttribute('href', '/moov-admin');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  if (!phone()) {
    await page.goto('/moov-admin/centers');
    await bell(page).click();
    await expect(panel(page).getByRole('link', { name: /Có đơn nạp lớn/ }).first()).toBeVisible();
    await panel(page).getByRole('link', { name: /Có đơn nạp lớn/ }).first().click();
  } else {
    await large.getByRole('link').click();
  }
  await page.waitForURL(`**/moov-admin/topups?center=${centerId}`);
  await expect(bell(page)).toHaveAccessibleName(bellName(2));

  // Đơn lệch tiền của học sinh không nằm trong danh sách mặc định (chỉ đơn nạp code): link mở đúng loại đơn.
  await page.goto('/moov-admin/notifications?filter=unread');
  await row(page, 'Tiền nạp về lệch số').getByRole('link').click();
  await page.waitForURL(`**/moov-admin/topups?center=${centerId}&kind=STUDENT_AI`);
  await expect(page.getByText('Đơn AI của học sinh', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Bỏ lọc loại đơn' }).click();
  await page.waitForURL(`**/moov-admin/topups?center=${centerId}`);
});
