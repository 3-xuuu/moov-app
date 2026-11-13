import { expect, test, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, resetRateLimits } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

function studentUrl(slug: string, path = '/'): string {
  return `http://${slug}.app.localhost:3000${path}`;
}

/** Mở một mục menu: trên điện thoại phải mở menu trước. */
async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name }).click();
}

/** Đăng nhập học sinh bằng email và OTP trong hàng đợi email. */
async function studentLogin(page: Page, email: string) {
  await page.getByLabel('Số điện thoại hoặc email').fill(email);
  await page.getByRole('button', { name: 'Gửi mã' }).click();
  await page.getByLabel('Mã 6 số').fill(latestOtp(email));
  await page.getByRole('button', { name: 'Đăng nhập' }).click();
}

function display(code: string): string {
  return code.replace(/(.{4})(?=.)/g, '$1-');
}

test('tạo khoá và lô mã, tải Excel và PDF thẻ in, huỷ một mã; học sinh mở link QR, đăng nhập OTP, kích hoạt', async ({ page, browser, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 20);

  // ── Chủ trung tâm: khoá học, lô mã ──
  await openNav(page, isMobile, 'Khoá học');
  await page.getByLabel('Tên khoá học').fill('Cambridge Starters');
  await page.getByRole('button', { name: 'Tạo khoá' }).click();
  await expect(page.getByText('Đã tạo khoá "Cambridge Starters".')).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Cambridge Starters' })).toBeVisible();

  await openNav(page, isMobile, 'Mã kích hoạt');
  await expect(page.getByText('Số dư 20 credit')).toBeVisible();
  await page.getByRole('button', { name: 'Tạo lô mã' }).click();
  await page.getByLabel('Số mã', { exact: true }).fill('3');
  await expect(page.getByText(/Lô này tốn 3 credit .* Số dư 20, còn lại 17/)).toBeVisible();
  await page.getByLabel('Tên lô (không bắt buộc)').fill('Lớp 3A');
  await page.getByRole('button', { name: 'Tạo 3 mã' }).click();
  await expect(page.getByText('Đã tạo lô 3 mã.')).toBeVisible();
  await expect(page.getByText('Số dư 17 credit')).toBeVisible();

  await page.getByRole('link', { name: 'Lớp 3A' }).click();
  await expect(page.getByRole('heading', { name: 'Lớp 3A' })).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Còn dùng' })).toHaveCount(3);

  // Tải file: có tên và đuôi đúng; lỗi sẽ hiện thành câu báo lỗi chứ không phải trang JSON.
  const excel = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Tải Excel' }).click();
  expect((await excel).suggestedFilename()).toMatch(/^ma-kich-hoat-e2e.*\.xlsx$/);
  const pdf = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Tải PDF thẻ in' }).click();
  expect((await pdf).suggestedFilename()).toMatch(/\.pdf$/);

  // Huỷ một mã chưa dùng: xác nhận, hoàn đúng 1 credit.
  await page.getByRole('button', { name: 'Huỷ mã' }).first().click();
  await expect(page.getByText('Huỷ mã này và hoàn 1 credit?')).toBeVisible();
  await page.getByRole('button', { name: 'Xác nhận huỷ' }).click();
  await expect(page.getByText('Đã huỷ mã, hoàn 1 credit.')).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Còn dùng' })).toHaveCount(2);
  await expect(page.getByRole('row').filter({ hasText: 'Đã huỷ' })).toHaveCount(1);

  // ── Học sinh: mở link trong QR ──
  const [code] = availableCodes(center.slug);
  const email = `${unique('hs')}@example.com`;
  const phone = await (await browser.newContext({ locale: 'vi-VN', viewport: { width: 390, height: 844 } })).newPage();
  await phone.goto(studentUrl(center.slug, `/activate?code=${display(code)}`));
  await expect(phone.getByRole('heading', { name: 'Đăng nhập' })).toBeVisible();
  await expect(phone.getByText('Mã trên thẻ đã điền sẵn')).toBeVisible();
  await studentLogin(phone, email);

  // Mã đã điền sẵn từ link; lần đầu vào trung tâm phải tick đồng ý Điều khoản.
  await expect(phone.getByLabel('Mã kích hoạt')).toHaveValue(display(code));
  const submit = phone.getByRole('button', { name: 'Kích hoạt', exact: true });
  await expect(submit).toBeDisabled();
  await phone.getByLabel(/Tôi đồng ý/).check();
  await submit.click();
  await expect(phone.getByRole('heading', { name: 'Mở khoá thành công!' })).toBeVisible();
  await expect(phone.getByText(/Bạn đã có khoá "Cambridge Starters"/)).toBeVisible();
  // Không có thanh cuộn ngang trên điện thoại.
  expect(await phone.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Trang chủ có khoá vừa kích hoạt. Khoá tối thiểu của Code Engine chưa xuất bản bài nên là thẻ "Sắp mở".
  await phone.getByRole('link', { name: 'Vào thế giới' }).click();
  await expect(phone.getByRole('heading', { name: 'Cambridge Starters' })).toBeVisible();
  await expect(phone.getByText('Sắp mở', { exact: true })).toBeVisible();
  await expect(phone.getByRole('heading', { name: 'Khoá học sắp mở' })).toBeVisible();
  expect(await phone.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  // Thiết bị của máy này nằm ở menu "Em".
  await phone.getByRole('navigation', { name: 'Điều hướng' }).getByRole('link', { name: 'Em' }).click();
  await expect(phone.getByText('Máy này')).toBeVisible();
  expect(await phone.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Dùng lại mã đó từ ô "Có mã khoá học mới?" của trang chủ: chuyển sang màn kích hoạt với mã điền sẵn, báo đã dùng.
  await phone.getByRole('navigation', { name: 'Điều hướng' }).getByRole('link', { name: 'Trang chủ' }).click();
  await phone.getByRole('textbox', { name: 'Mã khoá học mới' }).fill(code);
  await phone.getByRole('button', { name: 'Mở khoá' }).click();
  await expect(phone.getByLabel('Mã kích hoạt')).toHaveValue(display(code));
  await phone.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(phone.getByText('Mã này đã được dùng.')).toBeVisible();

  // Chủ trung tâm thấy mã đã kích hoạt.
  await page.reload();
  await expect(page.getByRole('row').filter({ hasText: 'Đã kích hoạt' })).toHaveCount(1);
  await phone.context().close();
});

test('mã sai báo lỗi, sai 5 lần thì khoá kích hoạt', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  const email = `${unique('hs')}@example.com`;
  const student = await (await browser.newContext({ locale: 'vi-VN', viewport: { width: 1366, height: 768 } })).newPage();
  await student.goto(studentUrl(center.slug, '/activate'));
  await studentLogin(student, email);
  await student.getByLabel(/Tôi đồng ý/).check();

  await student.getByLabel('Mã kích hoạt').fill('ABCD-2345-EFGH-6789');
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(student.getByText('Mã không đúng. Hãy kiểm tra lại từng ký tự.')).toBeVisible();
  for (let i = 0; i < 4; i++) {
    await student.getByLabel('Mã kích hoạt').fill(`ABCD-2345-EFGH-67${80 + i}`);
    await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
    await expect(student.getByRole('alert').filter({ hasText: /Mã không đúng|Bạn nhập sai quá nhiều lần/ })).toBeVisible();
  }
  await student.getByLabel('Mã kích hoạt').fill('ABCD-2345-EFGH-6799');
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(student.getByText('Bạn nhập sai quá nhiều lần. Hãy thử lại sau 15 phút.')).toBeVisible();
  await student.context().close();
});
