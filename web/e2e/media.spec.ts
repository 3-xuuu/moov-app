import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { ownerOfNewCenter, signInAsMoovAdmin, unique } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

/** Mở một mục menu: trên điện thoại phải mở menu trước. */
async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name }).click();
}

// PNG 1x1 thật (hợp lệ để trình duyệt vẽ được); server chỉ đọc vài byte đầu để nhận diện.
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');
// ID3v2 + đệm: đủ để nhận là MP3 (không cần phát được trong test).
const MP3 = Buffer.concat([Buffer.from('ID3\u0004\u0000\u0000\u0000\u0000\u0000\u0000', 'latin1'), Buffer.alloc(2048, 1)]);

test('thư viện media: tải ảnh và audio, báo lỗi dễ hiểu cho file không hợp lệ, xoá trả lại dung lượng', async ({ page, isMobile }) => {
  await ownerOfNewCenter(page);
  await openNav(page, isMobile, 'Thư viện media');
  await expect(page.getByRole('heading', { name: 'Thư viện media' })).toBeVisible();
  await expect(page.getByText('Chưa có file nào', { exact: false })).toBeVisible();
  await expect(page.getByRole('meter', { name: 'Dung lượng thư viện' })).toHaveAttribute('aria-valuenow', '0');

  // Ảnh và audio tải được, hiện đúng loại.
  const picker = page.locator('input[type=file]');
  await picker.setInputFiles({ name: 'meo.png', mimeType: 'image/png', buffer: PNG });
  await expect(page.getByText('Đã tải 1 file.')).toBeVisible();
  await expect(page.getByRole('img', { name: 'Ảnh meo.png' })).toBeVisible();
  await picker.setInputFiles({ name: 'xin-chao.mp3', mimeType: 'audio/mpeg', buffer: MP3 });
  await expect(page.getByText('Đã tải 1 file.')).toBeVisible();
  await expect(page.locator('audio[aria-label="xin-chao.mp3"]')).toBeVisible();
  await expect(page.locator('audio')).toHaveCount(1);
  await expect(page.locator('audio')).not.toHaveAttribute('autoplay', /.*/);
  const used = Number(await page.getByRole('meter', { name: 'Dung lượng thư viện' }).getAttribute('aria-valuenow'));
  expect(used).toBe(PNG.length + MP3.length);

  // Bộ lọc.
  await page.getByRole('button', { name: 'Audio' }).click();
  await expect(page.getByText('meo.png')).toHaveCount(0);
  await expect(page.getByText('xin-chao.mp3')).toBeVisible();
  await page.getByRole('button', { name: 'Tất cả' }).click();
  await expect(page.getByText('meo.png')).toBeVisible();

  // File chưa gắn vào bài nào ghi "Chưa dùng"; tìm theo tên không phân biệt hoa thường.
  await expect(page.locator('li').filter({ hasText: 'meo.png' }).getByText('Chưa dùng')).toBeVisible();
  const search = page.getByRole('searchbox', { name: 'Tìm theo tên file' });
  await search.fill('XIN');
  await expect(page.getByText('meo.png')).toHaveCount(0);
  await expect(page.getByText('xin-chao.mp3')).toBeVisible();
  await search.fill('khong-co-file-nay');
  await expect(page.getByText('Không có file nào có tên chứa "khong-co-file-nay".')).toBeVisible();
  await search.fill('');
  await expect(page.getByText('meo.png')).toBeVisible();

  // Không phải ảnh hay audio: chặn ngay ở trình duyệt, không tải lên.
  await picker.setInputFiles({ name: 'bai.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.7') });
  await expect(page.getByText('"bai.pdf" không phải ảnh hay audio được hỗ trợ.')).toBeVisible();
  // Đuôi .png nhưng ruột là chữ (hoặc SVG): trình duyệt tin tên, server đọc nội dung và từ chối bằng câu dễ hiểu.
  await picker.setInputFiles({ name: 'gia.png', mimeType: 'image/png', buffer: Buffer.from('<svg xmlns="http://www.w3.org/2000/svg"/>') });
  await expect(page.getByText('Không tải được "gia.png": Chỉ nhận ảnh PNG, JPEG, WebP và audio MP3, M4A, WAV.')).toBeVisible();
  await expect(page.getByText('gia.png', { exact: true })).toHaveCount(0);

  // Xoá hai bước, dung lượng giảm đúng bằng file đã xoá.
  const card = page.locator('li').filter({ hasText: 'xin-chao.mp3' });
  await card.getByRole('button', { name: 'Xoá xin-chao.mp3' }).click();
  // Focus chuyển sang nút xác nhận, không rơi ra body.
  await expect(card.getByRole('button', { name: 'Xác nhận xoá xin-chao.mp3' })).toBeFocused();
  // Nút xác nhận có tên truy cập riêng, nói rõ xoá file nào (cho trình đọc màn hình).
  await card.getByRole('button', { name: 'Xác nhận xoá xin-chao.mp3' }).click();
  await expect(page.getByText('Đã xoá file.')).toBeVisible();
  await expect(page.getByText('xin-chao.mp3')).toHaveCount(0);
  await expect(page.getByRole('meter', { name: 'Dung lượng thư viện' })).toHaveAttribute('aria-valuenow', String(PNG.length));
});

