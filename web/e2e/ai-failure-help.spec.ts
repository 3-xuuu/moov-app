import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * AI không soạn được bài: câu báo theo lý do và các nút đi tiếp (ai-service 23/12). Job giả lập bằng `page.route` vì cổng AI giả của dev không trả lý do;
 * luật soạn lại là việc của api (`StudioIT`, `StudioCourseIT`), ở đây kiểm màn hình hiện gì và gửi đúng gì.
 */
const status = { available: true, maxItems: 5, sourceMaxChars: 20000, courseMaxActivities: 100 };
const TYPES = ['FILL_BLANK', 'MATCH', 'MCQ', 'ORDER'];
const TOPICS = ['Phép nhân với 2, 5 và 10', 'Đo độ dài bằng cm'];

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

async function captureRetries(page: Page, jobId: string) {
  const sent: unknown[] = [];
  await page.route(`**/api/admin/ai/jobs/${jobId}/retry`, (route) => {
    sent.push(route.request().postDataJSON());
    return route.fulfill({ status: 202 });
  });
  return sent;
}

const noSideScroll = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth);

const offTopic = { errorCode: 'SOURCE_NO_CONTENT', errorReason: 'TOPIC_NOT_IN_SOURCE', retryTypes: [], suggestedTypes: [], suggestedTopics: TOPICS };
const badType = { errorCode: 'ACTIVITY_GENERATION_INVALID', errorReason: 'TYPE_FAILED', retryTypes: TYPES, suggestedTypes: ['MCQ'], suggestedTopics: [] };

test('AI soạn bài tập: mỗi lý do có câu báo và nút riêng', async ({ page }, testInfo) => {
  const { center, courseId, lessonId } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  const job = {
    id: jobId,
    courseId,
    lessonId,
    status: 'DONE',
    total: 5,
    drafts: [{ index: 0, type: 'MCQ', title: 'Chọn màu đúng', points: 1, section: null, content: {} }],
    failed: [
      { index: 1, type: 'MATCH', retryable: true, ...offTopic },
      { index: 2, type: 'ORDER', retryable: true, ...badType },
      { index: 3, type: 'MCQ', errorCode: 'SOURCE_NO_CONTENT', errorReason: 'SOURCE_EMPTY', retryable: false, retryTypes: [], suggestedTypes: [], suggestedTopics: [] },
      // Hết lượt soạn lại: câu báo mời đổi dạng nhưng không còn nút, phải nói rõ.
      { index: 4, type: 'ORDER', retryable: false, ...badType, retryTypes: [], suggestedTypes: [] },
    ],
    errorCode: null,
  };
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/jobs/${jobId}`, (route) => route.fulfill({ json: job }));
  const sent = await captureRetries(page, jobId);
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${lessonId}/ai?job=${jobId}`));

  const rows = page.getByRole('list', { name: 'Các bài AI không soạn được' }).getByRole('listitem');
  await expect(rows).toHaveCount(4);
  await expect(rows.nth(3).getByText('Bài này không soạn lại được nữa', { exact: false })).toBeVisible();
  await expect(page.getByText('Bài này không soạn lại được nữa', { exact: false })).toHaveCount(1);
  // Tài liệu không nói về chủ đề: không mời đổi dạng hay soạn lại y nguyên.
  await expect(rows.nth(0).getByText('không nói về chủ đề đã chọn', { exact: false })).toBeVisible();
  await expect(rows.nth(0).getByRole('combobox')).toHaveCount(0);
  await expect(rows.nth(0).getByRole('button', { name: /^Soạn lại/ })).toHaveCount(0);
  await expect(rows.nth(0).getByRole('button')).toHaveCount(3);
  await expect(rows.nth(2).getByText('Tài liệu không có nội dung dạy được', { exact: false })).toBeVisible();
  await expect(rows.nth(2).getByRole('button')).toHaveCount(0);
  await page.screenshot({ path: testInfo.outputPath('failure-help-lesson.png'), fullPage: true });

  await rows.nth(0).getByRole('button', { name: /^Soạn về: Đo độ dài/ }).click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0]).toEqual({ items: [1], topics: { 1: TOPICS[1] } });
  await rows.nth(0).getByRole('button', { name: /^Soạn không dùng tài liệu/ }).click();
  await expect.poll(() => sent.length).toBe(2);
  expect(sent[1]).toEqual({ items: [1], dropSource: [1] });
  await rows.nth(1).getByRole('button', { name: /^Đổi sang/ }).click();
  await expect.poll(() => sent.length).toBe(3);
  expect(sent[2]).toEqual({ items: [2], types: { 2: 'MCQ' } });
  // "Soạn lại mọi bài lỗi" không tính bài phải đổi chủ đề.
  await expect(page.getByRole('button', { name: 'Soạn lại 1 bài lỗi' })).toBeVisible();

  await page.setViewportSize({ width: 360, height: 740 });
  expect(await noSideScroll(page)).toBe(true);
  await page.screenshot({ path: testInfo.outputPath('failure-help-lesson-360.png'), fullPage: true });
});

