import { expect, test, type Page } from '@playwright/test';
import { latestEmailLink, resetRateLimits } from './devDb';
import { adminUrl, login, ownerOfNewCenter, PASSWORD, unique } from './helpers';

// Lỗi trong màn (Nhóm 17, E2): nút theo vai trò, thử lại thật sự tải lại, mã hỗ trợ của lỗi hệ thống. Lỗi được dựng bằng `page.route`.
test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

const problem = (status: number, code: string, extra: Record<string, unknown> = {}) => ({
  status,
  contentType: 'application/problem+json',
  body: JSON.stringify({ status, code, detail: code, ...extra }),
});

/** Tạo khoá khi api trả "hết code": lỗi nằm ngay dưới form đã bấm. */
async function createCourseWithoutCredit(page: Page, slug: string) {
  await page.route('**/api/admin/courses', (route) =>
    route.request().method() === 'POST' ? route.fulfill(problem(409, 'INSUFFICIENT_CREDIT')) : route.continue(),
  );
  await page.goto(adminUrl(slug, '/courses'));
  await page.getByLabel('Tên khoá học').fill('Khoá thử lỗi');
  await page.getByRole('button', { name: 'Tạo', exact: true }).click();
  return page.getByRole('alert').filter({ hasText: 'Số dư không đủ' });
}

test('hết code: chủ trung tâm có nút nạp, giáo viên được bảo nhờ chủ trung tâm', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  const notice = await createCourseWithoutCredit(page, center.slug);
  await expect(notice.getByRole('link', { name: 'Nạp code' })).toHaveAttribute('href', '/admin/wallet/topup');
  // Đang điền dở form: mở tab mới để không mất những gì đã gõ.
  await expect(notice.getByRole('link', { name: 'Nạp code' })).toHaveAttribute('target', '_blank');
  await expect(notice).toContainText('phần bạn đang nhập ở đây vẫn còn');
  await expect(notice).not.toContainText('Mã hỗ trợ');

  const teacherEmail = `${unique('gv')}@example.com`;
  const invited = await page.request.post(adminUrl(center.slug).replace('/admin', '/api/admin/members'), {
    headers: { Origin: new URL(adminUrl(center.slug)).origin },
    data: { email: teacherEmail, fullName: 'Cô Lan' },
  });
  expect(invited.status()).toBe(201);
  const teacher = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() })).newPage();
  await teacher.goto(latestEmailLink(teacherEmail, 'acceptUrl'));
  await teacher.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await teacher.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await teacher.getByRole('button', { name: 'Nhận lời mời' }).click();
  await teacher.getByRole('link', { name: 'Đăng nhập' }).click();
  await login(teacher, teacherEmail);
  await teacher.waitForURL(adminUrl(center.slug));

  const asked = await createCourseWithoutCredit(teacher, center.slug);
  await expect(asked).toContainText('Nhờ chủ trung tâm nạp thêm code.');
  await expect(asked.getByRole('link', { name: 'Nạp code' })).toHaveCount(0);
  await teacher.context().close();
});

test('mất mạng khi tải màn: khối lỗi có nút Thử lại, bấm thì tải được', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.route('**/api/admin/wallet', (route) => route.abort('internetdisconnected'));
  await page.goto(adminUrl(center.slug, '/wallet'));
  const notice = page.getByRole('alert').filter({ hasText: 'Không kết nối được' });
  await expect(notice).toBeVisible();
  await page.unroute('**/api/admin/wallet');
  const retry = page.getByRole('button', { name: 'Thử lại' });
  expect((await retry.boundingBox())!.height).toBeGreaterThanOrEqual(44);
  await retry.click();
  await expect(notice).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Nạp thêm code' })).toBeVisible();
});

test('lỗi hệ thống kèm mã hỗ trợ; mất phiên thì có nút đăng nhập lại kèm đường quay lại', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.route('**/api/admin/wallet', (route) => route.fulfill(problem(500, 'INTERNAL_ERROR', { ref: 'AB23CD45' })));
  await page.goto(adminUrl(center.slug, '/wallet'));
  await expect(page.getByRole('alert').filter({ hasText: 'Mã hỗ trợ: AB23CD45' })).toBeVisible();

  await page.unroute('**/api/admin/wallet');
  await page.route('**/api/admin/wallet', (route) => route.fulfill(problem(401, 'UNAUTHENTICATED')));
  // apiFetch thử làm mới phiên khi gặp 401: cho bước đó trượt như khi phiên đã hết hẳn.
  await page.route('**/api/auth/refresh', (route) => route.fulfill(problem(401, 'UNAUTHENTICATED')));
  await page.getByRole('button', { name: 'Thử lại' }).click();
  await page.getByRole('button', { name: 'Đăng nhập lại' }).click();
  await page.waitForURL(/app\.localhost:3000\/login\?/);
  expect(new URL(page.url()).searchParams.get('next')).toBe(adminUrl(center.slug, '/wallet'));
});
