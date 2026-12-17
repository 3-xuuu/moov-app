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
  await page.getByLabel('Email', { exact: true }).fill(email);
  await page.getByRole('button', { name: 'Gửi mã' }).click();
  await page.getByLabel('Mã 6 số').fill(latestOtp(email));
  await page.getByRole('button', { name: 'Đăng nhập' }).click();
}

function display(code: string): string {
  return code.replace(/(.{4})(?=.)/g, '$1-');
}

test('thời hạn mã có 1, 3, 6, 9, 12 tháng và mỗi mã vẫn 1 credit', async ({ page, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 5);
  await openNav(page, isMobile, 'Khoá học & Studio');
  await page.getByLabel('Tên khoá học').fill('Khoá thời hạn');
  await page.getByRole('button', { name: 'Tạo', exact: true }).click();
  await expect(page.getByRole('link', { name: 'Khoá thời hạn' })).toBeVisible();

  await openNav(page, isMobile, 'Mã kích hoạt');
  await page.getByRole('button', { name: 'Tạo lô mã' }).click();
  await page.getByRole('button', { name: 'Tiếp tục' }).click();
  await page.getByLabel('Số mã', { exact: true }).fill('2');
  await page.getByRole('button', { name: 'Tiếp tục' }).click();

  // Năm mức thời hạn, mỗi mức ghi giá 1 credit mỗi mã.
  for (const months of [1, 3, 6, 9, 12]) await expect(page.getByText(`${months} tháng`, { exact: true })).toBeVisible();
  await expect(page.getByText('2 tháng', { exact: true })).toHaveCount(0);
  await page.getByText('1 tháng', { exact: true }).click();
  await page.getByRole('button', { name: 'Tiếp tục' }).click();
  await expect(page.getByText('−2 credit')).toBeVisible();
  await page.getByRole('button', { name: 'Tạo 2 mã' }).click();
  await expect(page.getByText('Đã tạo lô #0001')).toBeVisible();
});

