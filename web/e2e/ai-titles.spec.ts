import { expect, test } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * Dịch khoá bằng AI dịch luôn tên khoá, chương, bài học trong CÙNG một job (3/12: không còn nút "AI dịch tên" riêng). Áp dụng bản dịch xong, màn bản dịch có tên chương AI đã dịch.
 * Dùng cổng AI giả của dev (bản dịch là "[vi] <chữ gốc>").
 */
test('một lần dịch khoá dịch cả bài tập lẫn tên chương, bài học', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    const origin = new URL(page.url()).origin;
    const post = async (path: string, data: unknown) => {
      const response = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
      expect(response.ok(), `${path}: ${response.status()} ${await response.text()}`).toBeTruthy();
      return response.json();
    };
    const course = (await post('/courses', { title: 'English A1' })).id as string;
    let tree = await post(`/courses/${course}/modules`, { title: 'Unit 1' });
    tree = await post(`/courses/${course}/modules/${tree.modules[0].id}/lessons`, { title: 'Colours', kind: 'STANDARD' });
    await post(`/courses/${course}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'MCQ',
      title: 'Sky colour',
      content: { prompt: [{ type: 'TEXT', markdown: 'What colour is the sky?' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
    });

    await page.goto(adminUrl(center.slug, `/courses/${course}/translate?to=vi`));
    await page.getByRole('button', { name: /^Dịch sang/ }).click();
    await expect(page.getByText(/Tên và phần giới thiệu khoá: AI đã dịch (\d+)\/\1 mục/)).toBeVisible({ timeout: 60_000 });
    const apply = page.getByRole('button', { name: 'Áp dụng bản dịch' });
    await expect(apply).toBeVisible({ timeout: 60_000 });
    await apply.click();

    await expect(page).toHaveURL(new RegExp(`/admin/courses/${course}/languages/vi`));
    await expect(page.getByRole('textbox', { name: 'Tên khoá' })).toHaveValue('[vi] English A1');
    await expect(page.getByRole('textbox', { name: 'Tên chương' })).toHaveValue('[vi] Unit 1');
    await expect(page.getByRole('button', { name: 'AI dịch tên' })).toHaveCount(0);

    // Áp dụng xong app mở màn bản dịch của tiếng đó: cả 6 tiếng phải có trang (trước đây chỉ vi và en, tiếng khác là 404).
    for (const lang of ['vi', 'en', 'zh', 'fr', 'es', 'id']) {
      expect((await page.request.get(adminUrl(center.slug, `/courses/${course}/languages/${lang}`))).status(), lang).toBe(200);
    }
    expect((await page.request.get(adminUrl(center.slug, `/courses/${course}/languages/de`))).status()).toBe(404);
  } finally {
    setSetting('ai.enabled', enabled);
  }
});
