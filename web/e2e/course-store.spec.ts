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
  // "Mua ngay" ở thẻ: sang thẳng trang mua của trung tâm, mang theo khoá vừa bấm và nước đang xem.
  const buyNow = parent.getByRole('link', { name: 'Mua ngay' });
  const buyVn = new RegExp(`^http://${center.slug}\\.app\\.localhost:3000/buy\\?course=[0-9a-f-]{36}&country=VN$`);
  await expect(buyNow).toHaveAttribute('href', buyVn);
  await expect(buyNow).toHaveAccessibleDescription(title);
  await buyNow.click();
  await expect(parent).toHaveURL(buyVn);
  await expect(parent.getByRole('radio', { name: /Gói thể thao/ })).toBeChecked();
  await parent.goto(`http://app.localhost:3000${found}`);
  // Danh sách chỉ có khoá: tên trung tâm không hiện ở đây.
  await expect(parent.getByRole('main')).not.toContainText(center.name);
  expect(await parent.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBe(0);
  await parent.getByRole('link', { name: new RegExp(title) }).click();

  await expect(parent.getByRole('heading', { level: 1, name: title })).toBeVisible();
  const coursePath = new URL(parent.url()).pathname;
  await expect(parent.getByRole('link', { name: /Trung tâm dạy/ })).toHaveAttribute('href', `/parents/${center.slug}`);
  await expect(parent.getByText('Bán ở: Việt Nam')).toBeVisible();
  await expect(parent.getByRole('link', { name: /^Đăng ký/ }).first()).toHaveAttribute('href', new RegExp(`^http://${center.slug}\\.app\\.localhost:3000/buy\\?course=[0-9a-f-]{36}&product=[0-9a-f-]{36}&country=VN$`));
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

test('khoá bán mọi nước nhưng Combo chỉ bán ở Việt Nam: đổi được nước ở trang khoá, nước đã chọn đi theo sang trang mua', async ({ page, browser }) => {
  test.setTimeout(240_000);
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 5);
  const origin = new URL(page.url()).origin;
  const send = async (method: 'post' | 'put', path: string, data: unknown) => {
    const res = await page.request[method](`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const publish = async (title: string, countries: { all: boolean; countries: string[] }): Promise<string> => {
    const course = await send('post', '/courses', { title, subject: 'SPORTS', countries });
    let tree = await send('post', `/courses/${course.id}/modules`, { title: 'Unit 1' });
    tree = await send('post', `/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Warm up', kind: 'STANDARD' });
    await send('post', `/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, { type: 'CONTENT', title: 'Stretching', content: { blocks: [{ type: 'TEXT', markdown: 'Stretch.' }] } });
    await send('post', `/courses/${course.id}/publish`, {});
    return course.id;
  };
  await send('put', '/directory', { listed: true, description: 'Lớp thể thao cho bé.', subjects: ['Thể thao'] });
  await send('put', '/payment-accounts/bank', { bankCode: 'VCB', accountNumber: '0123456789', accountName: 'TRUNG TAM E2E' });
  const title = unique('Cau long');
  const everywhere = await publish(title, { all: true, countries: [] });
  const vietnam = await publish(unique('Boi loi'), { all: false, countries: ['VN'] });
  const product = { durationMonths: 3, active: true, sortOrder: 0, aiBuddyIncluded: false };
  const single = await send('post', '/shop/products', { ...product, sortOrder: 1, sku: 'ONE-3', kind: 'SINGLE', name: 'Gói lẻ', priceVnd: 299000, priceUsdCents: 3600, courseIds: [everywhere] });
  await send('post', '/shop/products', { ...product, sku: 'COMBO-3', kind: 'COMBO', name: 'Gói đôi', priceVnd: 477000, courseIds: [everywhere, vietnam] });

  const trialOnly = await publish(unique('Hoc thu'), { all: true, countries: [] });
  await send('post', '/shop/products', { ...product, durationMonths: 1, sortOrder: 2, sku: 'TRIAL-1', kind: 'TRIAL', name: 'Gói học thử', priceVnd: 0, courseIds: [trialOnly] });

  const context = await browser.newContext({ locale: 'vi-VN' });
  const parent = await context.newPage();
  await expect(async () => {
    await parent.goto(`http://app.localhost:3000/parents/${center.slug}?country=SG`);
    await expect(parent.getByLabel('Nước của bạn')).toHaveValue('SG', { timeout: 2_000 });
  }).toPass({ timeout: 90_000, intervals: [5_000] });
  const buy = (country: string) => `http://${center.slug}.app.localhost:3000/buy?country=${country}`;
  await expect(parent.locator(`a[href="${buy('SG')}"]`)).toHaveCount(1);
  await parent.getByLabel('Nước của bạn').selectOption('JP');
  await expect(parent.locator(`a[href="${buy('JP')}"]`)).toHaveCount(1);

  // Ở trang khoá, Combo bị ẩn theo nước đang chọn: phải có ô đổi nước dù chính khoá bán mọi nơi.
  await parent.locator('#khoa-hoc').getByRole('link').filter({ hasText: title }).first().click();
  await expect(parent.getByRole('heading', { level: 1, name: title })).toBeVisible();
  await expect(parent.getByLabel('Nước của bạn')).toHaveValue('JP');
  await expect(parent.getByText(/^Bán ở:/)).toHaveCount(0);
  await expect(parent.getByRole('main')).not.toContainText('477.000');
  // Trung tâm chưa có cổng thu USD: khách ngoài Việt Nam thấy VND, đúng loại tiền trả được ở trang mua.
  await expect(parent.getByRole('main')).toContainText('299.000');
  await expect(parent.getByRole('main')).not.toContainText('$36');
  // Nối PayPal rồi thì thấy USD, không thấy VND; đổi về Việt Nam thì ngược lại.
  await send('put', '/payment-accounts/gateways/paypal', { clientId: 'AStorePaypalClientIdForE2e000001', clientSecret: 'store-paypal-client-secret-e2e' });
  await parent.reload();
  await expect(parent.getByRole('main')).toContainText('$36');
  await expect(parent.getByRole('main')).not.toContainText('299.000');
  await parent.getByLabel('Nước của bạn').selectOption('VN');
  await expect(parent.getByRole('main')).not.toContainText('$36');
  await expect(parent.getByRole('main')).toContainText('477.000');
  await expect(parent.getByRole('link', { name: /^Đăng ký/ }).first()).toHaveAttribute('href', buy('VN').replace('?', `?course=${everywhere}&product=${single.id}&`));
  expect(await parent.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBe(0);

  // Trang mua chọn sẵn gói rẻ nhất có khoá vừa bấm, dù Combo đứng đầu danh sách; khoá chỉ có trong Combo thì chọn Combo; không có `course` thì gói đầu.
  await parent.goto(`${buy('VN')}&course=${everywhere}`);
  await expect(parent.getByRole('radio', { name: /Gói lẻ/ })).toBeChecked();
  await parent.goto(`${buy('VN')}&course=${vietnam}`);
  await expect(parent.getByRole('radio', { name: /Gói đôi/ })).toBeChecked();
  await parent.goto(buy('VN'));
  await expect(parent.getByRole('radio', { name: /Gói đôi/ })).toBeChecked();
  // Khoá vừa bấm không bán ở nước đang chọn: không chọn hộ gói của khoá khác, không có nút trả tiền tới khi phụ huynh tự chọn.
  await parent.goto(`${buy('SG')}&course=${vietnam}`);
  await expect(parent.getByText('Khoá bạn vừa chọn hiện không bán ở đây.')).toBeVisible();
  await expect(parent.getByRole('radio', { name: /Gói lẻ/ })).not.toBeChecked();
  await expect(parent.getByRole('button', { name: /^(Trả tiền|Chuyển khoản)/ })).toHaveCount(0);
  await parent.getByRole('radio', { name: /Gói lẻ/ }).check();
  await expect(parent.getByRole('complementary')).toContainText('$36');
  await expect(parent.getByText('Khoá bạn vừa chọn hiện không bán ở đây.')).toHaveCount(0);

  // Khách ngoài Việt Nam được chọn sẵn PayPal và thấy USD ở cả danh sách gói lẫn tổng tiền; chọn chuyển khoản thì cả hai về VND.
  await parent.goto(`${buy('SG')}&course=${everywhere}`);
  await expect(parent.getByRole('radio', { name: /PayPal/ })).toBeChecked();
  await expect(parent.locator('label').filter({ hasText: 'Gói lẻ' })).toContainText('$36');
  await expect(parent.getByRole('complementary')).toContainText('$36');
  await expect(parent.getByRole('main')).not.toContainText('299.000');
  await parent.getByRole('radio', { name: /Chuyển khoản/ }).check();
  await expect(parent.locator('label').filter({ hasText: 'Gói lẻ' })).toContainText('299.000');
  await expect(parent.getByRole('complementary')).toContainText('299.000');
  await parent.goto(`${buy('VN')}&course=${everywhere}`);
  await expect(parent.getByRole('radio', { name: /Chuyển khoản/ })).toBeChecked();
  await expect(parent.getByRole('complementary')).toContainText('299.000');
  // Nước đoán sai (link người khác gửi) thì đổi được ngay ở trang mua, dù gói không giới hạn nước.
  await parent.goto(`${buy('SG')}&course=${everywhere}`);
  await parent.getByLabel('Bạn ở nước nào').selectOption('VN');
  await expect(parent.getByRole('complementary')).toContainText('299.000');

  // Khoá chỉ mở học thử: chỉ tới phần học thử, không báo là không bán và không chọn hộ gói của khoá khác.
  await parent.goto(`${buy('VN')}&course=${trialOnly}`);
  await expect(parent.getByText('Khoá bạn vừa chọn đang có học thử miễn phí')).toBeVisible();
  await expect(parent.getByText('Khoá bạn vừa chọn hiện không bán ở đây.')).toHaveCount(0);
  await expect(parent.getByRole('radio', { name: /Gói lẻ/ })).not.toBeChecked();
  // Trung tâm chỉ có cổng USD: khách ở Việt Nam cũng thấy đúng số tiền sẽ trả, và gói được chọn sẵn là gói trả được.
  await parent.route('**/api/public/shop/payment-methods', (route) => route.fulfill({ json: ['PAYPAL'] }));
  await parent.goto(`${buy('VN')}&course=${everywhere}`);
  await expect(parent.locator('label').filter({ hasText: 'Gói lẻ' })).toContainText('$36');
  await expect(parent.getByRole('complementary')).toContainText('$36');
  await parent.unroute('**/api/public/shop/payment-methods');

  // Thẻ khoá ở trang tìm khoá cũng theo nước.
  const card = (country: string) => `http://app.localhost:3000/parents/category/sports?q=${encodeURIComponent(title)}&country=${country}`;
  await expect(async () => {
    await parent.goto(card('SG'));
    await expect(parent.getByRole('main')).toContainText('$36', { timeout: 2_000 });
  }).toPass({ timeout: 90_000, intervals: [5_000] });
  await expect(parent.getByRole('main')).not.toContainText('299.000');
  await parent.goto(card('VN'));
  await expect(parent.getByRole('main')).toContainText('299.000');
  await context.close();

  // Máy tiếng Anh ở Việt Nam: server đoán là Mỹ, trang khoá đoán lại theo múi giờ và về VND.
  const english = await browser.newContext({ locale: 'en-US', timezoneId: 'Asia/Ho_Chi_Minh' });
  const visitor = await english.newPage();
  await visitor.goto(`http://app.localhost:3000/parents/${center.slug}/courses/${everywhere}`);
  await expect(visitor.locator('select[name="country"]')).toHaveValue('VN');
  await expect(visitor.getByRole('main')).not.toContainText('$36');
  await english.close();

  // Khách toàn cầu (L6): `?lang=` thắng ngôn ngữ máy, khoá không dạy bằng tiếng đang xem thì nói trước nút mua, ngoài Việt Nam không có Zalo và không hỏi tên con.
  const abroad = await browser.newContext({ locale: 'vi-VN' });
  const french = await abroad.newPage();
  await french.goto(`http://app.localhost:3000/parents/${center.slug}/courses/${everywhere}?lang=fr&country=FR`);
  await expect(french.locator('html')).toHaveAttribute('lang', 'fr');
  await expect(french.getByRole('note')).toContainText('anglais');
  await expect(french.locator('link[rel="canonical"]')).toHaveAttribute('href', /\?lang=fr$/);
  await expect(french.locator('a[href*="zalo"]:visible').filter({ hasText: /Zalo/ })).toHaveCount(0);
  const form = french.locator('#tu-van form');
  await expect(form.locator('input[name="childName"]')).toHaveCount(0);
  // Thiếu cả email và số điện thoại: lỗi ở cả hai ô, con trỏ về ô sai đầu tiên.
  await form.getByRole('button').click();
  await expect(form.locator('input[name="parentName"]')).toBeFocused();
  await expect(form.locator('input[name="email"]')).toHaveAttribute('aria-invalid', 'true');
  await expect(form.locator('input[name="phone"]')).toHaveAttribute('aria-invalid', 'true');
  // Chỉ có email là gửi được.
  await form.locator('input[name="parentName"]').fill('Marie Dupont');
  await form.locator('input[name="email"]').fill('marie.dupont@example.com');
  await form.locator('input[name="childAge"]').fill('8');
  const sent = french.waitForResponse((res) => res.url().endsWith(`/centers/${center.slug}/inquiries`));
  await form.getByRole('button').click();
  expect((await sent).status()).toBe(204);
  await expect(french.locator('#tu-van').getByRole('status')).toBeFocused();
  await abroad.close();
});

test('phân hệ chưa có khoá ghi "sắp có", phân hệ lạ là trang không tìm thấy', async ({ page }) => {
  await page.goto('/parents/category/business?country=IS');
  await expect(page.getByRole('heading', { name: 'Phân hệ Kinh doanh sắp có khoá' })).toBeVisible();
  await expect(page.getByLabel('Nước của bạn')).toHaveValue('IS');
  await page.goto('/parents/category/abc');
  await expect(page.getByRole('heading', { name: 'Không tìm thấy trang này' })).toBeVisible();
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
