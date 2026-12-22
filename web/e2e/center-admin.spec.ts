import { expect, test, type Page } from '@playwright/test';
import { latestEmailLink, resetRateLimits } from './devDb';
import { adminUrl, login, ownerOfNewCenter, PASSWORD, solidPng, unique } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

/** Mở một mục menu: trên điện thoại phải mở menu trước. */
async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name }).click();
}

test('chủ trung tâm xem tổng quan doanh thu, giữ riêng từng loại tiền và giữ khoảng đang xem trên địa chỉ', async ({ page, isMobile }) => {
  await ownerOfNewCenter(page);
  const vnd = { currency: 'VND', orderCount: 2, amountMinor: 119800000 };
  const usd = { currency: 'USD', orderCount: 1, amountMinor: 1500 };
  const asked: URLSearchParams[] = [];
  await page.route('**/api/admin/shop/orders/revenue/summary*', async (route) => {
    const query = new URL(route.request().url()).searchParams;
    asked.push(query);
    const empty = query.get('from') === '2025-07-01';
    await route.fulfill({ json: {
      today: '2025-08-20', from: query.get('from') ?? '2025-01-05', to: query.get('to') ?? '2025-08-20', group: query.get('group') ?? 'DAY',
      cards: { today: [], month: [vnd], year: [vnd, usd], all: [vnd, usd] },
      totals: empty ? [] : [usd, vnd], previousFrom: '2025-06-01', previousTo: '2025-06-30', previousTotals: empty ? [] : [{ ...vnd, amountMinor: 59900000 }],
      series: [{ start: '2025-08-01', totals: empty ? [] : [usd, vnd] }, { start: '2025-08-02', totals: [] }],
      products: empty ? [] : [{ ...vnd, productId: 'a', productName: 'Lập trình Scratch' }, { ...usd, productId: 'a', productName: 'Lập trình Scratch' }],
      methods: empty ? [] : [{ ...vnd, provider: 'BANK_QR' }, { ...usd, provider: 'PAYPAL' }],
    } });
  });

  await openNav(page, isMobile, 'Doanh thu');
  const report = page.getByRole('region', { name: 'Doanh thu', exact: true });
  await expect(report.getByText(/1\.198\.000/).first()).toBeVisible();
  await expect(report.getByText(/15,00.*(?:US\$|USD|\$)/).first()).toBeVisible();
  await expect(report.getByRole('img', { name: 'Biểu đồ doanh thu (VND)' })).toBeVisible();
  await expect(report.getByRole('img', { name: 'Biểu đồ doanh thu (USD)' })).toBeVisible();
  await expect(report.getByText('+100%')).toBeVisible();
  await expect(report.getByRole('region', { name: 'Doanh thu theo sản phẩm' }).getByRole('row', { name: /Lập trình Scratch/ })).toHaveCount(2);
  await expect(report.getByRole('row', { name: /Chuyển khoản/ })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  await report.getByRole('button', { name: 'Theo tháng' }).click();
  await expect(page).toHaveURL(/range=30d&group=MONTH/);
  await report.getByRole('button', { name: 'Tự chọn' }).click();
  await report.getByLabel('Từ ngày').fill('2025-07-01');
  await report.getByLabel('Đến ngày').fill('2025-07-31');
  await report.getByRole('button', { name: 'Xem', exact: true }).click();
  await expect(report.getByText('Khoảng này chưa có đơn hàng trả phí đã thanh toán.')).toBeVisible();
  await expect(page).toHaveURL(/range=custom&from=2025-07-01&to=2025-07-31/);
  expect(asked.at(-1)?.get('to')).toBe('2025-07-31');
  // Tải lại vẫn đúng khoảng đang xem.
  await page.reload();
  await expect(page.getByRole('button', { name: 'Tự chọn' })).toHaveAttribute('aria-pressed', 'true');
});

test('chủ trung tâm mời giáo viên; giáo viên đặt mật khẩu, vào trung tâm với quyền giáo viên', async ({ page, browser, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  const teacherEmail = `${unique('gv')}@example.com`;

  await openNav(page, isMobile, 'Giáo viên');
  // Mời giáo viên mở hộp thoại; hộp đóng khi gửi xong.
  await page.getByRole('button', { name: 'Mời giáo viên' }).click();
  const dialog = page.getByRole('dialog', { name: 'Mời giáo viên' });
  await expect(dialog.getByText('Tối đa 20 lời mời mỗi giờ.')).toBeVisible();
  await dialog.getByLabel('Họ tên').fill('Cô Lan');
  // Kéo chọn chữ trong ô nhập rồi nhả chuột ngoài hộp không được đóng hộp (mất chữ đã gõ).
  await dialog.getByLabel('Họ tên').hover();
  await page.mouse.down();
  await page.mouse.move(4, 4);
  await page.mouse.up();
  await expect(dialog).toBeVisible();
  await expect(dialog.getByLabel('Họ tên')).toHaveValue('Cô Lan');
  await dialog.getByLabel('Email giáo viên').fill(teacherEmail);
  await dialog.getByRole('button', { name: 'Gửi lời mời' }).click();
  await expect(page.getByText(`Đã gửi lời mời tới ${teacherEmail}`)).toBeVisible();
  await expect(dialog).toHaveCount(0);
  // Nhãn trạng thái có một bản cho điện thoại và một bản cho màn hình rộng: lấy bản đang hiện. Kèm hạn của link mời.
  const row = page.getByRole('row').filter({ hasText: teacherEmail });
  await expect(row.getByText(/Chờ nhận · hạn \d{2}\/\d{2}/).filter({ visible: true })).toBeVisible();

  // Giáo viên mở link trong email ở một trình duyệt khác.
  const teacher = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  await teacher.goto(latestEmailLink(teacherEmail, 'acceptUrl'));
  await teacher.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await teacher.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await teacher.getByRole('button', { name: 'Nhận lời mời' }).click();
  await expect(teacher.getByText('Bạn đã vào trung tâm')).toBeVisible();

  await teacher.getByRole('link', { name: 'Đăng nhập' }).click();
  await login(teacher, teacherEmail);
  await teacher.waitForURL(adminUrl(center.slug));
  // Vai trò hiện ở cuối sidebar (trang Tổng quan không còn dòng "với vai trò"); điện thoại phải mở menu mới thấy.
  if (isMobile) await teacher.getByRole('button', { name: 'Mở menu' }).click();
  await expect(teacher.getByText('Giáo viên', { exact: true }).filter({ visible: true }).first()).toBeVisible();
  // Giáo viên không thấy mục của chủ trung tâm, và gõ thẳng địa chỉ cũng bị từ chối.
  await expect(teacher.getByRole('link', { name: 'Thương hiệu' })).toHaveCount(0);
  await teacher.goto(adminUrl(center.slug, '/teachers'));
  await expect(teacher.getByText('Bạn không có quyền làm việc này.')).toBeVisible();

  // Chủ trung tâm thấy giáo viên đã nhận lời mời, kèm tên thật.
  await page.reload();
  await expect(page.getByRole('row').filter({ hasText: teacherEmail }).getByText('Cô Lan')).toBeVisible();
  await teacher.context().close();
});

test('gỡ giáo viên phải xác nhận, gỡ xong giáo viên mất quyền ngay', async ({ page, browser, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  const teacherEmail = `${unique('gv')}@example.com`;
  await openNav(page, isMobile, 'Giáo viên');
  // Màn hình rộng: form mời luôn hiện ở cột phải; điện thoại phải bấm mở.
  await page.getByRole('button', { name: 'Mời giáo viên' }).click();
  await page.getByLabel('Họ tên').fill('Thầy Minh');
  await page.getByLabel('Email giáo viên').fill(teacherEmail);
  await page.getByRole('dialog', { name: 'Mời giáo viên' }).getByRole('button', { name: 'Gửi lời mời' }).click();
  await expect(page.getByText(`Đã gửi lời mời tới ${teacherEmail}`)).toBeVisible();

  const teacher = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  await teacher.goto(latestEmailLink(teacherEmail, 'acceptUrl'));
  await teacher.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await teacher.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await teacher.getByRole('button', { name: 'Nhận lời mời' }).click();
  await teacher.getByRole('link', { name: 'Đăng nhập' }).click();
  await login(teacher, teacherEmail);
  await teacher.waitForURL(adminUrl(center.slug));

  await page.reload();
  const row = page.getByRole('row').filter({ hasText: teacherEmail });
  await row.getByRole('button', { name: 'Gỡ', exact: true }).click();
  await expect(page.getByText('Gỡ Thầy Minh khỏi trung tâm?')).toBeVisible();
  await page.getByRole('button', { name: 'Gỡ khỏi trung tâm' }).click();
  await expect(page.getByText('Đã gỡ Thầy Minh.')).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: teacherEmail }).getByText('Đã gỡ', { exact: true }).filter({ visible: true })).toBeVisible();

  await teacher.reload();
  await expect(teacher.getByRole('heading', { name: 'Không vào được trung tâm này' })).toBeVisible();
  await teacher.context().close();
});

