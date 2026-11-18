import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { ownerOfNewCenter } from './helpers';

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