test('tạo khoá và lô mã, tải Excel và PDF thẻ in, huỷ một mã; học sinh mở link QR, đăng nhập OTP, kích hoạt', async ({ page, browser, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 20);

  // ── Chủ trung tâm: khoá học, lô mã ──
  await openNav(page, isMobile, 'Khoá học & Studio');
  await page.getByLabel('Tên khoá học').fill('Cambridge Starters');
  await page.getByRole('button', { name: 'Tạo', exact: true }).click();
  await expect(page.getByText('Đã tạo khoá "Cambridge Starters".')).toBeVisible();
  await expect(page.getByRole('link', { name: 'Cambridge Starters' })).toBeVisible();

  await openNav(page, isMobile, 'Mã kích hoạt');
  await expect(page.getByText('Số dư 20 credit')).toBeVisible();
  await page.getByRole('button', { name: 'Tạo lô mã' }).click();
  // Bước 1: khoá học (mặc định chọn khoá đầu). Bước 2: số lượng. Bước 3: thời hạn và ghi chú. Bước 4: xem lại chi phí rồi tạo.
  await page.getByRole('button', { name: 'Tiếp tục' }).click();
  await page.getByLabel('Số mã', { exact: true }).fill('3');
  await page.getByRole('button', { name: 'Tiếp tục' }).click();
  await page.getByLabel('Ghi chú lô', { exact: true }).fill('Lớp 3A');
  await page.getByRole('button', { name: 'Tiếp tục' }).click();
  await expect(page.getByText('−3 credit')).toBeVisible();
  await expect(page.getByText('17', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Tạo 3 mã' }).click();

  // Màn "Đã tạo lô": đã trừ credit và ba cách giao mã.
  await expect(page.getByText('Đã tạo lô #0001')).toBeVisible();
  await expect(page.getByText('3 mã Cambridge Starters đã sẵn sàng')).toBeVisible();
  await expect(page.getByText('Đã trừ 3 credit,')).toBeVisible();
  await expect(page.getByRole('link', { name: 'Gửi email' })).toBeVisible();
  await page.getByRole('button', { name: 'Xong' }).click();
  await expect(page.getByText('Số dư 17 credit')).toBeVisible();

  await page.getByRole('link', { name: 'Mở chi tiết lô #0001' }).click();
  await expect(page.getByRole('heading', { name: 'Lô #0001 · Cambridge Starters' })).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Chưa dùng' })).toHaveCount(3);

  // Tải file: có tên và đuôi đúng; lỗi sẽ hiện thành câu báo lỗi chứ không phải trang JSON.
  const excel = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Tải Excel' }).click();
  expect((await excel).suggestedFilename()).toMatch(new RegExp(`^ma-kich-hoat-${center.slug}.*\\.xlsx$`));
  // Thẻ in: mở trang xem trước và tuỳ chọn (Figma V5-09), rồi tải PDF ở đó.
  await page.getByRole('link', { name: /Thẻ in PDF/ }).click();
  await expect(page.getByRole('heading', { name: /^Thẻ in · Lô/ })).toBeVisible();
  // Khoá mới chưa chọn thế giới: công tắc ảnh khoá và nói lý do. Đổi ngôn ngữ thì xem trước đổi theo, tuỳ chọn đi theo yêu cầu tải.
  await expect(page.getByRole('switch', { name: 'Ảnh thế giới trên thẻ' })).toBeDisabled();
  await expect(page.getByText('Khoá này chưa chọn thế giới', { exact: false })).toBeVisible();
  await page.getByRole('switch', { name: 'Đường cắt' }).click();
  await page.getByRole('button', { name: 'EN', exact: true }).click();
  await expect(page.getByText('Activation code').first()).toBeVisible();
  await expect(page.getByLabel('Dòng hướng dẫn')).toHaveValue('Scan QR · sign in · tap Activate');
  const pdfRequest = page.waitForRequest((request) => request.url().includes('/cards.pdf'));
  const pdf = page.waitForEvent('download');
  await page.getByRole('button', { name: /^Tải PDF \(\d+ thẻ\)$/ }).click();
  const requested = (await pdfRequest).url();
  expect(requested).toContain('cutLines=false');
  expect(requested).toContain('lang=en');
  expect((await pdf).suggestedFilename()).toMatch(/\.pdf$/);
  await page.getByRole('link', { name: /Về lô/ }).click();

  // Huỷ một mã chưa dùng: xác nhận, hoàn đúng 1 credit.
  await page.getByRole('button', { name: 'Huỷ mã' }).first().click();
  await expect(page.getByRole('dialog', { name: 'Huỷ mã này?' })).toBeVisible();
  await expect(page.getByText('Hoàn 1 credit vào ví (17 thành 18).')).toBeVisible();
  await page.getByRole('button', { name: 'Huỷ mã · hoàn 1 credit' }).click();
  await expect(page.getByText('Đã huỷ mã, hoàn 1 credit.')).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Chưa dùng' })).toHaveCount(2);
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
  await phone.getByRole('button', { name: 'Vào bản đồ học' }).click();
  await expect(phone.getByRole('heading', { name: 'Cambridge Starters' })).toBeVisible();
  await expect(phone.getByText('Sắp mở', { exact: true })).toBeVisible();
  await expect(phone.getByRole('heading', { name: 'Khoá học sắp mở' })).toBeVisible();
  expect(await phone.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  // Thiết bị của máy này nằm ở menu "Em".
  await phone.getByRole('navigation', { name: 'Điều hướng' }).getByRole('link', { name: 'Em' }).click();
  await expect(phone.getByText('Máy này')).toBeVisible();
  expect(await phone.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Dùng lại mã đó từ ô "Có mã khoá học mới?" của trang chủ: chuyển sang màn kích hoạt với mã điền sẵn, báo đã dùng.
  await phone.getByRole('navigation', { name: 'Điều hướng' }).getByRole('link', { name: 'Thế giới' }).click();
  await phone.getByRole('textbox', { name: 'Mã khoá học mới' }).fill(code);
  await phone.getByRole('button', { name: 'Mở khoá' }).click();
  await expect(phone.getByLabel('Mã kích hoạt')).toHaveValue(display(code));
  await phone.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(phone.getByText('Mã này đã được dùng.')).toBeVisible();

  // Chủ trung tâm thấy mã đã kích hoạt.
  await page.reload();
  await expect(page.getByRole('row').filter({ hasText: 'Đang học' })).toHaveCount(1);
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
