import { expect, test, type Page } from '@playwright/test';
import { availableCodes, grantCredits, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

/** Mục ở thanh trên của trang công khai; điện thoại mở menu trước. */
async function openHeaderLink(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('banner').getByRole('link', { name, exact: true }).click();
}

async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name }).click();
}

test('trang chủ có hai lối vào: phụ huynh sang danh bạ, trung tâm xuống khối đăng ký', async ({ page, isMobile }) => {
  await page.goto('/');
  // Điện thoại dùng tiêu đề ngắn của frame V0-08 ("thế giới học.").
  await expect(page.getByRole('heading', { level: 1, name: /^Một mã thẻ\. Mở cả thế giới học/ })).toBeVisible();
  await expect(page.getByLabel(/^Pass Code/)).toBeVisible();
  await expect(page.getByRole('main').getByRole('link', { name: /^Đăng ký (miễn phí|trung tâm)$/ })).toHaveAttribute('href', '/register');
  // Câu hỏi thường gặp mở được bằng thẻ details, không cần JavaScript.
  await page.getByText('Một tài khoản học được trên mấy máy?').click();
  await expect(page.getByText('Tối đa 2 thiết bị, mỗi lúc một máy học.')).toBeVisible();

  await page.getByRole('main').getByRole('link', { name: 'Xem các trung tâm dùng Moov App' }).click();
  await expect(page).toHaveURL(/\/parents$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Trung tâm đang học bằng Moov App' })).toBeVisible();

  await openHeaderLink(page, isMobile, 'Nhà giáo dục');
  await expect(page).toHaveURL(/app\.localhost:3000\/educators$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Chuyển đổi số trung tâm trong 24 giờ' })).toBeVisible();
});

const SITE_PAGES = [
  { link: 'Nhà giáo dục', path: '/educators', h1: 'Chuyển đổi số trung tâm trong 24 giờ', register: true },
  { link: 'Thế giới học', path: '/worlds', h1: 'Mỗi khoá học là một thế giới', register: false },
  { link: 'Bảng giá', path: '/pricing', h1: 'Trả theo số mã, không phí tháng', register: true },
] as const;

for (const item of SITE_PAGES) {
  test(`${item.path} là trang riêng: có tiêu đề, canonical, mục menu đang chọn`, async ({ page, isMobile }) => {
    await page.goto('/');
    await openHeaderLink(page, isMobile, item.link);
    await expect(page).toHaveURL(new RegExp(`${item.path}$`));
    await expect(page.getByRole('heading', { level: 1, name: item.h1 })).toBeVisible();
    if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
    await expect(page.getByRole('banner').getByRole('link', { name: item.link })).toHaveAttribute('aria-current', 'page');
    if (item.register) await expect(page.getByRole('main').getByRole('link', { name: /^Đăng ký (miễn phí|trung tâm)$/ }).first()).toHaveAttribute('href', '/register');
    // Canonical kiểm tra ở lần tải mới (HTML do server trả, thứ công cụ tìm kiếm đọc).
    await page.goto(item.path);
    await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', new RegExp(`${item.path}$`));
  });
}

test('trang chủ có dữ liệu FAQPage và dẫn sang từng trang riêng', async ({ page }) => {
  await page.goto('/');
  expect(await page.locator('script[type="application/ld+json"]').allInnerTexts()).toEqual(expect.arrayContaining([expect.stringContaining('"@type":"FAQPage"')]));
  for (const href of ['/educators', '/worlds', '/pricing']) {
    await expect(page.getByRole('main').locator(`a[href="${href}"]`).first()).toBeAttached();
  }
});

test('ô Pass Code ở trang chủ tìm trung tâm của mã rồi mở trang kích hoạt của trung tâm đó, mã điền sẵn', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 5);
  const origin = new URL(page.url()).origin;
  const course = await page.request.post(`${origin}/api/admin/courses`, { headers: { Origin: origin }, data: { title: 'Starters' } });
  expect(course.ok()).toBeTruthy();
  const batch = await page.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId: (await course.json()).id, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() },
  });
  expect(batch.ok()).toBeTruthy();
  const [code] = availableCodes(center.slug);
  const grouped = code.match(/.{4}/g)!.join('-');

  await page.goto('/');
  const input = page.getByLabel(/^Pass Code/);
  await input.fill('ABCD');
  await page.getByRole('button', { name: 'Vào học ngay' }).click();
  await expect(page.getByRole('main').getByRole('alert')).toHaveText('Mã có 16 ký tự, em kiểm tra lại nhé.');

  await input.fill('2222 2222 2222 2222');
  await expect(input).toHaveValue('2222-2222-2222-2222');
  await page.getByRole('button', { name: 'Vào học ngay' }).click();
  await expect(page.getByRole('main').getByRole('alert')).toHaveText('Không tìm thấy mã này. Em kiểm tra lại các ký tự trên thẻ nhé.');

  // Gõ chữ thường, không gạch: ô tự viết hoa và chia nhóm như trên thẻ.
  await input.fill(code.toLowerCase());
  await expect(input).toHaveValue(grouped);
  await page.getByRole('button', { name: 'Vào học ngay' }).click();
  await expect(page).toHaveURL(`http://${center.slug}.app.localhost:3000/activate?code=${grouped}`);
});

