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

test('trang chủ chỉ dành cho phụ huynh và học sinh; trung tâm vào bằng link ở chân trang', async ({ page, isMobile }) => {
  await page.goto('/');
  // Điện thoại dùng tiêu đề ngắn của frame V0-08 ("thế giới học.").
  await expect(page.getByRole('heading', { level: 1, name: /^Một mã thẻ\. Mở cả thế giới học/ })).toBeVisible();
  await expect(page.getByLabel(/^Pass Code/)).toBeVisible();
  // Tách hai khu (plan mục "Web công khai"): khu gia đình không có Studio, đăng ký trung tâm, credit hay bảng giá.
  for (const href of ['/login', '/register', '/educators/pricing']) {
    await expect(page.locator(`header a[href="${href}"], main a[href="${href}"]`)).toHaveCount(0);
  }
  await expect(page.getByRole('main')).not.toContainText(/credit/i);
  // Câu hỏi thường gặp mở được bằng thẻ details, không cần JavaScript.
  await page.getByText('Một tài khoản học được trên mấy máy?').click();
  await expect(page.getByText(/^Tối đa 2 thiết bị, mỗi lúc một máy học\./)).toBeVisible();

  await page.getByRole('main').getByRole('link', { name: 'Xem các trung tâm dùng Moov App' }).click();
  await expect(page).toHaveURL(/\/parents$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Khám phá trung tâm' })).toBeVisible();

  // Kênh liên hệ của Moov ở chân trang (site/contact.ts).
  const footer = page.getByRole('contentinfo');
  await expect(footer.getByRole('link', { name: 'contact@moovpark.com' })).toHaveAttribute('href', 'mailto:contact@moovpark.com');
  await expect(footer.getByRole('link', { name: 'Moov trên Zalo' })).toHaveAttribute('href', 'https://zalo.me/2379765010781665224');
  await footer.getByRole('link', { name: 'Dành cho trung tâm' }).click();
  await expect(page).toHaveURL(/app\.localhost:3000\/educators$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Chuyển đổi số trung tâm trong 24 giờ' })).toBeVisible();
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await expect(page.getByRole('banner').getByRole('link', { name: 'Đăng ký trung tâm' })).toHaveAttribute('href', '/register');
});

const SITE_PAGES = [
  { from: '/', link: 'Tìm trung tâm', path: '/parents', h1: 'Khám phá trung tâm' },
  { from: '/', link: 'Thế giới học', path: '/worlds', h1: 'Mỗi khoá học là một thế giới' },
  { from: '/', link: 'Bắt đầu học', path: '/start', h1: 'Bắt đầu học trong 3 bước' },
  { from: '/educators', link: 'Tính năng', path: '/educators/features', h1: 'Mọi thứ để mở app học' },
  { from: '/educators', link: 'Bảng giá', path: '/educators/pricing', h1: 'Trả theo số mã, không phí tháng' },
] as const;

for (const item of SITE_PAGES) {
  test(`${item.path} là trang riêng: có tiêu đề, canonical, mục menu đang chọn`, async ({ page, isMobile }) => {
    await page.goto(item.from);
    await openHeaderLink(page, isMobile, item.link);
    await expect(page).toHaveURL(new RegExp(`${item.path}$`));
    await expect(page.getByRole('heading', { level: 1, name: item.h1 })).toBeVisible();
    if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
    await expect(page.getByRole('banner').getByRole('link', { name: item.link })).toHaveAttribute('aria-current', 'page');
    // Canonical kiểm tra ở lần tải mới (HTML do server trả, thứ công cụ tìm kiếm đọc).
    await page.goto(item.path);
    await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', new RegExp(`${item.path}$`));
  });
}

test('đường dẫn cũ /pricing chuyển hẳn (308) sang /educators/pricing', async ({ page }) => {
  const response = await page.request.get('/pricing', { maxRedirects: 0 });
  expect(response.status()).toBe(308);
  expect(response.headers()['location']).toMatch(/^http:\/\/app\.localhost:3000\/educators\/pricing$/);
});

test('trang chủ và /educators có dữ liệu FAQPage riêng của từng khu', async ({ page }) => {
  await page.goto('/');
  const home = (await page.locator('script[type="application/ld+json"]').allInnerTexts()).join(' ');
  expect(home).toContain('"@type":"FAQPage"');
  expect(home).toContain('Mua mã thẻ ở đâu');
  await page.goto('/educators');
  const educators = (await page.locator('script[type="application/ld+json"]').allInnerTexts()).join(' ');
  expect(educators).toContain('Tạo dư mã thì có lấy lại credit không?');
});

test('thế giới học: chọn một thế giới xem bản đồ và ba chặng; thế giới không có là 404', async ({ page }) => {
  await page.goto('/worlds');
  await page.getByRole('main').getByRole('link', { name: /Vườn Trên Mây/ }).first().click();
  await expect(page).toHaveURL(/\/worlds\/sky$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Vườn Trên Mây' })).toBeVisible();
  await expect(page.getByRole('img', { name: 'Bản đồ Vườn Trên Mây với các chặng học' })).toBeVisible();
  await expect(page.getByRole('heading', { level: 3, name: /^Chặng \d: / })).toHaveCount(3);
  await page.getByRole('link', { name: /Thế giới sau Rừng Phiêu Lưu/ }).click();
  await expect(page).toHaveURL(/\/worlds\/jungle$/);

  await page.goto('/worlds/abc');
  await expect(page.getByText('This page could not be found')).toBeVisible();
  // Trang trả 200 kèm noindex (loading.tsx đã bắt đầu stream nên không đổi được mã trạng thái); công cụ tìm kiếm vẫn bỏ qua.
  await expect(page.locator('meta[name="robots"][content*="noindex"]').first()).toBeAttached();
});

test('dạng bài ở /worlds: chọn bằng chạm hoặc mũi tên, hình minh hoạ đổi theo', async ({ page }) => {
  await page.goto('/worlds');
  const tabs = page.getByRole('tablist', { name: 'Dạng bài' });
  await expect(tabs.getByRole('tab', { name: 'Trắc nghiệm' })).toHaveAttribute('aria-selected', 'true');
  // Bài trắc nghiệm mẫu chọn được: sai thì mời thử lại, đúng thì "Chính xác!".
  await page.getByRole('button', { name: /Crystal lab/ }).click();
  await expect(page.getByText('Chưa đúng, em thử lại nhé')).toBeVisible();
  await page.getByRole('button', { name: /Market street/ }).click();
  await expect(page.getByText('Chính xác!')).toBeVisible();
  await tabs.getByRole('tab', { name: 'Nối cặp' }).click();
  await expect(page.getByRole('tabpanel').getByRole('heading', { name: 'Nối cặp' })).toBeVisible();
  await page.keyboard.press('ArrowRight');
  await expect(tabs.getByRole('tab', { name: 'Sắp xếp' })).toBeFocused();
  await expect(page.getByRole('tabpanel').getByRole('heading', { name: 'Sắp xếp' })).toBeVisible();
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

test('ô Pass Code: gõ bằng bộ gõ có soạn chữ (Telex, bàn phím điện thoại) không bị nuốt hay lặp ký tự', async ({ page }) => {
  await page.goto('/');
  const input = page.getByLabel(/^Pass Code/);
  await input.click();
  // Bộ gõ giữ chữ ở trạng thái "đang soạn" (gạch chân) rồi chốt cả cụm. Trước khi sửa, ô viết hoa và chèn gạch giữa chừng
  // nên bộ gõ mất trạng thái: soạn "abcdefgh" ra "AABA-BCAB-CDAB-CDEA".
  const cdp = await page.context().newCDPSession(page);
  for (const word of ['abcdefgh', 'jkmn']) {
    let text = '';
    for (const char of word) {
      text += char;
      await cdp.send('Input.imeSetComposition', { text, selectionStart: text.length, selectionEnd: text.length });
    }
    await cdp.send('Input.insertText', { text });
  }
  await expect(input).toHaveValue('ABCD-EFGH-JKMN');
  await input.pressSequentially('pqrstu');
  await expect(input).toHaveValue('ABCD-EFGH-JKMN-PQRS');
});

test('chân trang có Điều khoản, Chính sách bảo mật, Liên hệ; trang dùng chung giữ khu của người đi vào', async ({ page, isMobile }) => {
  await page.goto('/educators');
  const footer = page.getByRole('contentinfo');
  // Khu trung tâm: ba link pháp lý thay Tổng quan, Tính năng, Bảng giá, Đăng ký trung tâm (đã có ở thanh trên).
  for (const name of ['Tổng quan', 'Tính năng', 'Bảng giá', 'Đăng ký trung tâm']) await expect(footer.getByRole('link', { name, exact: true })).toHaveCount(0);
  await footer.getByRole('link', { name: 'Điều khoản' }).click();
  await expect(page).toHaveURL(/\/terms\?from=educators$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Điều khoản sử dụng' })).toBeVisible();
  await expect(page.getByText('Bản nháp, đang chờ rà soát pháp lý')).toBeVisible();
  await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', /\/terms$/);
  // Vào từ khu trung tâm thì thanh trên vẫn là của khu trung tâm.
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await expect(page.getByRole('banner').getByRole('link', { name: 'Đăng ký trung tâm' })).toBeVisible();

  await page.goto('/');
  const family = page.getByRole('contentinfo');
  await family.getByRole('link', { name: 'Chính sách bảo mật' }).click();
  await expect(page).toHaveURL(/\/privacy$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Chính sách bảo mật' })).toBeVisible();
  await expect(page.getByRole('banner').getByRole('link', { name: 'Đăng ký trung tâm' })).toHaveCount(0);

  await page.getByRole('contentinfo').getByRole('link', { name: 'Liên hệ' }).click();
  await expect(page).toHaveURL(/\/contact$/);
  await expect(page.getByRole('main').getByRole('link', { name: /Zalo/ })).toHaveAttribute('href', 'https://zalo.me/2379765010781665224');
  await expect(page.getByRole('main').getByRole('link', { name: 'contact@moovpark.com' })).toHaveAttribute('href', 'mailto:contact@moovpark.com');
});

test('favicon của Moov có ở mọi trang công khai và tải được', async ({ page, request }) => {
  await page.goto('/');
  await expect(page.locator('link[rel="icon"][href="/favicon.ico"]')).toHaveCount(1);
  await expect(page.locator('link[rel="apple-touch-icon"]')).toHaveAttribute('href', '/apple-touch-icon.png');
  for (const path of ['/favicon.ico', '/icon-32.png', '/apple-touch-icon.png']) expect((await request.get(path)).ok()).toBeTruthy();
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

test('quốc gia đang lọc chưa có trung tâm nào vẫn hiện ở ô chọn, không bị bỏ khi gửi lại form', async ({ page }) => {
  await page.goto('/parents?country=is');
  const country = page.getByLabel('Quốc gia');
  await expect(country).toHaveValue('IS');
  await expect(country.locator('option:checked')).toHaveText('Iceland');
  // Không phải mã nước thì coi như không lọc: trang khám phá, không báo lỗi.
  await page.goto('/parents?country=HCMC');
  await expect(country).toHaveValue('');
  // Môn cũng vậy: chip của môn đang lọc phải hiện là đang chọn, không phải "Tất cả môn".
  await page.goto(`/parents?subject=${encodeURIComponent('Đàn tranh')}`);
  const chips = page.getByRole('navigation', { name: 'Lọc theo môn học' });
  await expect(chips.getByRole('link', { name: 'Đàn tranh' })).toHaveAttribute('aria-current', 'true');
  await expect(chips.getByRole('link', { name: 'Tất cả môn' })).not.toHaveAttribute('aria-current', 'true');
});

test('chủ trung tâm bật danh bạ thì phụ huynh tìm thấy và vào được app trung tâm; tắt thì ẩn', async ({ page, isMobile }) => {
  const center = await ownerOfNewCenter(page);

  // Mặc định ẩn.
  await page.goto(`/parents?q=${encodeURIComponent(center.name)}`);
  await expect(page.getByText('Không có trung tâm nào khớp bộ lọc này.')).toBeVisible();

  await page.goto(adminUrl(center.slug));
  await openNav(page, isMobile, 'Danh bạ');
  await page.getByLabel('Hiện trung tâm trên danh bạ').check();
  // Bật mà chưa điền thì chưa lưu được.
  await expect(page.getByRole('button', { name: 'Lưu thay đổi' })).toBeDisabled();
  await page.getByLabel('Giới thiệu ngắn').fill('Tiếng Anh cho bé từ 5 đến 12 tuổi.');
  // Quốc gia lấy từ lúc đăng ký, không gõ ở đây.
  await expect(page.getByText('Việt Nam').first()).toBeVisible();
  await expect(page.getByLabel('Khu vực')).toHaveCount(0);
  await page.getByLabel('Môn học').fill('Tiếng Anh, Cambridge');
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu.')).toBeVisible();
  // Đổi quốc gia ở Thương hiệu rồi quay lại: màn Danh bạ hiện nước mới ngay, không giữ bản đã nhớ.
  await page.getByRole('main').getByRole('link', { name: 'Thương hiệu' }).click();
  await page.getByLabel('Quốc gia thanh toán').selectOption('SG');
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu thay đổi.')).toBeVisible();
  await page.goBack();
  await expect(page.getByText('Singapore').first()).toBeVisible();

  // Không lọc gì là trang khám phá chia mục kiểu App Store; tiêu đề mục mở danh sách đầy đủ. Dải cuộn ngang nằm trong khung
  // của nó, trang không tràn ngang.
  await page.goto('/parents');
  const all = page.getByRole('link', { name: 'Tất cả trung tâm Xem tất cả' });
  await expect(all).toBeVisible();
  await expect(page.getByRole('link', { name: 'Tiếng Anh Xem tất cả' })).toHaveAttribute('href', /subject=/);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBe(0);
  await all.click();
  await expect(page).toHaveURL(/\/parents\?view=all$/);
  await page.getByRole('link', { name: 'Về trang khám phá' }).click();
  await expect(page).toHaveURL(/\/parents$/);

  // Phụ huynh: tìm theo tên, lọc quốc gia và môn, bấm thẻ sang trang riêng, rồi vào app của trung tâm.
  // Lọc quốc gia qua link: danh sách nước của api nhớ 60 giây, nước vừa đổi có thể chưa có. Nước đang lọc thì trang luôn thêm vào.
  await page.goto('/parents?country=SG');
  await expect(page.getByLabel('Quốc gia').locator('option:checked')).toHaveText('Singapore');
  await page.getByLabel('Tìm theo tên trung tâm').fill(center.name);
  await page.getByRole('button', { name: 'Tìm' }).click();
  await expect(page).toHaveURL(/country=SG/);
  await expect(page.getByRole('heading', { name: '1 trung tâm' })).toBeVisible();
  await page.getByRole('navigation', { name: 'Lọc theo môn học' }).getByRole('link', { name: 'Cambridge', exact: true }).click();
  const card = page.getByRole('link', { name: new RegExp(center.name) });
  await expect(card).toContainText('Tiếng Anh cho bé từ 5 đến 12 tuổi.');
  await expect(card).toContainText('Singapore');
  await expect(card).toHaveAttribute('href', `/parents/${center.slug}`);
  await card.click();
  await expect(page).toHaveURL(new RegExp(`/parents/${center.slug}$`));
  await expect(page.getByRole('heading', { level: 1, name: center.name })).toBeVisible();
  await expect(page.getByText('Tiếng Anh cho bé từ 5 đến 12 tuổi.')).toBeVisible();
  await expect(page.locator('link[rel="canonical"]')).toHaveAttribute('href', new RegExp(`/parents/${center.slug}$`));
  const openApp = page.getByRole('link', { name: 'Vào app của trung tâm' });
  await expect(openApp).toHaveAttribute('href', `http://${center.slug}.app.localhost:3000/`);
  await openApp.click();
  await expect(page).toHaveURL(`http://${center.slug}.app.localhost:3000/`);

  // Tắt: nội dung còn giữ, thẻ biến mất khỏi danh bạ.
  await page.goto(adminUrl(center.slug, '/directory'));
  await page.getByLabel('Hiện trung tâm trên danh bạ').uncheck();
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu.')).toBeVisible();
  await page.goto(`/parents?q=${encodeURIComponent(center.name)}`);
  await expect(page.getByText('Không có trung tâm nào khớp bộ lọc này.')).toBeVisible();
  // Trang riêng cũng biến mất: cùng trang không tìm thấy (200 kèm noindex, như /worlds/abc) với slug không có.
  await page.goto(`/parents/${center.slug}`);
  await expect(page.getByText('This page could not be found')).toBeVisible();
});
