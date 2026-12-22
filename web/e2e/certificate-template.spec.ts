import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** PNG 40×40 một màu, đủ cạnh tối thiểu của ảnh chữ ký. */
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAACgAAAAoCAIAAAADnC86AAAAMElEQVR42u3NQQkAAAgEsAthHMMa1RKCn8H+S/W8iFgsFovFYrFYLBaLxWKxWHxnAZa13EwGuDVUAAAAAElFTkSuQmCC', 'base64');

test('mẫu chứng chỉ: chủ trung tâm sửa chữ, tải chữ ký, xem thử PDF và lưu', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  await page.goto(adminUrl(center.slug, '/certificates'));
  await page.getByRole('tab', { name: 'Mẫu chứng chỉ' }).click();

  await page.getByRole('textbox', { name: 'Tiêu đề tiếng Việt' }).fill('BẰNG KHEN LẬP TRÌNH');
  await page.getByRole('textbox', { name: 'Họ tên người ký' }).fill('Lê Thị Hoa');
  await page.getByLabel('Ảnh chữ ký').setInputFiles({ name: 'chu-ky.png', mimeType: 'image/png', buffer: PNG });
  await expect(page.getByRole('button', { name: 'Gỡ ảnh' })).toBeVisible();
  // Tải ảnh lên không xoá chữ đang gõ.
  await expect(page.getByRole('textbox', { name: 'Tiêu đề tiếng Việt' })).toHaveValue('BẰNG KHEN LẬP TRÌNH');

  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Xem thử bản tiếng Việt' }).click();
  expect((await download).suggestedFilename()).toBe('certificate-preview-vi.pdf');

  await page.getByRole('button', { name: 'Lưu mẫu' }).click();
  await expect(page.getByText('Đã lưu mẫu.')).toBeVisible();
  await page.reload();
  await page.getByRole('tab', { name: 'Mẫu chứng chỉ' }).click();
  await expect(page.getByRole('textbox', { name: 'Tiêu đề tiếng Việt' })).toHaveValue('BẰNG KHEN LẬP TRÌNH');
});
