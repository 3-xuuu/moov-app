import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
let enabled: string;
test.beforeEach(() => {
  resetRateLimits();
  enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
});
test.afterEach(() => setSetting('ai.enabled', enabled));

const TYPES = ['Trắc nghiệm', 'Luyện nói', 'Nói tự do', 'Bài viết', 'Bài nghe'];

async function newCourse(page: Page) {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Tiếng Anh A2' });
  const tree = await post(`/courses/${course.id}/modules`, { title: 'Chương 1' });
  return { center, post, courseId: course.id as string, moduleId: tree.modules[0].id as string };
}

test('bài học thường: AI soạn được luyện nói, nói tự do theo dạng đề và bài viết, rồi lưu vào bài học', async ({ page }, testInfo) => {
  test.setTimeout(120_000);
  const { center, post, courseId, moduleId } = await newCourse(page);
  const tree = await post(`/courses/${courseId}/modules/${moduleId}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  const lessonUrl = adminUrl(center.slug, `/courses/${courseId}/lessons/${tree.modules[0].lessons[0].id}`);
  await page.goto(`${lessonUrl}/ai`);

  const more = (type: string) => page.getByRole('button', { name: `Tăng ${type}`, exact: true });
  // Khoá môn chung: đủ 18 dạng của Studio.
  await expect(page.getByRole('button', { name: /^Tăng / })).toHaveCount(18);
  for (const type of TYPES) await expect(more(type)).toBeVisible();
  await expect(page.getByLabel('Dạng đề nói')).toHaveCount(0);

  await page.getByRole('button', { name: 'Giảm Trắc nghiệm', exact: true }).click({ clickCount: 2 });
  await more('Luyện nói').click();
  await more('Nói tự do').click();
  await more('Bài viết').click();
  await expect(page.getByText('luôn soạn bằng tiếng Anh', { exact: false })).toBeVisible();
  // Chỉ dạng đề không có tranh.
  await expect(page.getByLabel('Dạng đề nói').getByRole('option', { name: /[Tt]ranh/ })).toHaveCount(0);
  await page.getByLabel('Dạng đề nói').selectOption('IELTS_ACADEMIC/IELTS_PART_1');
  await page.getByLabel('Chủ đề (tuỳ chọn)').fill('travel');
  await page.screenshot({ path: testInfo.outputPath('ai-all-types-form.png'), fullPage: true });

  const sent = page.waitForRequest((request) => request.method() === 'POST' && request.url().endsWith('/api/admin/ai/generate'));
  await page.getByRole('button', { name: 'Tạo bài', exact: true }).click();
  expect((await sent).postDataJSON()).toMatchObject({ types: ['FILL_BLANK', 'WRITING', 'SPEAKING', 'TALK'], talkTask: 'IELTS_ACADEMIC/IELTS_PART_1' });

  await expect(page.getByText('I like travel.', { exact: false })).toBeVisible({ timeout: 60_000 });
  await expect(page.getByText('What do you like about travel?')).toBeVisible();
  await expect(page.getByText('Write about travel.')).toBeVisible();
  await page.screenshot({ path: testInfo.outputPath('ai-all-types-drafts.png'), fullPage: true });
  await page.getByRole('button', { name: /^Lưu/ }).click();
  await page.waitForURL(lessonUrl);
  const saved = await (await page.request.get(`${new URL(page.url()).origin}/api/admin/courses/${courseId}`)).json();
  expect(saved.modules[0].lessons[0].activities.map((a: { type: string }) => a.type)).toEqual(['FILL_BLANK', 'WRITING', 'SPEAKING', 'TALK']);
});

test('đề Viết KET là bài học thường: câu email còn trống có nút "AI soạn giúp"', async ({ page }) => {
  test.setTimeout(120_000);
  const { center, post, courseId, moduleId } = await newCourse(page);
  const lesson = await post(`/courses/${courseId}/modules/${moduleId}/lessons/from-practice-template`, { template: 'KET_WRITING', title: 'KET Viết' });
  expect(lesson.kind).toBe('STANDARD');
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${lesson.id}?activity=${lesson.activities[0].id}`));
  await expect(page.getByRole('button', { name: 'Xuất bản', exact: true })).toBeVisible();
  // Điện thoại: ba cột của trình soạn là ba tab.
  const properties = page.getByRole('tab', { name: 'Thuộc tính' });
  if (await properties.isVisible()) await properties.click();
  await page.getByRole('button', { name: 'AI soạn giúp' }).click();
  const compose = page.getByRole('dialog', { name: /AI soạn giúp/ });
  await compose.getByLabel('Chủ đề').fill('a picnic');
  await compose.getByRole('button', { name: 'Soạn đề nháp' }).click();
  await expect(compose.getByRole('radio', { name: /Đề nháp 1/ })).toBeVisible({ timeout: 90_000 });
  await compose.getByRole('button', { name: 'Chèn vào đề' }).click();
  await expect(page.getByRole('button', { name: 'AI soạn giúp' })).toHaveCount(0);
});