test('Pixabay (bản giả của dev): tìm, nhập về thư viện, ghi nguồn; chọn ngay trong bộ chọn ảnh của trình soạn bài', async ({ page, isMobile }) => {
  const center = await ownerOfNewCenter(page);
  await openNav(page, isMobile, 'Thư viện media');
  await page.getByRole('button', { name: 'Pixabay', exact: true }).click();
  await expect(page.getByText('Ảnh phổ biến từ Pixabay. Gõ từ khoá để tìm chính xác hơn.')).toBeVisible();
  await expect(page.getByText('Tác giả: fake-user-0')).toBeVisible();

  // Gõ lại tới khi React đã hydrate xong (gõ trước đó thì ô bị đặt về rỗng khi hydrate).
  await expect(async () => {
    await page.getByRole('searchbox', { name: 'Tìm ảnh Pixabay' }).fill('cat');
    await expect(page.getByRole('searchbox', { name: 'Tìm ảnh Pixabay' })).toHaveValue('cat', { timeout: 1_000 });
  }).toPass();
  await page.getByRole('button', { name: 'Tìm', exact: true }).click();
  await expect(page.getByText('Tác giả: fake-user-0')).toBeVisible();
  await page.getByRole('button', { name: /^Dùng ảnh cat/ }).click();

  // Về tab "Của trung tâm" kèm thông báo; ảnh có ghi nguồn Pixabay và tính vào dung lượng.
  await expect(page.getByText('Đã tải ảnh Pixabay vào thư viện của trung tâm.')).toBeVisible();
  await expect(page.getByText('Ảnh từ Pixabay · fake-user-0')).toBeVisible();
  await expect(page.getByRole('meter', { name: 'Dung lượng thư viện' })).not.toHaveAttribute('aria-valuenow', '0');
  // Tìm lại thì ảnh đó đã được đánh dấu "đã nhập" (dùng lại bản cũ, không tải thêm).
  await page.getByRole('button', { name: 'Pixabay', exact: true }).click();
  await page.getByRole('searchbox', { name: 'Tìm ảnh Pixabay' }).fill('cat');
  await page.getByRole('button', { name: 'Tìm', exact: true }).click();
  await expect(page.getByRole('button', { name: /^Dùng ảnh cat/ })).toHaveText('Dùng ảnh đã nhập');

  // Bộ chọn ảnh trong trình soạn bài: thêm ảnh từ kho rồi chọn luôn ảnh đó, có dòng ghi nguồn.
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Khoá có ảnh' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  await page.goto(`${origin}/admin/courses/${course.id}/lessons/${withLesson.modules[0].lessons[0].id}`);
  if (isMobile) await page.getByRole('tab', { name: 'Bài tập' }).click();
  await page.getByRole('button', { name: 'Trang nội dung', exact: true }).click();
  if (isMobile) await page.getByRole('tab', { name: 'Thuộc tính' }).click();
  await page.getByRole('button', { name: 'Thêm ảnh', exact: true }).click();
  await page.getByRole('button', { name: 'Thêm ảnh từ kho (Moov, Pixabay)' }).click();
  const dialog = page.getByRole('dialog', { name: 'Thêm ảnh từ kho' });
  await expect(dialog).toBeVisible();
  await dialog.getByRole('button', { name: 'Pixabay', exact: true }).click();
  await expect(async () => {
    await dialog.getByRole('searchbox', { name: 'Tìm ảnh Pixabay' }).fill('dog');
    await expect(dialog.getByRole('searchbox', { name: 'Tìm ảnh Pixabay' })).toHaveValue('dog', { timeout: 1_000 });
  }).toPass();
  await dialog.getByRole('button', { name: 'Tìm', exact: true }).click();
  await dialog.getByRole('button', { name: /^Dùng ảnh dog/ }).click();
  await expect(dialog).toHaveCount(0);
  await expect(page.getByText('Ảnh từ Pixabay', { exact: true })).toBeVisible();

  // CSP: ảnh xem trước của Pixabay chỉ được tải ở khu /admin; app học sinh (gốc của host trung tâm) không bao giờ.
  const adminCsp = (await page.request.get(`${origin}/admin/media`)).headers()['content-security-policy'] ?? '';
  expect(adminCsp).toContain('https://cdn.pixabay.com');
  const studentCsp = (await page.request.get(`${origin}/`)).headers()['content-security-policy'] ?? '';
  expect(studentCsp).toContain("img-src 'self'");
  expect(studentCsp).not.toContain('pixabay');
  expect(center.slug).toBeTruthy();
});

