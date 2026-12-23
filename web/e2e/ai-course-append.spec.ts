import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Cổng AI giả của dev không sinh mọi dạng (CONTENT, DIALOGUE...): chỉ chọn Trắc nghiệm. */
async function onlyMultipleChoice(page: Page) {
  const boxes = page.getByRole('group', { name: 'Dạng bài AI được dùng' }).getByRole('checkbox');
  for (const box of await boxes.all()) await box.uncheck();
  await page.getByRole('checkbox', { name: 'Trắc nghiệm', exact: true }).check();
}

/**
 * Soạn từng phần: khoá đã có → soạn thêm chương mới bằng AI vào CHÍNH khoá đó; một bài AI soạn lỗi (cổng AI giả lỗi với chủ đề "fail") thì bấm "Soạn lại"
 * được (lỗi vẫn còn vì chủ đề vậy), rồi thêm vào khoá với các bài còn lại.
 */
test('AI soạn thêm chương vào khoá đã có, soạn lại bài lỗi', async ({ page }) => {
  test.setTimeout(150_000);
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    // Khoá đầu tiên: tạo cả khoá như thường, 1 chương.
    await page.goto(adminUrl(center.slug, '/courses/new/ai'));
    await page.getByRole('textbox', { name: 'Tên khoá (tuỳ chọn)' }).fill('Tiếng Anh ba học kỳ');
    await page.getByRole('textbox', { name: 'Chủ đề của khoá' }).fill('Term one');
    await page.getByRole('spinbutton', { name: 'Số chương' }).fill('1');
    await page.getByRole('spinbutton', { name: 'Bài học mỗi chương' }).fill('1');
    await page.getByRole('spinbutton', { name: 'Bài tập mỗi bài học' }).fill('1');
    await onlyMultipleChoice(page);
    await page.getByRole('button', { name: 'Lập dàn bài' }).click();
    await page.getByRole('button', { name: 'Tạo bài tập' }).click({ timeout: 60_000 });
    await page.getByRole('button', { name: 'Tạo khoá' }).click({ timeout: 60_000 });
    await expect(page).toHaveURL(/\/admin\/courses\/[0-9a-f-]{36}$/);
    const courseUrl = page.url();

    // Soạn học kỳ 2 vào đúng khoá đó.
    await page.getByRole('link', { name: 'Soạn thêm bằng AI' }).click();
    await expect(page.getByRole('heading', { name: 'Soạn thêm vào khoá bằng AI' })).toBeVisible();
    await expect(page.getByRole('textbox', { name: 'Tên khoá (tuỳ chọn)' })).toHaveCount(0);
    await page.getByRole('textbox', { name: 'Chủ đề của phần soạn thêm' }).fill('Term two');
    await page.getByRole('spinbutton', { name: 'Bài học mỗi chương' }).fill('1');
    await page.getByRole('spinbutton', { name: 'Bài tập mỗi bài học' }).fill('2');
    await onlyMultipleChoice(page);
    await page.getByRole('button', { name: 'Lập dàn bài' }).click();
    await page.getByRole('textbox', { name: 'Chủ đề bài tập 1 của bài học 1.1' }).fill('fail', { timeout: 60_000 });
    await page.getByRole('button', { name: 'Tạo bài tập' }).click();

    await expect(page.getByRole('button', { name: 'Soạn lại 1 bài lỗi' })).toBeVisible({ timeout: 60_000 });
    await page.getByRole('button', { name: 'Soạn lại 1 bài lỗi' }).click();
    // Chạy lại xong vẫn lỗi (chủ đề "fail"), bài đã soạn được giữ.
    await expect(page.getByRole('button', { name: 'Soạn lại 1 bài lỗi' })).toBeVisible({ timeout: 60_000 });
    await page.getByRole('button', { name: 'Thêm vào khoá' }).click();
    await expect(page).toHaveURL(courseUrl);
    await expect(page.getByRole('heading', { name: 'Chặng 2 · Chương 1' })).toBeVisible();

    // Thêm bài vào một chương có sẵn: quy mô chỉ còn hai ô.
    await page.getByRole('link', { name: 'Soạn thêm bằng AI' }).click();
    await page.getByLabel('Thêm vào đâu').selectOption({ index: 1 });
    await expect(page.getByRole('spinbutton', { name: 'Số chương' })).toBeHidden();
    await expect(page.getByText('Dự kiến 1 chương', { exact: false })).toBeVisible();
    await page.screenshot({ path: 'e2e/.results/ai-append-form.png', fullPage: true });
  } finally {
    setSetting('ai.enabled', enabled);
  }
});