test('AI soạn bài tập: cả lượt hỏng thì bấm chủ đề gợi ý để điền vào ô chủ đề', async ({ page }, testInfo) => {
  const { center, courseId, lessonId } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  // Bài đầu hỏng vì lý do khác: có nút chủ đề thì câu báo vẫn phải nói về chủ đề.
  const empty = { errorCode: 'SOURCE_NO_CONTENT', errorReason: 'SOURCE_EMPTY', retryTypes: [], suggestedTypes: [], suggestedTopics: [] };
  const job = { id: jobId, courseId, lessonId, status: 'FAILED', total: 2, drafts: [], failed: [{ index: 0, type: 'MCQ', retryable: false, ...empty }, { index: 1, type: 'MCQ', retryable: false, ...offTopic }], errorCode: 'SOURCE_NO_CONTENT' };
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/jobs/${jobId}`, (route) => route.fulfill({ json: job }));
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${lessonId}/ai?job=${jobId}`));

  await expect(page.getByText('không nói về chủ đề đã chọn', { exact: false })).toBeVisible();
  await page.getByRole('button', { name: `Dùng chủ đề: ${TOPICS[0]}` }).click();
  await expect(page.getByRole('textbox', { name: 'Chủ đề' })).toHaveValue(TOPICS[0]);
  await expect(page.getByRole('textbox', { name: 'Chủ đề' })).toBeFocused();
  // Mở lại từ link `?job=` thì form không còn tài liệu: nhắc trước khi tạo lượt không dùng nó.
  await expect(page.getByText('Form đang không có tài liệu', { exact: false })).toBeVisible();
  await page.getByRole('textbox', { name: 'Hoặc dán nội dung bài đọc' }).fill('Phép nhân');
  await expect(page.getByText('Form đang không có tài liệu', { exact: false })).toHaveCount(0);
  await page.screenshot({ path: testInfo.outputPath('failure-help-failed.png'), fullPage: true });
});

test('AI soạn bài tập: cả lượt hỏng vì dạng bài thì chỉ khuyên đổi dạng một lần', async ({ page }) => {
  const { center, courseId, lessonId } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  const job = { id: jobId, courseId, lessonId, status: 'FAILED', total: 1, drafts: [], failed: [{ index: 0, type: 'MATCH', retryable: false, ...badType, retryTypes: [], suggestedTypes: [] }], errorCode: 'ACTIVITY_GENERATION_INVALID' };
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/jobs/${jobId}`, (route) => route.fulfill({ json: job }));
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${lessonId}/ai?job=${jobId}`));

  await expect(page.getByText('vẫn chưa qua kiểm tra tự động', { exact: false })).toBeVisible();
  await expect(page.getByText('Bạn cũng có thể đổi dạng bài ở bước 2', { exact: false })).toHaveCount(0);
});

test('AI tạo cả khoá: bài không nói về chủ đề có nút chủ đề và soạn không dùng tài liệu', async ({ page }, testInfo) => {
  const { center } = await lessonOf(page);
  const jobId = crypto.randomUUID();
  const item = (index: number, extra: object) => ({ index, module: 0, lesson: 0, type: 'MATCH', title: `Câu ${index + 1}`, status: 'DONE', errorCode: null, retryable: false, retryTypes: [], errorReason: null, suggestedTypes: [], suggestedTopics: [], ...extra });
  const job = {
    id: jobId,
    kind: 'COURSE',
    status: 'DONE',
    outline: null,
    structure: { modules: [{ title: 'Chương 1', lessons: [{ title: 'Bài 1' }] }] },
    total: 3,
    done: 1,
    failed: 2,
    items: [item(0, {}), item(1, { status: 'FAILED', retryable: true, ...offTopic }), item(2, { status: 'FAILED', retryable: true, ...badType })],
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

  await expect(page.getByRole('button', { name: 'Soạn lại bài Câu 2' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Soạn lại bài Câu 3' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Đổi sang Trắc nghiệm (Câu 3)' })).toBeVisible();
  await page.screenshot({ path: testInfo.outputPath('failure-help-course.png'), fullPage: true });
  await page.getByRole('button', { name: `Soạn về: ${TOPICS[0]} (Câu 2)` }).click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0]).toEqual({ items: [1], topics: { 1: TOPICS[0] } });

  await page.setViewportSize({ width: 360, height: 740 });
  expect(await noSideScroll(page)).toBe(true);
});
