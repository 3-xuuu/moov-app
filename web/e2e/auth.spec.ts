import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { MOOV_ADMIN, adminUrl, login, ownerOfNewCenter, registerCenter, signInAsMoovAdmin, unique } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

test('chủ trung tâm đăng ký, đặt mật khẩu, đăng nhập rồi vào thẳng trang quản trị', async ({ page }) => {
  const center = await ownerOfNewCenter(page);

  await expect(page.getByRole('heading', { level: 1, name: /^Chào / })).toBeVisible();
  await expect(page.getByText(`Số liệu của ${center.name}`)).toBeVisible();
  // Vai trò hiện ở chip thanh trên (máy tính) và ở dòng tài khoản của menu (điện thoại: menu đóng, nên chỉ kiểm có trong trang).
  const role = page.getByText('Chủ trung tâm', { exact: true });
  if (test.info().project.name === 'desktop') await expect(role.filter({ visible: true }).first()).toBeVisible();
  else await expect(role.first()).toBeAttached();
});

test('mở trang quản trị khi chưa đăng nhập thì về trang đăng nhập, đăng nhập xong quay lại đúng trang', async ({ page, context }) => {
  const center = await registerCenter(page);
  await context.clearCookies();

  await page.goto(adminUrl(center.slug));
  await page.waitForURL(/app\.localhost:3000\/login\?next=/);
  await login(page, center.email);

  await page.waitForURL(adminUrl(center.slug));
  await expect(page.getByRole('heading', { level: 1, name: /^Chào / })).toBeVisible();
  await expect(page.getByText(`Số liệu của ${center.name}`)).toBeVisible();
});

test('hết phiên ở Moov admin và ở trang chọn nơi làm việc thì về đăng nhập, đăng nhập xong quay lại đúng trang', async ({ page, context }) => {
  await signInAsMoovAdmin(page);

  await context.clearCookies();
  const before = await page.evaluate(() => history.length);
  await page.goto('/moov-admin/topups');
  await page.waitForURL(/\/login\?next=.*moov-admin%2Ftopups/);
  // Trang đăng nhập THAY chỗ trang vừa bị đẩy ra (một mục lịch sử cho cả hai): Back không quay về trang kẹt "Đang tải".
  expect(await page.evaluate(() => history.length)).toBe(before + 1);
  await login(page, MOOV_ADMIN);
  await page.waitForURL('http://app.localhost:3000/moov-admin/topups');
  await expect(page.getByRole('heading', { level: 1, name: 'Đơn nạp' })).toBeVisible();

  await context.clearCookies();
  await page.goto('/centers');
  await page.waitForURL(/\/login\?next=.*%2Fcenters$/);
  await login(page, MOOV_ADMIN);
  await page.waitForURL('http://app.localhost:3000/centers');
  await expect(page.getByRole('heading', { level: 1, name: 'Chọn nơi làm việc' })).toBeVisible();
  await expect(page.getByRole('link', { name: /Moov admin/ })).toBeVisible();
});

test('chủ trung tâm khác không vào được trang quản trị của trung tâm này', async ({ page }) => {
  const first = await registerCenter(page);
  await ownerOfNewCenter(page);

  await page.goto(adminUrl(first.slug));

  await expect(page.getByRole('heading', { name: 'Tài khoản này không mở được trang này' })).toBeVisible();
});

test('đăng xuất thì về trang đăng nhập, mở lại trang quản trị phải đăng nhập lại', async ({ page, isMobile }) => {
  const center = await ownerOfNewCenter(page);

  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('button', { name: 'Đăng xuất' }).click();
  await page.waitForURL('http://app.localhost:3000/login');

  await page.goto(adminUrl(center.slug));
  await page.waitForURL(/\/login\?next=/);
});

test('sai mật khẩu báo một câu chung, quên mật khẩu không nói email có tồn tại hay không', async ({ page }) => {
  await page.goto('/login');
  await login(page, 'khong-co-ai@example.com', 'sai-mat-khau-1');
  // Next cũng có một vùng role=alert (route announcer): tìm theo nội dung.
  await expect(page.getByText('Email hoặc mật khẩu không đúng.')).toBeVisible();

  await page.goto('/forgot-password');
  await page.getByLabel('Email').fill('khong-co-ai@example.com');
  await page.getByRole('button', { name: 'Gửi link' }).click();
  await expect(page.getByText('Nếu khong-co-ai@example.com có tài khoản', { exact: false })).toBeVisible();
});

test('đăng ký chọn quốc gia, không còn ô địa chỉ app và ô ngôn ngữ; địa chỉ app sinh từ tên, bỏ dấu tiếng Việt', async ({ page }) => {
  await page.goto('/register');
  await expect(page.getByLabel('Địa chỉ app')).toHaveCount(0);
  await expect(page.getByLabel('Ngôn ngữ app học sinh')).toHaveCount(0);

  // Ô tìm CHỈ lọc danh sách, không đổi nước đang chọn (nước quyết định cổng thanh toán); chọn một dòng mới đổi.
  // Form gọn (b384785) không còn dòng báo cổng thanh toán: cổng do api chọn theo nước, kiểm ở `RegisterIT`/`PaypalIT`.
  const country = page.getByLabel('Quốc gia của trung tâm');
  await country.selectOption('VN');
  // Gõ lại tới khi React đã hydrate xong (gõ trước đó thì ô bị đặt về rỗng khi hydrate).
  await expect(async () => {
    await page.getByRole('searchbox', { name: 'Tìm quốc gia' }).fill('nhat ban');
    await expect(country.locator('option')).toHaveCount(3, { timeout: 1_000 });
  }).toPass();
  await expect(country).toHaveValue('VN');
  await country.selectOption('JP');
  // Xoá ô tìm thì danh sách đủ nước trở lại, nước đã chọn giữ nguyên.
  await page.getByRole('searchbox', { name: 'Tìm quốc gia' }).fill('');
  await expect(country).toHaveValue('JP');
  await country.selectOption('VN');

  await page.getByLabel('Tên trung tâm').fill('Trung tâm Anh Ngữ Đông Á');
  await page.getByLabel('Họ tên người phụ trách').fill('Nguyễn Văn E2E');
  await page.getByLabel('Email đăng nhập').fill(`${unique('dia-chi')}@example.com`);
  await page.getByLabel(/Tôi đồng ý/).check();
  const registered = page.waitForResponse((r) => r.url().includes('/api/public/centers/register') && r.request().method() === 'POST');
  await page.getByRole('button', { name: 'Tạo trung tâm' }).click();
  const body = (await (await registered).json()) as { slug: string; adminUrl: string };
  // Bỏ dấu, đ thành d, bỏ tiền tố "trung-tam-"; trùng thì có hậu tố số (chạy lại test nhiều lần trên cùng DB dev).
  expect(body.slug).toMatch(/^anh-ngu-dong-a(-[a-z0-9]+)?$/);
  expect(body.adminUrl).toContain(`${body.slug}.app.localhost`);
});
