import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

function nextSave(page: Page, method: 'POST' | 'PUT') {
  return page.waitForResponse((res) => res.request().method() === method && /\/api\/admin\/courses\/[^/]+\/(lessons\/[^/]+\/activities|activities\/[0-9a-f-]{36})$/.test(res.url()) && res.ok());
}

test('giáo viên soạn đề IELTS: bài đọc kèm câu con, giờ theo phần, thang điểm và bảng quy đổi', async ({ page, isMobile }, testInfo) => {
  test.setTimeout(120_000);
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'IELTS Academic' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Mock 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'IELTS mock', kind: 'EXAM' });
  const lessonId = withLesson.modules[0].lessons[0].id;
  const mcq = (text: string) => ({ prompt: [{ type: 'TEXT', markdown: text }], options: [{ id: 'a', text: 'A', correct: true }, { id: 'b', text: 'B' }] });
  await post(`/courses/${course.id}/lessons/${lessonId}/activities`, { type: 'MCQ', title: 'L1', section: 'Listening', content: mcq('l') });
  await post(`/courses/${course.id}/lessons/${lessonId}/activities`, { type: 'MCQ', title: 'R1', section: 'Reading', content: mcq('r') });

  // ── Bài đọc kèm câu con trong trình soạn bài học: câu trống thì chưa lưu; đủ thì tự lưu ──
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/lessons/${lessonId}`));
  if (isMobile) await page.getByRole('tab', { name: 'Bài tập' }).click();
  await page.getByRole('button', { name: 'Bài đọc kèm câu hỏi', exact: true }).click();
  if (isMobile) await page.getByRole('tab', { name: 'Thuộc tính' }).click();
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Bài đọc kèm câu hỏi' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('Reading passage 1');
  await page.getByLabel('Nội dung chữ').first().fill('The giraffe is tall.');
  await expect(page.getByText(/Câu 1 chưa có nội dung/)).toBeVisible();
  await page.getByLabel('Nội dung câu hỏi').fill('Which animal is tall?');
  await page.getByLabel('Đáp án A', { exact: true }).fill('Giraffe');
  await page.getByLabel('Đáp án B', { exact: true }).fill('Cat');
  const created = nextSave(page, 'POST');
  await created;
  await expect(page.getByText('Đã lưu nháp', { exact: false })).toBeVisible();
  // Thêm câu True/False/Not Given rồi điền từ.
  await page.getByRole('button', { name: 'Thêm câu hỏi' }).click();
  await page.getByRole('radio', { name: 'True / False / Not Given' }).last().click();
  await page.getByLabel('Nội dung câu hỏi').last().fill('Giraffes live in Asia.');
  await page.getByRole('radio', { name: 'False', exact: true }).click();
  const updated = nextSave(page, 'PUT');
  await updated;
  await page.screenshot({ path: testInfo.outputPath('ielts-passage-editor.png'), fullPage: true });

  const tree = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  const passage = tree.modules[0].lessons[0].activities.find((a: { type: string }) => a.type === 'PASSAGE');
  const stored = await (await page.request.get(`${origin}/api/admin/courses/${course.id}/activities/${passage.id}`)).json();
  expect(stored.content.questions).toHaveLength(2);
  expect(stored.content.questions[0].options[0].correct).toBe(true);
  expect(stored.content.questions[1]).toMatchObject({ kind: 'TFNG', answer: 'FALSE' });

  // ── Giờ theo phần, thang điểm, bảng quy đổi trong màn soạn đề ──
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/exams/${lessonId}`));
  const panel = page.getByRole('region', { name: 'Giờ theo phần và thang điểm' });
  await expect(panel).toBeVisible();
  await panel.getByLabel('Đề chia phần: mỗi phần một đồng hồ riêng').check();
  await panel.getByLabel(/^Listening$/).fill('30');
  await panel.getByLabel(/^Reading$/).fill('60');
  await panel.getByLabel('Thang điểm').selectOption('IELTS_BAND');
  await panel.getByLabel('Bảng quy đổi của phần Listening').fill('0, 0\n10, 4.5\n30, 7.5');
  await panel.getByLabel('Bảng quy đổi của phần Reading').fill('0; 0\n20; 6,0');
  await panel.getByRole('button', { name: 'Lưu cấu hình' }).click();
  await expect(panel.getByText(/Đã lưu/)).toBeVisible();

  const config = await (await page.request.get(`${origin}/api/admin/courses/${course.id}/lessons/${lessonId}/exam-config`)).json();
  expect(config.sections).toEqual([{ name: 'Listening', minutes: 30 }, { name: 'Reading', minutes: 60 }]);
  expect(config.scoreScale).toBe('IELTS_BAND');
  expect(config.scoreTable.Reading).toEqual([{ min: 0, score: 0 }, { min: 20, score: 6 }]);
  // Giờ cả đề là tổng các phần (api đặt khi lưu).
  const after = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  expect(after.modules[0].lessons[0].timeLimitMinutes).toBe(90);

  // Bảng sai (dòng không đủ hai số) báo ngay ở trình duyệt, chưa gửi lên.
  await panel.getByLabel('Bảng quy đổi của phần Reading').fill('0, 0\nabc');
  await panel.getByRole('button', { name: 'Lưu cấu hình' }).click();
  await expect(panel.getByText(/dòng 2 không đúng dạng/)).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
