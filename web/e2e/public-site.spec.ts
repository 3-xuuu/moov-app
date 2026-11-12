import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name }).click();
}

test('trang chủ có hai lối vào: phụ huynh sang danh bạ, trung tâm xuống khối đăng ký', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { level: 1, name: 'Một mã thẻ. Mở cả thế giới học tập.' })).toBeVisible();
  await expect(page.getByRole('main').getByRole('link', { name: 'Tôi là trung tâm' })).toHaveAttribute('href', '#trung-tam');
  await expect(page.getByRole('main').getByRole('link', { name: 'Đăng ký trung tâm' }).first()).toHaveAttribute('href', '/register');
  // Câu hỏi thường gặp mở được bằng thẻ details, không cần JavaScript.
  await page.getByText('Một tài khoản học được trên mấy máy?').click();
  await expect(page.getByText('Tối đa 2 thiết bị, mỗi lúc một máy học.')).toBeVisible();

  await page.getByRole('main').getByRole('link', { name: 'Xem các trung tâm' }).click();
  await expect(page).toHaveURL(/\/parents$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Trung tâm đang học bằng Moov App' })).toBeVisible();
  // Khu phụ huynh không mời đăng ký hay đăng nhập nhân sự ở thanh trên.
  await expect(page.getByRole('banner').getByRole('link', { name: 'Đăng nhập' })).toHaveCount(0);

  await page.getByRole('banner').getByRole('link', { name: 'Dành cho trung tâm' }).click();
  await expect(page).toHaveURL(/app\.localhost:3000\/#trung-tam$/);
  await expect(page.getByRole('heading', { name: 'Chuyển đổi số trung tâm trong 24 giờ' })).toBeInViewport();
});

test('trang chủ và danh bạ có canonical, Open Graph và JSON-LD', async ({ page }) => {
  await page.goto('/');
  await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', /^https:\/\/[^/]+\/?$/);
  await expect(page.locator('meta[property="og:image"]')).toHaveAttribute('content', /\/site\/og\.jpg$/);
  expect(await page.locator('script[type="application/ld+json"]').innerText()).toContain('"@type":"Organization"');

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
