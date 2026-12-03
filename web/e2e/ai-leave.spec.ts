import { expect, test } from '@playwright/test';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

/**
 * AI đang chạy (sinh bài, dịch) thì không được rời trang: hỏi lại, ở lại thì job chạy tiếp, rời thì gọi dừng job. Giả lập job RUNNING bằng `page.route` (không cần AI thật, không phụ thuộc
 * việc job xong nhanh hay chậm).
 */
test('AI đang dịch: bấm link rời trang thì hỏi lại; ở lại không dừng job, rời thì dừng job', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const created = await page.request.post(`${origin}/api/admin/courses`, { headers: { Origin: origin }, data: { title: 'Khoá dịch thử' } });
  expect(created.ok()).toBeTruthy();
  const course = (await created.json()).id as string;
  const jobId = crypto.randomUUID();

  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: { available: true, maxItems: 5, sourceMaxChars: 20000, courseMaxActivities: 100 } }));
  await page.route(`**/api/admin/ai/course-jobs/${jobId}`, (route) =>
    route.fulfill({
      json: { id: jobId, kind: 'TRANSLATE', status: 'RUNNING', outline: null, structure: null, total: 4, done: 1, failed: 0, items: [], sourceCourseId: course, targetLanguage: 'vi', courseId: null, errorCode: null },
    }),
  );
  const cancels: string[] = [];
  await page.route('**/api/admin/ai/jobs/*/cancel', (route) => {
    cancels.push(route.request().url());
    return route.fulfill({ status: 204 });
  });

  await page.goto(adminUrl(center.slug, `/courses/${course}/translate?job=${jobId}`));
  await expect(page.getByText(/AI đang dịch/)).toBeVisible();
  const here = page.url();

  // Bấm link nội bộ, ở lại: không đi đâu, không gọi dừng job.
  let message = '';
  page.once('dialog', (dialog) => {
    message = dialog.message();
    void dialog.dismiss();
  });
  await page.getByRole('navigation', { name: 'Đường dẫn' }).getByRole('link', { name: 'Khoá học & Studio' }).click();
  await expect.poll(() => message).toContain('AI đang làm việc');
  expect(page.url()).toBe(here);
  expect(cancels).toHaveLength(0);

  // Đồng ý rời: sang trang đích và job bị dừng.
  const stopped = page.waitForRequest((request) => request.method() === 'POST' && request.url().includes('/cancel'));
  page.once('dialog', (dialog) => void dialog.accept());
  await page.getByRole('navigation', { name: 'Đường dẫn' }).getByRole('link', { name: 'Khoá học & Studio' }).click();
  await stopped;
  await expect(page).toHaveURL(/\/admin\/courses$/);
  expect(cancels).toHaveLength(1);
  expect(cancels[0]).toContain(`/jobs/${jobId}/cancel`);
});
