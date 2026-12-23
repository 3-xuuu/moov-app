import { expect, test } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Tài liệu dài quá trần: giáo viên phải biết AI đọc được tới đâu, trước khi bấm tạo bài tập và cả khi đang tạo. */
test('AI báo khi chỉ đọc được một phần tài liệu', async ({ page }) => {
  test.setTimeout(120_000);
  const enabled = settingValue('ai.enabled');
  const max = settingValue('ai.studio_source_max_chars');
  setSetting('ai.enabled', 'true');
  setSetting('ai.studio_source_max_chars', '1000');
  try {
    const center = await ownerOfNewCenter(page);
    await page.goto(adminUrl(center.slug, '/courses/new/ai'));

    // Dán quá trần: trình duyệt tự bỏ phần dư, ô phải nói ra.
    const paste = page.locator('#aic-text');
    await paste.fill('Cats like milk. '.repeat(100));
    await expect(page.getByText('Ô đã đầy 1.000 ký tự', { exact: false })).toBeVisible();
    await paste.fill('');
    await expect(page.getByText('Ô đã đầy', { exact: false })).toHaveCount(0);

    await page.locator('input[type="file"]').setInputFiles({ name: 'term-3.txt', mimeType: 'text/plain', buffer: Buffer.from('a'.repeat(2_000)) });
    await page.getByRole('spinbutton', { name: 'Số chương' }).fill('1');
    await page.getByRole('spinbutton', { name: 'Bài học mỗi chương' }).fill('1');
    await page.getByRole('spinbutton', { name: 'Bài tập mỗi bài học' }).fill('1');
    const boxes = page.getByRole('group', { name: 'Dạng bài AI được dùng' }).getByRole('checkbox');
    for (const box of await boxes.all()) await box.uncheck();
    await page.getByRole('checkbox', { name: 'Trắc nghiệm', exact: true }).check();
    await page.getByRole('button', { name: 'Lập dàn bài' }).click();

    const warning = page.getByText('term-3.txt: chỉ đọc 50% (1.000 / 2.000 ký tự).');
    await expect(warning).toBeVisible({ timeout: 60_000 });
    await page.screenshot({ path: 'e2e/.results/ai-source-cut.png', fullPage: true });
    // Quay lại đổi nguồn được: ô tải file còn nguyên file đã chọn.
    await page.getByRole('button', { name: 'Đổi nguồn, lập dàn bài lại' }).click();
    await expect(page.getByRole('button', { name: 'Bỏ file term-3.txt' })).toBeVisible();
    await expect(warning).toHaveCount(0);
    await page.getByRole('button', { name: 'Lập dàn bài' }).click();
    await expect(warning).toBeVisible({ timeout: 60_000 });
    await page.getByRole('button', { name: 'Tạo bài tập' }).click();
    await expect(page.getByRole('button', { name: 'Tạo khoá' })).toBeVisible({ timeout: 60_000 });
    await expect(warning).toBeVisible();
  } finally {
    setSetting('ai.enabled', enabled);
    setSetting('ai.studio_source_max_chars', max);
  }
});