test('ô Pass Code: Backspace qua dấu gạch xoá được ký tự, dán mã có khoảng trắng không bị cắt', async ({ page }) => {
  await page.goto('/');
  const input = page.getByLabel(/^Pass Code/);
  await input.click();
  await input.pressSequentially('abcde');
  await expect(input).toHaveValue('ABCD-E');
  await input.press('Backspace');
  await expect(input).toHaveValue('ABCD');
  await input.press('Backspace');
  await expect(input).toHaveValue('ABC');
  // Sửa giữa chuỗi: con trỏ ở lại chỗ sửa, không nhảy về cuối.
  await input.fill('ABCD-EXGH');
  await input.evaluate((el: HTMLInputElement) => el.setSelectionRange(7, 7));
  await input.press('Backspace');
  await input.pressSequentially('F');
  await expect(input).toHaveValue('ABCD-EFGH');
  // Dán 25 ký tự (có gạch và khoảng trắng): không cắt cụt trước khi lọc.
  await input.fill('ABCD - EFGH - JKLM - NPQR');
  await expect(input).toHaveValue('ABCD-EFGH-JKLM-NPQR');
});

test('trang chủ và danh bạ có canonical, Open Graph và JSON-LD', async ({ page }) => {
  await page.goto('/');
  await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', /^https:\/\/[^/]+\/?$/);
  await expect(page.locator('meta[property="og:image"]')).toHaveAttribute('content', /\/site\/og\.jpg$/);
  expect((await page.locator('script[type="application/ld+json"]').allInnerTexts()).join(' ')).toContain('"@type":"Organization"');

  // Bộ lọc không đổi canonical: mọi biến thể của danh bạ cùng một trang với /parents.
  await page.goto('/parents?q=abc&page=2');
  await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', /\/parents$/);
  expect(await page.locator('script[type="application/ld+json"]').innerText()).toContain('"@type":"ItemList"');
});

test('khu vực đang lọc không có trong gợi ý vẫn hiện ở ô chọn, không bị bỏ khi gửi lại form', async ({ page }) => {
  await page.goto(`/parents?region=${encodeURIComponent('Vũng Tàu')}`);
  await expect(page.getByLabel('Khu vực')).toHaveValue('Vũng Tàu');
});

test('chủ trung tâm bật danh bạ thì phụ huynh tìm thấy và vào được app trung tâm; tắt thì ẩn', async ({ page, isMobile }) => {
  const center = await ownerOfNewCenter(page);

  // Mặc định ẩn.
  await page.goto(`/parents?q=${center.slug}`);
  await expect(page.getByText('Không có trung tâm nào khớp bộ lọc này.')).toBeVisible();

  await page.goto(adminUrl(center.slug));
  await openNav(page, isMobile, 'Danh bạ');
  await page.getByLabel('Hiện trung tâm trên danh bạ').check();
  // Bật mà chưa điền thì chưa lưu được.
  await expect(page.getByRole('button', { name: 'Lưu thay đổi' })).toBeDisabled();
  await page.getByLabel('Giới thiệu ngắn').fill('Tiếng Anh cho bé từ 5 đến 12 tuổi.');
  await page.getByLabel('Khu vực').fill(`Khu ${center.slug}`);
  await page.getByLabel('Môn học').fill('Tiếng Anh, Cambridge');
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu.')).toBeVisible();

  // Phụ huynh: tìm theo tên, lọc khu vực và môn, bấm thẻ sang app của trung tâm.
  await page.goto('/parents');
  await page.getByLabel('Tìm theo tên trung tâm').fill(center.slug);
  await page.getByLabel('Khu vực').selectOption(`Khu ${center.slug}`);
  await page.getByRole('button', { name: 'Tìm' }).click();
  await expect(page.getByRole('heading', { name: '1 trung tâm' })).toBeVisible();
  await page.getByRole('navigation', { name: 'Lọc theo môn học' }).getByRole('link', { name: 'Cambridge', exact: true }).click();
  const card = page.getByRole('link', { name: new RegExp(center.name) });
  await expect(card).toContainText('Tiếng Anh cho bé từ 5 đến 12 tuổi.');
  await expect(card).toHaveAttribute('href', `http://${center.slug}.app.localhost:3000/`);
  await card.click();
  await expect(page).toHaveURL(`http://${center.slug}.app.localhost:3000/`);

  // Tắt: nội dung còn giữ, thẻ biến mất khỏi danh bạ.
  await page.goto(adminUrl(center.slug, '/directory'));
  await page.getByLabel('Hiện trung tâm trên danh bạ').uncheck();
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu.')).toBeVisible();
  await page.goto(`/parents?q=${center.slug}`);
  await expect(page.getByText('Không có trung tâm nào khớp bộ lọc này.')).toBeVisible();
});
