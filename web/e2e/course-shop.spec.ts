import { expect, test } from '@playwright/test';
import { draftCourse, grantCredits, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('chủ trung tâm đặt tài khoản nhận tiền và sản phẩm; phụ huynh đặt đơn chuyển khoản, thấy mã QR; xác nhận đã nhận tiền thì phụ huynh thấy mã kích hoạt', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  // Mã bán ra trừ 1 credit của trung tâm (trung tâm thường): cho đủ credit, và một khoá để bán.
  grantCredits(center.slug, 5);
  draftCourse(center.slug, 'Khoa hoc lap trinh thu');

  // 1) Tài khoản nhận tiền.
  await page.goto(adminUrl(center.slug, '/shop/payments'));
  await expect(page.getByText('Chưa đặt tài khoản. Cửa hàng chưa nhận đơn chuyển khoản.')).toBeVisible();
  await page.getByLabel('Ngân hàng').selectOption({ label: 'Vietcombank' });
  await page.getByLabel('Số tài khoản').fill('0123456789');
  await page.getByLabel('Tên chủ tài khoản').fill('TRUNG TAM E2E');
  await page.getByRole('button', { name: 'Lưu tài khoản' }).click();
  await expect(page.getByText('Đã lưu tài khoản nhận tiền.')).toBeVisible();

  // 2) Sản phẩm.
  await page.goto(adminUrl(center.slug, '/shop/products'));
  await page.getByRole('button', { name: 'Thêm sản phẩm' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Mã nội bộ').fill('E2E-6');
  await dialog.getByLabel('Tên hiện cho phụ huynh').fill('Sân khấu thử');
  await dialog.getByText('Khoa hoc lap trinh thu').click();
  await dialog.getByLabel('Giá (đồng)').fill('599000');
  await dialog.getByLabel('Giá niêm yết (đồng, không bắt buộc)').fill('999000');
  // K4c: ô trần ngày chỉ hiện khi gói kèm AI Buddy.
  await expect(dialog.getByLabel('Trần lượt mỗi ngày (không bắt buộc)')).toHaveCount(0);
  await dialog.getByLabel('Kèm AI Buddy').check();
  await dialog.getByLabel('Trần lượt mỗi ngày (không bắt buộc)').fill('12');
  await dialog.getByRole('button', { name: 'Lưu', exact: true }).click();
  await expect(page.getByText('Đã lưu sản phẩm.')).toBeVisible();
  await expect(page.getByText('Sân khấu thử')).toBeVisible();
  await expect(page.getByText('Kèm AI Buddy', { exact: true })).toBeVisible();

  // 3) Phụ huynh (không đăng nhập, trình duyệt khác) mua bằng chuyển khoản.
  const parentContext = await browser.newContext({ locale: 'vi-VN' });
  const parent = await parentContext.newPage();
  await parent.goto(`http://${center.slug}.app.localhost:3000/buy`);
  await expect(parent.getByRole('heading', { level: 1, name: 'Mua khoá học cho bé' })).toBeVisible();
  await expect(parent.getByText('Sân khấu thử').first()).toBeVisible();
  await expect(parent.getByText('Kèm AI Buddy: không giới hạn, dùng hợp lý (tối đa 12 lượt mỗi ngày)')).toBeVisible();
  // Chưa điền gì: không gửi được, báo thiếu điều khoản.
  await parent.getByRole('button', { name: /^Chuyển khoản \d/ }).click();
  await expect(parent.getByText('Hãy đồng ý điều khoản để tiếp tục.')).toBeVisible();
  await parent.getByLabel('Email phụ huynh').fill('phuhuynh@example.com');
  await parent.getByLabel('Tên của bé (không bắt buộc)').fill('Minh An');
  await parent.getByLabel(/Tôi đồng ý/).check();
  // Chỉ chuyển khoản: trung tâm thường không có cổng của Moov.
  await expect(parent.getByText('Chuyển khoản ngân hàng (VietQR)')).toBeVisible();
  await expect(parent.getByText('Thẻ hoặc quét QR bằng app ngân hàng')).toHaveCount(0);
  await parent.getByRole('button', { name: /^Chuyển khoản \d/ }).click();

  await expect(parent).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  await expect(parent.getByRole('heading', { level: 1, name: 'Quét mã để chuyển khoản' })).toBeVisible();
  await expect(parent.getByAltText('Mã QR chuyển khoản VietQR')).toBeVisible();
  await expect(parent.getByText('0123456789')).toBeVisible();
  const content = await parent.getByText(/^MOOV[A-Z0-9]{6}$/).textContent();
  expect(content).toBeTruthy();
  const ref = content!.slice(4);
  // Không tràn ngang ở điện thoại.
  expect(await parent.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // 4) Chủ trung tâm đối chiếu sao kê, bấm đã nhận tiền.
  await page.goto(adminUrl(center.slug, '/shop'));
  const row = page.getByRole('row').filter({ hasText: ref });
  await expect(row).toContainText('ph***nh@example.com');
  await expect(row).toContainText('Vietcombank ••6789');
  await row.getByRole('button', { name: 'Đã nhận tiền' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Đã nhận tiền' }).click();
  await expect(page.getByText(`Đã xác nhận đơn ${ref}, mã đã gửi.`)).toBeVisible();

  // 5) Phụ huynh thấy mã và nút kích hoạt.
  await parent.reload();
  await expect(parent.getByRole('heading', { level: 1, name: 'Đã nhận được tiền' })).toBeVisible();
  await expect(parent.getByText(/^[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$/)).toBeVisible();
  await expect(parent.getByRole('link', { name: 'Kích hoạt cho bé' })).toHaveAttribute('href', /\/activate\?code=/);
  // Mở link ở trình duyệt khác (không có token): không lộ mã.
  const stranger = await browser.newContext({ locale: 'vi-VN' });
  const other = await stranger.newPage();
  await other.goto(parent.url());
  await expect(other.getByText(/Không mở được đơn này/)).toBeVisible();
  await parentContext.close();
  await stranger.close();
});

test('trung tâm tạo sản phẩm học thử; phụ huynh chỉ nhập email, nhận ngay mã học thử, không thanh toán; email thứ hai bị chặn', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 5);
  draftCourse(center.slug, 'Khoa hoc thu mot thang');

  await page.goto(adminUrl(center.slug, '/shop/products'));
  await page.getByRole('button', { name: 'Thêm sản phẩm' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Mã nội bộ').fill('TRIAL-1');
  await dialog.getByLabel('Tên hiện cho phụ huynh').fill('Học thử Sân khấu');
  await dialog.getByLabel('Loại').selectOption('TRIAL');
  await dialog.getByText('Khoa hoc thu mot thang').click();
  // Học thử không có ô giá.
  await expect(dialog.getByLabel('Giá (đồng)')).toHaveCount(0);
  await dialog.getByLabel('Thời hạn (tháng)').selectOption('1');
  await dialog.getByRole('button', { name: 'Lưu', exact: true }).click();
  await expect(page.getByText('Đã lưu sản phẩm.')).toBeVisible();

  // Chưa có cách trả tiền nào, chỉ có học thử: trang mua vẫn mở phần học thử.
  const parentContext = await browser.newContext({ locale: 'vi-VN' });
  const parent = await parentContext.newPage();
  await parent.goto(`http://${center.slug}.app.localhost:3000/buy`);
  await expect(parent.getByRole('heading', { name: 'Học thử miễn phí' })).toBeVisible();
  await parent.getByRole('button', { name: 'Học thử miễn phí' }).click();
  await parent.getByLabel('Email phụ huynh').fill('phuhuynh.thu@example.com');
  await parent.getByLabel(/Tôi đồng ý/).check();
  await parent.getByRole('button', { name: 'Nhận mã học thử' }).click();

  await expect(parent).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  await expect(parent.getByRole('heading', { level: 1, name: 'Mã học thử đã sẵn sàng' })).toBeVisible();
  await expect(parent.getByText(/^[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$/)).toBeVisible();
  await expect(parent.getByRole('link', { name: 'Kích hoạt cho bé' })).toHaveAttribute('href', /\/activate\?code=/);

  // Cùng email và cùng bé (ở đây không nhập tên) học thử lần nữa: bị chặn (V118: một lần mỗi bé).
  await parent.goto(`http://${center.slug}.app.localhost:3000/buy`);
  await parent.getByRole('button', { name: 'Học thử miễn phí' }).click();
  await parent.getByLabel('Email phụ huynh').fill('phuhuynh.thu@example.com');
  await parent.getByLabel(/Tôi đồng ý/).check();
  await parent.getByRole('button', { name: 'Nhận mã học thử' }).click();
  await expect(parent.getByText('Bạn đã đăng ký học thử khoá này cho bé này rồi.')).toBeVisible();
  await parentContext.close();
});
