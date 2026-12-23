import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * Soạn lại bài lỗi với dạng khác (nguồn không hợp dạng cũ). Job giả lập bằng `page.route`: cổng AI giả của dev không cho một bài hỏng giữa các bài khác.
 * Luật dạng nào được đổi và chuyện bài thật sự ra dạng mới là việc của api (`StudioIT`, `StudioCourseIT`); ở đây kiểm màn hình gửi đúng gì.
 */
const status = { available: true, maxItems: 5, sourceMaxChars: 20000, courseMaxActivities: 100 };
const TYPES = ['FILL_BLANK', 'MATCH', 'MCQ', 'ORDER'];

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

/** Bắt mọi lời gọi soạn lại của job và trả 202. */
async function captureRetries(page: Page, jobId: string) {
  const sent: unknown[] = [];
  await page.route(`**/api/admin/ai/jobs/${jobId}/retry`, (route) => {
    sent.push(route.request().postDataJSON());
    return route.fulfill({ status: 202 });
  });
  return sent;
}

const noSideScroll = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth);

test('AI soạn bài tập: thấy lý do từng bài lỗi, đổi dạng rồi soạn lại một bài hay mọi bài', async ({ page }, testInfo) => {
  const { center, courseId, lessonId } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  const job = {
    id: jobId,
    courseId,
    lessonId,
    status: 'DONE',
    total: 4,
    drafts: [{ index: 0, type: 'MCQ', title: 'Chọn màu đúng', points: 1, section: null, content: {} }],
    failed: [
      { index: 1, type: 'MATCH', errorCode: 'ACTIVITY_GENERATION_INVALID', retryable: true, retryTypes: TYPES },
      { index: 2, type: 'ORDER', errorCode: 'SOURCE_NO_CONTENT', retryable: true, retryTypes: TYPES },
      { index: 3, type: 'MCQ', errorCode: 'UPSTREAM_ERROR', retryable: false, retryTypes: [] },
    ],
    errorCode: null,
  };
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/jobs/${jobId}`, (route) => route.fulfill({ json: job }));
  const sent = await captureRetries(page, jobId);
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${lessonId}/ai?job=${jobId}`));

  const list = page.getByRole('list', { name: 'Các bài AI không soạn được' });
  await expect(list.getByRole('listitem')).toHaveCount(3);
  await expect(list.getByText('Nguồn không có đủ nội dung để AI soạn bài.', { exact: false })).toBeVisible();
  // Bài hết lượt soạn lại: chỉ còn lý do, không có ô đổi dạng.
  await expect(list.getByRole('listitem').nth(2).getByRole('combobox')).toHaveCount(0);

  const first = list.getByRole('listitem').nth(0);
  await expect(first.getByRole('combobox')).toHaveValue('MATCH');
  await expect(first.getByRole('option')).toHaveCount(4);
  await first.getByRole('combobox').selectOption('MCQ');
  await page.screenshot({ path: testInfo.outputPath('retry-type-lesson.png'), fullPage: true });
  await first.getByRole('button', { name: /^Soạn lại/ }).click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0]).toEqual({ items: [1], types: { 1: 'MCQ' } });

  // Không đổi dạng thì không gửi `types`; soạn lại hết thì chỉ kèm bài đã đổi.
  await list.getByRole('listitem').nth(1).getByRole('button', { name: /^Soạn lại/ }).click();
  await expect.poll(() => sent.length).toBe(2);
  expect(sent[1]).toEqual({ items: [2] });
  await page.getByRole('button', { name: 'Soạn lại 2 bài lỗi' }).click();
  await expect.poll(() => sent.length).toBe(3);
  expect(sent[2]).toEqual({ types: { 1: 'MCQ' } });

  await page.setViewportSize({ width: 360, height: 740 });
  expect(await noSideScroll(page)).toBe(true);
});

test('AI tạo cả khoá: đổi dạng của một bài lỗi rồi soạn lại', async ({ page }, testInfo) => {
  const { center } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  const item = (index: number, extra: object) => ({ index, module: 0, lesson: 0, type: 'MATCH', title: `Câu ${index + 1}`, status: 'DONE', errorCode: null, retryable: false, retryTypes: [], ...extra });
  const job = {
    id: jobId,
    kind: 'COURSE',
    status: 'DONE',
    outline: null,
    structure: { modules: [{ title: 'Chương 1', lessons: [{ title: 'Bài 1' }] }] },
    total: 2,
    done: 1,
    failed: 1,
    items: [item(0, {}), item(1, { status: 'FAILED', errorCode: 'ACTIVITY_GENERATION_INVALID', retryable: true, retryTypes: TYPES })],
    sourceCourseId: null,
    targetLanguage: null,
    titles: 0,
    titlesDone: 0,
    courseId: null,
    errorCode: null,
  };
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/course-jobs/${jobId}`, (route) => route.fulfill({ json: job }));
  const sent = await captureRetries(page, jobId);
  await page.goto(adminUrl(center.slug, `/courses/new/ai?job=${jobId}`));

  const type = page.getByRole('combobox', { name: 'Đổi dạng bài: Câu 2' });
  await expect(type).toHaveValue('MATCH');
  await expect(page.getByRole('combobox', { name: /^Đổi dạng bài/ })).toHaveCount(1);
  await type.selectOption('ORDER');
  await page.screenshot({ path: testInfo.outputPath('retry-type-course.png'), fullPage: true });
  await page.getByRole('button', { name: 'Soạn lại bài Câu 2' }).click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0]).toEqual({ items: [1], types: { 1: 'ORDER' } });

  await page.setViewportSize({ width: 360, height: 740 });
  expect(await noSideScroll(page)).toBe(true);
});

test('AI tạo cả khoá: mọi bài đều hỏng vì dạng bài thì gợi ý chọn dạng khác, không có nút soạn lại', async ({ page }) => {
  const { center } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  const job = {
    id: jobId,
    kind: 'COURSE',
    status: 'FAILED',
    outline: null,
    structure: { modules: [{ title: 'Chương 1', lessons: [{ title: 'Bài 1' }] }] },
    total: 1,
    done: 0,
    failed: 1,
    items: [{ index: 0, module: 0, lesson: 0, type: 'MATCH', title: 'Câu 1', status: 'FAILED', errorCode: 'ACTIVITY_GENERATION_INVALID', retryable: false, retryTypes: [] }],
    sourceCourseId: null,
    targetLanguage: null,
    titles: 0,
    titlesDone: 0,
    courseId: null,
    errorCode: 'ACTIVITY_GENERATION_INVALID',
  };
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/course-jobs/${jobId}`, (route) => route.fulfill({ json: job }));
  await page.goto(adminUrl(center.slug, `/courses/new/ai?job=${jobId}`));
  await expect(page.getByText('Bạn cũng có thể lập dàn bài mới và chọn dạng bài khác.')).toBeVisible();
  await expect(page.getByRole('button', { name: /^Soạn lại/ })).toHaveCount(0);
});
