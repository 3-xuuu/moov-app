import { expect, test } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * "Quy mô khoá" tuỳ từng chương (3/12): mỗi chương số bài học và số bài tập mỗi bài học riêng; dàn bài AI trả về đúng cỡ từng chương. Dùng cổng AI giả của dev.
 */
test('AI tạo khoá: mỗi chương một số bài học và bài tập riêng', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    await page.goto(adminUrl(center.slug, '/courses/new/ai'));
    await page.getByRole('textbox', { name: 'Chủ đề của khoá' }).fill('Colours and animals');
    await page.getByRole('textbox', { name: 'Tên khoá (tuỳ chọn)' }).fill('Sắc màu muông thú');
    await page.getByRole('textbox', { name: 'Học sinh đã biết gì (tuỳ chọn)' }).fill('Bảng chữ cái');
    await page.getByRole('spinbutton', { name: 'Thời lượng mỗi bài học, phút (tuỳ chọn)' }).fill('30');

    await page.getByText('Tuỳ từng chương').click();
    // Lần đầu chuyển sang "tuỳ từng chương": các dòng lấy theo ba số đều (3 chương, 3 bài học, 3 bài tập).
    await expect(page.getByRole('spinbutton', { name: 'Số bài học của chương 3' })).toHaveValue('3');
    await page.getByRole('button', { name: 'Bỏ chương 3' }).click();
    await page.getByRole('spinbutton', { name: 'Số bài học của chương 1' }).fill('1');
    await page.getByRole('spinbutton', { name: 'Số bài tập mỗi bài học của chương 1' }).fill('2');
    await page.getByRole('spinbutton', { name: 'Số bài học của chương 2' }).fill('3');
    await page.getByRole('spinbutton', { name: 'Số bài tập mỗi bài học của chương 2' }).fill('1');
    await expect(page.getByText('Dự kiến 2 chương, 4 bài học, 5 bài tập', { exact: false })).toBeVisible();

    await page.getByRole('button', { name: 'Lập dàn bài' }).click();
    await expect(page.getByText('2 chương · 4 bài học · 5 bài tập')).toBeVisible({ timeout: 60_000 });
    // Tên khoá giáo viên đặt là tên của dàn bài, không phải tên AI nghĩ.
    await expect(page.locator('#outline-title')).toHaveValue('Sắc màu muông thú');
    await expect(page.getByRole('textbox', { name: 'Chủ đề bài tập 2 của bài học 1.1' })).toBeVisible();
    await expect(page.getByRole('textbox', { name: 'Tên bài học 2.3' })).toBeVisible();
    await expect(page.getByRole('textbox', { name: 'Chủ đề bài tập 2 của bài học 2.1' })).toHaveCount(0);
  } finally {
    setSetting('ai.enabled', enabled);
  }
});