test('chủ trung tâm đổi tên app, màu và logo; trang công khai và menu đổi theo', async ({ page, request, isMobile }) => {
  const center = await ownerOfNewCenter(page);

  await openNav(page, isMobile, 'Thương hiệu');
  // Địa chỉ app chỉ đọc, hiện đúng một lần slug (không lặp) kèm nhãn "Không đổi được".
  const address = page.locator('section').filter({ hasText: 'Địa chỉ app' });
  await expect(address).toContainText(`${center.slug}.app.localhost`);
  await expect(address).not.toContainText(`${center.slug}${center.slug}`);
  await expect(address).toContainText('Không đổi được');
  await page.getByLabel('Tên app').fill('Bee English');
  await page.getByLabel('Mã màu', { exact: true }).fill('#C2185B');
  // Bản xem trước đổi ngay khi gõ, trước khi lưu: tên hiện ở khung điện thoại, rồi dưới cả icon Android lẫn iPhone.
  await expect(page.getByRole('figure').getByText('Bee English')).toHaveCount(1);
  await page.getByRole('button', { name: 'Icon', exact: true }).click();
  await expect(page.getByRole('figure').getByText('Bee English')).toHaveCount(2);
  // Màu chọn nhanh từ bảng màu gợi ý điền vào ô mã màu.
  await page.getByRole('button', { name: '#F5A524', exact: true }).click();
  await expect(page.getByLabel('Mã màu', { exact: true })).toHaveValue('#F5A524');
  // Mã dán không có '#' vẫn nhận (công cụ thiết kế hay chép thiếu).
  await page.getByLabel('Mã màu', { exact: true }).fill('C2185B');
  await expect(page.getByLabel('Mã màu', { exact: true })).toHaveValue('#C2185B');
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu thay đổi.')).toBeVisible();
  // Sửa tiếp thì dòng "Đã lưu" biến đi: bản nháp mới chưa lưu.
  await page.getByLabel('Tên app').fill('Bee English 2');
  await expect(page.getByText('Đã lưu thay đổi.')).toHaveCount(0);
  await page.getByLabel('Tên app').fill('Bee English');
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu thay đổi.')).toBeVisible();

  await page.getByLabel('Tải logo lên').setInputFiles({ name: 'logo.png', mimeType: 'image/png', buffer: solidPng(300, 300, [194, 24, 91]) });
  await expect(page.getByText('Đã cập nhật logo và bộ icon app.')).toBeVisible();
  await expect(page.getByRole('figure').locator('img')).toHaveCount(2);

  const res = await request.get(`http://${center.slug}.app.localhost:3000/api/public/centers/current`);
  const body = await res.json();
  expect(body.appName).toBe('Bee English');
  expect(body.primaryColor).toBe('#c2185b');
  expect(body.icons.maskable512).toMatch(/icon-maskable-512\.png$/);

  // Tên mới hiện ở khung quản trị (layout đọc lại sau khi lưu): thanh trên của điện thoại hoặc sidebar, cái đang hiện.
  await expect(page.getByText('Bee English', { exact: true }).filter({ visible: true }).first()).toBeVisible();
});