test('kho ảnh chung của Moov: trung tâm MOOV chia sẻ, trung tâm khác tìm theo thẻ và nhập về', async ({ page, browser, isMobile }) => {
  await signInAsMoovAdmin(page);
  const moov = 'http://moov.app.localhost:3000';
  const name = `moov-${unique('i')}.png`;
  await page.goto(`${moov}/admin/media`);
  if (isMobile) await expect(page.getByRole('heading', { name: 'Thư viện media' })).toBeVisible();
  await page.locator('input[type=file]').setInputFiles({ name, mimeType: 'image/png', buffer: PNG });
  await expect(page.getByRole('img', { name: `Ảnh ${name}` })).toBeVisible();
  // Trung tâm MOOV là chủ của kho ảnh chung: không có tab "Kho ảnh Moov" (không nhập từ chính nó), chỉ chia sẻ ảnh của mình.
  await expect(page.getByRole('button', { name: 'Kho ảnh Moov', exact: true })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Pixabay', exact: true })).toBeVisible();
  const tag = `thecuaknht${unique('').replace(/[0-9]/g, (d) => 'abcdefghij'[Number(d)])}`;
  await page.getByRole('button', { name: `Chia sẻ ${name} vào kho ảnh chung` }).click();
  const dialog = page.getByRole('dialog', { name: `Chia sẻ ${name}` });
  await dialog.getByLabel('Tên ảnh').fill('Con mèo e2e');
  await dialog.getByLabel('Thẻ', { exact: true }).fill(`${tag}, thú cưng`);
  await dialog.getByRole('button', { name: 'Lưu chia sẻ' }).click();
  await expect(page.getByRole('button', { name: `Chia sẻ ${name} vào kho ảnh chung` })).toHaveText('Đang chia sẻ');

  // Trung tâm khác: kho ảnh Moov, tìm theo thẻ (không dấu), nhập về.
  const owner = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? undefined })).newPage();
  await ownerOfNewCenter(owner);
  await openNav(owner, isMobile, 'Thư viện media');
  await owner.getByRole('button', { name: 'Kho ảnh Moov' }).click();
  await expect(async () => {
    await owner.getByRole('searchbox', { name: 'Tìm ảnh trong kho Moov' }).fill(tag);
    await expect(owner.getByText('Con mèo e2e')).toBeVisible({ timeout: 3_000 });
  }).toPass();
  await owner.getByRole('button', { name: 'Dùng ảnh Con mèo e2e' }).click();
  await expect(owner.getByText('Đã thêm ảnh vào thư viện của trung tâm.')).toBeVisible();
  await expect(owner.getByText('Từ kho ảnh Moov')).toBeVisible();
  // Trung tâm thường không có nút chia sẻ.
  await expect(owner.getByRole('button', { name: /vào kho ảnh chung/ })).toHaveCount(0);
  await owner.context().close();

  // Dọn: thôi chia sẻ rồi xoá ảnh của Moov (DB dev không dài ra).
  await page.getByRole('button', { name: `Chia sẻ ${name} vào kho ảnh chung` }).click();
  await page.getByRole('dialog', { name: `Chia sẻ ${name}` }).getByRole('button', { name: 'Thôi chia sẻ' }).click();
  await expect(page.getByRole('button', { name: `Chia sẻ ${name} vào kho ảnh chung` })).toHaveText('Chia sẻ');
  await page.getByRole('button', { name: `Xoá ${name}` }).click();
  await page.getByRole('button', { name: `Xác nhận xoá ${name}` }).click();
  await expect(page.getByText('Đã xoá file.')).toBeVisible();
});
