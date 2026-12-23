import { expect, test, type Page } from '@playwright/test';
import { grantCredits, resetRateLimits } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Trung tâm lên danh bạ, một khoá thể thao chỉ bán ở Việt Nam đã xuất bản và đang bán. Soạn qua API cho nhanh: các màn soạn có e2e riêng. */
async function sellCourse(page: Page, title: string): Promise<void> {
  const origin = new URL(page.url()).origin;
  const send = async (method: 'post' | 'put', path: string, data: unknown) => {
    const res = await page.request[method](`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  await send('put', '/directory', { listed: true, description: 'Lớp thể thao cho bé.', subjects: ['Thể thao'] });
  const course = await send('post', '/courses', { title, subject: 'SPORTS', countries: { all: false, countries: ['VN'] } });
  let tree = await send('post', `/courses/${course.id}/modules`, { title: 'Unit 1' });
  tree = await send('post', `/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Warm up', kind: 'STANDARD' });
  await send('post', `/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
    type: 'CONTENT',
    title: 'Stretching',
    content: { blocks: [{ type: 'TEXT', markdown: 'Stretch for five minutes.' }] },
  });
  await send('post', `/courses/${course.id}/publish`, {});
  // Trang mua cần một cách trả tiền, không thì cửa hàng đóng ở mọi nước.
  await send('put', '/payment-accounts/bank', { bankCode: 'VCB', accountNumber: '0123456789', accountName: 'TRUNG TAM E2E' });
  await send('post', '/shop/products', { sku: 'SPORT-3', kind: 'SINGLE', name: 'Gói thể thao', durationMonths: 3, priceVnd: 299000, active: true, sortOrder: 0, courseIds: [course.id], aiBuddyIncluded: false });
}

test('phụ huynh đi từ phân hệ tới khoá, thấy trung tâm dạy ở trang khoá; nước không bán thì không thấy và không mua được', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 5);
  const title = unique('Bong da thieu nhi');
  await sellCourse(page, title);

  const context = await browser.newContext({ locale: 'vi-VN' });
  const parent = await context.newPage();
  const found = `/parents/category/sports?q=${encodeURIComponent(title)}`;
  // Danh mục khoá ở api nhớ 60 giây: khoá vừa mở bán có thể chưa thấy ngay.
  await expect(async () => {
    await parent.goto(`http://app.localhost:3000${found}`);
    await expect(parent.getByRole('link', { name: new RegExp(title) })).toBeVisible({ timeout: 2_000 });
  }).toPass({ timeout: 90_000, intervals: [5_000] });

  await parent.goto('http://app.localhost:3000/parents');
  await parent.getByRole('navigation', { name: 'Phân hệ' }).getByRole('link', { name: /Gym & Thể thao/ }).click();
  await expect(parent).toHaveURL(/\/parents\/category\/sports$/);
  await expect(parent.getByRole('heading', { level: 1, name: 'Gym & Thể thao' })).toBeVisible();
  // Link chia sẻ có nước thì link khoá mang theo (nước đó không được nhớ ở cookie).
  await parent.goto(`http://app.localhost:3000${found}&country=VN`);
  await expect(parent.getByRole('link', { name: new RegExp(title) })).toHaveAttribute('href', /\?country=VN$/);
  await parent.goto(`http://app.localhost:3000${found}`);
  // Danh sách chỉ có khoá: tên trung tâm không hiện ở đây.
  await expect(parent.getByRole('main')).not.toContainText(center.name);
  expect(await parent.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBe(0);
  await parent.getByRole('link', { name: new RegExp(title) }).click();

  await expect(parent.getByRole('heading', { level: 1, name: title })).toBeVisible();
  const coursePath = new URL(parent.url()).pathname;
  await expect(parent.getByRole('link', { name: /Trung tâm dạy/ })).toHaveAttribute('href', `/parents/${center.slug}`);
  await expect(parent.getByText('Bán ở: Việt Nam')).toBeVisible();
  await expect(parent.getByRole('link', { name: /^Đăng ký/ }).first()).toHaveAttribute('href', `http://${center.slug}.app.localhost:3000/buy?country=VN`);
  expect(await parent.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBe(0);

  // Đổi sang nước không bán: báo chưa có, không còn giá, nút mua hay form tư vấn.
  await parent.getByLabel('Nước của bạn').selectOption('SG');
  await expect(parent.getByText('Khoá này chưa có ở Singapore')).toBeVisible();
  await expect(parent.getByRole('link', { name: /^Đăng ký/ })).toHaveCount(0);
  await expect(parent.getByRole('main')).not.toContainText('299.000');
  await parent.goto(`http://app.localhost:3000${found}`);
  await expect(parent.getByRole('link', { name: new RegExp(title) })).toHaveCount(0);
  await parent.goto(`http://app.localhost:3000${coursePath}`);
  await expect(parent.getByText('Khoá này chưa có ở Singapore')).toBeVisible();

  // Trang mua của trung tâm: nước không bán thì không có gói, đổi về Việt Nam thì có.
  await parent.goto(`http://${center.slug}.app.localhost:3000/buy?country=SG`);
  await expect(parent.getByLabel('Bạn ở nước nào')).toHaveValue('SG');
  await expect(parent.getByText('Gói thể thao')).toHaveCount(0);
  await parent.getByLabel('Bạn ở nước nào').selectOption('VN');
  await expect(parent.getByText('Gói thể thao').first()).toBeVisible();
  await context.close();
});

test('phân hệ chưa có khoá ghi "sắp có", phân hệ lạ là trang không tìm thấy', async ({ page }) => {
  await page.goto('/parents/category/business?country=IS');
  await expect(page.getByRole('heading', { name: 'Phân hệ Kinh doanh sắp có khoá' })).toBeVisible();
  await expect(page.getByLabel('Nước của bạn')).toHaveValue('IS');
  await page.goto('/parents/category/abc');
  await expect(page.getByText('This page could not be found')).toBeVisible();
});

test('nước của khách: theo trình duyệt, link chia sẻ đổi được mà không bị nhớ, chọn ở ô thì nhớ', async ({ page }) => {
  await page.goto('/parents');
  const country = page.getByLabel('Nước của bạn');
  await expect(country).toHaveValue('VN');
  await page.goto('/parents?country=sg');
  await expect(country).toHaveValue('SG');
  await page.goto('/parents');
  await expect(country).toHaveValue('VN');
  await country.selectOption('JP');
  await expect(page).toHaveURL(/country=JP/);
  await page.goto('/parents');
  await expect(country).toHaveValue('JP');
});