test('thương hiệu mở rộng: màu phụ, nền, bo góc, font, lời chào, linh vật, ảnh bìa; xem trước đổi ngay, app học sinh đổi theo', async ({ page, request, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  await openNav(page, isMobile, 'Thương hiệu');
  const phone = page.getByTestId('branding-phone');

  // Xem trước đổi NGAY khi chọn (chưa lưu): màu chính vào thẻ khoá, màu phụ vào thanh tiến độ, bo góc và font vào khung điện thoại.
  await page.getByLabel('Mã màu', { exact: true }).fill('#C2185B');
  await page.getByLabel('Mã màu phụ').fill('#1FA055');
  await page.getByLabel('Mã màu nền').fill('#FFF8EE');
  await page.getByRole('radio', { name: 'Vuông' }).click();
  await page.getByLabel('Font chữ').selectOption('Nunito');
  await page.getByLabel('Lời chào').fill('Chào mừng đến Bee English!');
  await page.getByRole('button', { name: 'Robot Moov' }).click();
  await expect(phone.getByText('Chào mừng đến Bee English!')).toBeVisible();
  await expect(phone).toHaveAttribute('data-font', '');
  const tokens = await phone.evaluate((el) => {
    const style = getComputedStyle(el);
    return { primary: style.getPropertyValue('--tenant-primary'), accent: style.getPropertyValue('--tenant-accent'), bg: style.getPropertyValue('--tenant-bg'), card: style.getPropertyValue('--tenant-radius-card') };
  });
  expect(tokens).toEqual({ primary: '#c2185b', accent: '#1fa055', bg: '#fff8ee', card: '6px' });

  // Màu khó đọc: báo ngay dưới ô màu, không chặn lưu (nền tối thì app bỏ qua, nên báo rõ).
  await page.getByLabel('Mã màu nền').fill('#101820');
  await expect(page.getByText('Màu nền này tối nên chữ khó đọc.')).toBeVisible();
  await page.getByLabel('Mã màu nền').fill('#FFF8EE');
  await expect(page.getByText('Màu nền này tối nên chữ khó đọc.')).toHaveCount(0);

  // Ảnh bìa tải lên và gỡ có hiệu lực ngay, không chờ "Lưu thay đổi".
  await page.getByLabel('Tải ảnh bìa').setInputFiles({ name: 'cover.png', mimeType: 'image/png', buffer: solidPng(1200, 400, [24, 90, 194]) });
  await expect(page.getByRole('img', { name: 'Ảnh bìa hiện tại' })).toBeVisible();

  await page.getByRole('switch', { name: /Ẩn dấu "Moov" trong email/ }).click();
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu thay đổi.')).toBeVisible();

  const origin = `http://${center.slug}.app.localhost:3000`;
  const body = await (await request.get(`${origin}/api/public/centers/current`)).json();
  expect(body).toMatchObject({ primaryColor: '#c2185b', accentColor: '#1fa055', backgroundColor: '#fff8ee', cornerStyle: 'SQUARE', font: 'Nunito', greeting: 'Chào mừng đến Bee English!', mascot: 'robot', hideMoovBadge: true });
  expect(body.coverUrl).toMatch(/cover.*\.jpg$/);

  // App học sinh (trang cửa vào, chưa đăng nhập): biến thương hiệu, nền, font và dấu "Chạy trên Moov App" theo cài đặt; manifest đổi màu.
  const visitor = await (await page.context().browser()!.newContext({ locale: 'vi-VN' })).newPage();
  await visitor.goto(origin);
  const root = visitor.locator('.kid-scope').first();
  await expect(root).toHaveAttribute('data-font', 'Nunito');
  const applied = await root.evaluate((el) => {
    const style = getComputedStyle(el);
    return { accent: style.getPropertyValue('--tenant-accent'), card: style.getPropertyValue('--tenant-radius-card'), background: style.backgroundColor };
  });
  expect(applied).toEqual({ accent: '#1fa055', card: '6px', background: 'rgb(255, 248, 238)' });
  await expect(visitor.getByText('Chạy trên Moov App')).toHaveCount(0);
  const manifest = await (await visitor.request.get(`${origin}/manifest.webmanifest`)).json();
  expect(manifest.theme_color).toBe('#c2185b');
  await visitor.context().close();

  // Gỡ ảnh bìa: api xoá URL ngay.
  await page.getByRole('button', { name: 'Gỡ ảnh bìa' }).click();
  await expect(page.getByText('Chưa có ảnh bìa.')).toBeVisible();
  expect((await (await request.get(`${origin}/api/public/centers/current`)).json()).coverUrl).toBeFalsy();
});

test('ảnh bìa quá nhỏ bị từ chối với một câu rõ ràng', async ({ page, isMobile }) => {
  await ownerOfNewCenter(page);
  await openNav(page, isMobile, 'Thương hiệu');

  await page.getByLabel('Tải ảnh bìa').setInputFiles({ name: 'cover.png', mimeType: 'image/png', buffer: solidPng(300, 100, [24, 90, 194]) });

  await expect(page.getByText('Chỉ nhận ảnh bìa PNG hoặc JPG, tối thiểu 600×200 px.')).toBeVisible();
});

test('tên miền riêng: thêm, hướng dẫn DNS, kiểm tra; app học sinh chạy trên tên miền đó, /admin về subdomain, gỡ thì ngừng', async ({ page, request, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  await openNav(page, isMobile, 'Thương hiệu');
  // Dev bỏ kiểm DNS (moovapp.domains.skip-dns-check): *.localhost tự trỏ về máy ở Chrome nên thử được thật, không cần DNS.
  const host = `${unique("mien").toLowerCase()}.hocvien.localhost`;
  const section = page.locator('section').filter({ hasText: 'Tên miền riêng' }).first();
  await section.getByLabel('Tên miền').fill(`https://${host}/path`);
  await section.getByRole('button', { name: 'Thêm tên miền' }).click();
  await expect(section.getByText('Tên miền không hợp lệ.')).toBeVisible();
  await section.getByLabel('Tên miền').fill(host.toUpperCase());
  await section.getByRole('button', { name: 'Thêm tên miền' }).click();

  // Chờ xác minh: hướng dẫn hai bản ghi (TXT chứng minh quyền, CNAME vì là tên miền con).
  await expect(section.getByTestId('custom-domain-status')).toHaveText('Chờ xác minh');
  await expect(section.getByTestId('custom-domain-host')).toHaveText(host);
  await expect(section.getByText(`_moov-verify.${host}`)).toBeVisible();
  await expect(section.getByText('domains.app.moovpark.com')).toBeVisible();
  const origin = `http://${host}:3000`;
  // Chưa xác minh thì host không phải của trung tâm nào.
  expect((await request.get(`${origin}/`)).status()).toBe(404);

  await section.getByRole('button', { name: 'Kiểm tra', exact: true }).click();
  await expect(section.getByTestId('custom-domain-status')).toHaveText('Đang chạy');
  // Web nhớ kết quả "không có" vài giây (host lạ không biến mỗi request thành một lượt gọi api): chờ hết hạn rồi mới thấy tên miền vừa xác minh.
  await expect(async () => {
    expect((await request.get(`${origin}/`)).status()).toBe(200);
  }).toPass({ timeout: 15_000 });

  // Học sinh vào app trên tên miền riêng: cùng app của trung tâm, ở origin đó.
  const visitor = await (await page.context().browser()!.newContext({ locale: 'vi-VN' })).newPage();
  await visitor.goto(`${origin}/`);
  await expect(visitor.locator('.kid-scope').first()).toBeVisible();
  await expect(visitor.getByText(center.name).first()).toBeVisible();
  const manifest = await (await visitor.request.get(`${origin}/manifest.webmanifest`)).json();
  expect(manifest.name).toBeTruthy();
  // Khu quản trị chỉ ở subdomain: /admin trên tên miền riêng chuyển 308 về đó (không đi theo, chỉ xem Location).
  const admin = await request.get(`${origin}/admin/courses`, { maxRedirects: 0 });
  expect(admin.status()).toBe(308);
  expect(admin.headers()['location']).toBe(`http://${center.slug}.app.localhost:3000/admin/courses`);
  await visitor.context().close();

  // Gỡ tên miền thì địa chỉ cũ ngừng chạy (api ngay; web nhớ kết quả "có" tối đa 30 giây).
  await section.getByRole('button', { name: 'Gỡ tên miền' }).click();
  await section.getByRole('button', { name: 'Gỡ', exact: true }).click();
  await expect(section.getByLabel('Tên miền')).toBeVisible();
  await expect(async () => {
    expect((await request.get(`${origin}/`)).status()).toBe(404);
  }).toPass({ timeout: 40_000 });
});

test('chủ trung tâm đổi ngôn ngữ app và quốc gia thanh toán; app đổi theo ngôn ngữ của trung tâm', async ({ page, request, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  await openNav(page, isMobile, 'Thương hiệu');
  // Đăng ký ở Việt Nam: app bằng tiếng Việt, thanh toán VNPAY.
  await expect(page.getByLabel('Quốc gia thanh toán')).toHaveValue('VN');
  await expect(page.getByRole('radio', { name: 'Tiếng Việt' })).toHaveAttribute('aria-checked', 'true');

  await page.getByRole('radio', { name: 'English' }).click();
  await page.getByLabel('Quốc gia thanh toán').selectOption('SG');
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu thay đổi.')).toBeVisible();

  const body = await (await request.get(`http://${center.slug}.app.localhost:3000/api/public/centers/current`)).json();
  expect(body.locale).toBe('en');

  // Trang công khai của trung tâm (host trung tâm, chưa có cookie ngôn ngữ) đã bằng tiếng Anh, theo ngôn ngữ của trung tâm.
  const visitor = await (await page.context().browser()!.newContext({ locale: 'vi-VN' })).newPage();
  await visitor.goto(`http://${center.slug}.app.localhost:3000/`);
  await expect(visitor.getByRole('button', { name: 'Send code' })).toBeVisible();
  await visitor.context().close();

  await page.reload();
  await expect(page.getByLabel('Billing country')).toHaveValue('SG');
  await expect(page.getByRole('radio', { name: 'English' })).toHaveAttribute('aria-checked', 'true');
});

test('ảnh không phải PNG hoặc JPG bị từ chối với một câu rõ ràng', async ({ page, isMobile }) => {
  await ownerOfNewCenter(page);
  await openNav(page, isMobile, 'Thương hiệu');

  await page.getByLabel('Tải logo lên').setInputFiles({ name: 'logo.png', mimeType: 'image/png', buffer: Buffer.from('<svg xmlns="http://www.w3.org/2000/svg"/>') });

  await expect(page.getByText('Chỉ nhận ảnh PNG hoặc JPG, mỗi cạnh từ 128 px.')).toBeVisible();
});
