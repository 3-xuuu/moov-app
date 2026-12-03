import { expect, test } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * "AI dịch tên" ở màn bản dịch: AI điền các ô tên còn trống ngay trên form (không mount lại với dữ liệu cũ), ô giáo viên đã gõ giữ nguyên và thông báo kết quả còn đó. Dùng cổng AI giả của dev
 * (bản dịch là "[vi] <chữ gốc>").
 */
test('AI dịch tên điền ô trống, giữ ô đã gõ và giữ thông báo kết quả', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    const origin = new URL(page.url()).origin;
    const post = async (path: string, data: unknown) => {
      const response = await page.request.post(`${origin}${path}`, { headers: { Origin: origin }, data });
      expect(response.ok(), path).toBeTruthy();
      return response.json();
    };
    const course = (await post('/api/admin/courses', { title: 'English A1' })).id as string;
    await post(`/api/admin/courses/${course}/modules`, { title: 'Unit 1' });
    await post(`/api/admin/courses/${course}/languages`, { language: 'vi' });

    await page.goto(adminUrl(center.slug, `/courses/${course}/languages/vi`));
    const courseTitle = page.getByRole('textbox', { name: 'Tên khoá' });
    const moduleTitle = page.getByRole('textbox', { name: 'Tên chương' });
    await expect(courseTitle).toBeVisible();
    // Giáo viên tự gõ tên khoá; tên chương để trống cho AI.
    await courseTitle.fill('Tên khoá tự gõ');
    await page.getByRole('button', { name: 'AI dịch tên' }).click();

    await expect(page.getByText(/AI đã dịch 1 tên/)).toBeVisible({ timeout: 30_000 });
    await expect(moduleTitle).toHaveValue('[vi] Unit 1');
    await expect(courseTitle).toHaveValue('Tên khoá tự gõ');
    // Thông báo kết quả không biến mất sau khi form cập nhật.
    await expect(page.getByText(/AI đã dịch 1 tên/)).toBeVisible();
  } finally {
    setSetting('ai.enabled', enabled);
  }
});
