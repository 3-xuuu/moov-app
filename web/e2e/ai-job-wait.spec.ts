import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * Khối chờ của AI soạn bài tập (một bài học) và của job cả khoá (soạn bài cả khoá, dịch khoá): vòng quay, tiến độ thật, đồng hồ tính từ `createdAt` của api
 * (nên ở đây đặt `createdAt` cách đây 70 giây và đồng hồ phải chạy từ 1:10, không từ 0:00). Ước tính thời gian còn lại đo tốc độ từ lúc màn hình thấy bài đầu tiên xong, cần thêm 2 bài nữa, và không tính bài giữ nguyên: nên job giả lập đổi dần theo thời gian (api được hỏi lại mỗi 3 giây).
 * Job giả lập bằng `page.route` (cổng AI giả của dev trả ngay, không đủ lâu để xem).
 */
const status = { available: true, maxItems: 5, sourceMaxChars: 20000, courseMaxActivities: 100 };
const secondsAgo = (n: number) => new Date(Date.now() - n * 1000).toISOString();

async function lessonOf(page: Page) {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Khoá thử' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Chương 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  return { center, courseId: course.id as string, lessonId: withLesson.modules[0].lessons[0].id as string };
}

test('AI soạn bài tập: khối chờ có tiến độ thật, bài đã soạn, khung chờ phần còn lại và đồng hồ', async ({ page }, testInfo) => {
  const { center, courseId, lessonId } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  const draft = (index: number, title: string) => ({ index, type: 'MCQ', title, points: 1, section: null, content: {} });
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  const names = ['Chọn màu đúng', 'Chọn con vật', 'Chọn số', 'Chọn hình'];
  let ready = 1;
  await page.route(`**/api/admin/ai/jobs/${jobId}`, (route) =>
    route.fulfill({ json: { id: jobId, courseId, lessonId, status: 'RUNNING', total: 5, drafts: names.slice(0, ready).map((title, i) => draft(i, title)), failed: [], errorCode: null, createdAt: secondsAgo(70) } }),
  );
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${lessonId}/ai?job=${jobId}`));

  const review = page.getByRole('region', { name: 'Duyệt đề xuất' }).or(page.locator('section[aria-labelledby="ai-review"]'));
  await expect(review.getByText('AI đang soạn bài', { exact: true })).toBeVisible();
  await expect(review.getByText('Đã soạn 1/5 bài')).toBeVisible();
  await expect(review.getByRole('progressbar', { name: 'Tiến độ soạn bài' })).toHaveAttribute('aria-valuenow', '1');
  await expect(review.getByText('Chọn màu đúng')).toBeVisible();
  await expect(review.getByText('Đang soạn…')).toHaveCount(1);
  // Đồng hồ từ createdAt (70 giây trước); mới có một bài xong nên chưa ước tính được thời gian còn lại.
  await expect(review.getByText(/Đã chạy 1:\d\d/)).toBeVisible();
  await expect(review.getByText(/còn khoảng/)).toHaveCount(0);

  // Thêm bài xong theo thời gian: sau khi thấy bài đầu và thêm hai bài nữa thì có ước tính, và danh sách có đúng bài đã soạn.
  ready = 2;
  await expect(review.getByText('Đã soạn 2/5 bài')).toBeVisible({ timeout: 15_000 });
  ready = 4;
  await expect(review.getByText('Đã soạn 4/5 bài')).toBeVisible({ timeout: 15_000 });
  await expect(review.getByText('Chọn hình')).toBeVisible();
  await expect(review.getByText(/còn khoảng \d+:\d\d \(ước tính\)/)).toBeVisible({ timeout: 10_000 });
  await page.screenshot({ path: testInfo.outputPath('generate-wait.png'), fullPage: true });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('AI dịch khoá: khối chạy có tiến độ, đồng hồ, ước tính; giai đoạn dịch tên hiện riêng', async ({ page }, testInfo) => {
  const { center, courseId } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  // Bài đầu `kept` bài là KEPT (api đánh dấu ngay, không gọi AI), tiếp theo `done` bài DONE, còn lại PENDING.
  const job = (kept: number, done: number, titlesDone: number) => ({
    id: jobId,
    kind: 'TRANSLATE',
    status: 'RUNNING',
    outline: null,
    structure: { modules: [{ title: 'Chương 1', lessons: [{ title: 'Bài 1' }] }] },
    total: 8,
    done: kept + done,
    failed: 0,
    items: Array.from({ length: 8 }, (_, i) => ({ index: i, module: 0, lesson: 0, type: 'MCQ', title: `Câu ${i + 1}`, status: i < kept ? 'KEPT' : i < kept + done ? 'DONE' : 'PENDING', errorCode: null })),
    sourceCourseId: courseId,
    targetLanguage: 'vi',
    titles: 4,
    titlesDone,
    courseId: null,
    errorCode: null,
    createdAt: secondsAgo(70),
  });
  let current = job(0, 0, 1);
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/course-jobs/${jobId}`, (route) => route.fulfill({ json: current }));
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/translate?job=${jobId}&to=vi`));

  // Chưa có bài nào rời trạng thái chờ nhưng đang dịch tên: nói rõ để thanh 0/8 không trông như đứng yên; chưa ước tính được.
  await expect(page.getByText('AI đang dịch: 0/8 bài')).toBeVisible();
  await expect(page.getByText('Đang dịch tên và phần giới thiệu khoá trước: 1/4.')).toBeVisible();
  await expect(page.getByText(/Đã chạy 1:\d\d/)).toBeVisible();
  await expect(page.getByText(/còn khoảng/)).toHaveCount(0);

  // 3 bài KEPT xong ngay (không tốn AI): hết giai đoạn tên (dù một tên dịch lỗi nên 3/4), và KHÔNG có ước tính nào dựa trên các bài đó.
  current = job(3, 0, 3);
  await expect(page.getByText('AI đang dịch: 3/8 bài')).toBeVisible({ timeout: 15_000 });
  await expect(page.getByText(/Đang dịch tên và phần giới thiệu/)).toHaveCount(0);
  await page.waitForTimeout(3500);
  await expect(page.getByText(/còn khoảng/)).toHaveCount(0);

  // Bài tốn AI xong dần (một rồi ba): có ước tính; vòng quay chỉ ở đúng một bài đang chờ.
  current = job(3, 1, 4);
  await expect(page.getByText('AI đang dịch: 4/8 bài')).toBeVisible({ timeout: 15_000 });
  current = job(3, 3, 4);
  await expect(page.getByText('AI đang dịch: 6/8 bài')).toBeVisible({ timeout: 15_000 });
  await expect(page.getByText(/còn khoảng \d+:\d\d \(ước tính\)/)).toBeVisible({ timeout: 10_000 });
  await page.screenshot({ path: testInfo.outputPath('translate-wait.png'), fullPage: true });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('AI soạn bài tập: job của bài học khác không hiện bài đã soạn của nó ở bài học này', async ({ page }) => {
  const { center, courseId, lessonId } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/jobs/${jobId}`, (route) =>
    route.fulfill({
      json: {
        id: jobId,
        courseId,
        lessonId: crypto.randomUUID(),
        status: 'RUNNING',
        total: 4,
        drafts: [{ index: 0, type: 'MCQ', title: 'Bài của bài học khác', points: 1, section: null, content: {} }],
        failed: [],
        errorCode: null,
        createdAt: secondsAgo(5),
      },
    }),
  );
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${lessonId}/ai?job=${jobId}`));
  const review = page.locator('section[aria-labelledby="ai-review"]');
  await expect(review.getByText('AI đang soạn bài', { exact: true })).toBeVisible();
  await expect(review.getByText('Bài của bài học khác')).toHaveCount(0);
  await expect(review.getByText(/Đã soạn 0\/\d+ bài/)).toBeVisible();
});
