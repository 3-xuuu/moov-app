import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('giáo viên đặt vai trò thi chứng chỉ, luật thi và luật bốc; lưu bảng giờ không làm mất chúng', async ({ page }) => {
  test.setTimeout(120_000);
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Sân khấu Khối' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Chặng 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Thi chứng chỉ', kind: 'EXAM' });
  const lessonId = withLesson.modules[0].lessons[0].id;
  const mcq = { prompt: [{ type: 'TEXT', markdown: 'q' }], options: [{ id: 'a', text: 'A', correct: true }, { id: 'b', text: 'B' }] };
  for (const title of ['Câu 1', 'Câu 2', 'Câu 3']) {
    await post(`/courses/${course.id}/lessons/${lessonId}/activities`, { type: 'MCQ', title, points: 1, content: mcq });
  }

  await page.goto(adminUrl(center.slug, `/courses/${course.id}/exams/${lessonId}`));
  await page.getByLabel('Vai trò của đề').selectOption('CERT');
  // Điểm đạt để trống: dùng mặc định của nền tảng khi lưu.
  // Luật bốc theo nhóm (Nhóm 12): chọn cách bốc trước, rồi mới có ô thẻ nhóm của từng câu.
  await page.getByLabel('Cách bốc đề').selectOption('TAGS');
  await page.getByLabel('Thẻ nhóm của câu 1').fill('de');
  await page.getByLabel('Thẻ nhóm của câu 2').fill('de');
  await page.getByLabel('Thẻ nhóm của câu 3').fill('de');
  await page.getByText('trên 3 câu').locator('xpath=preceding-sibling::input').fill('2');
  await page.getByRole('button', { name: 'Lưu vai trò, luật thi và cách bốc' }).click();
  await expect(page.getByText('Đã lưu vai trò, luật thi và luật bốc.')).toBeVisible();

  const url = `${origin}/api/admin/courses/${course.id}/lessons/${lessonId}/exam-config`;
  let config = await (await page.request.get(url)).json();
  expect(config.role).toBe('CERT');
  // Đề chứng chỉ luôn đòi xong cả khoá (server kiểm), nên luật không mang mức bài hay thi thử.
  expect(config.rules).toMatchObject({ passScore: 70, maxAttempts: 3, waitHours: 24, minLessonsDone: null, requiresMock: false });
  expect(config.draw.rules).toEqual([{ tag: 'de', count: 2 }]);
  expect(Object.keys(config.draw.tags)).toHaveLength(3);

  // Bảng giờ và thang điểm (ExamConfigPanel) lưu đè cả cấu hình: vai trò, luật và bốc phải còn nguyên. Đề không có phần nên panel đó chỉ hiện lời nhắn;
  // gọi thẳng api bằng đúng thân mà panel gửi (sections, scoreScale, scoreTable cộng vai trò, luật, bốc đang lưu).
  const res = await page.request.put(url, { headers: { Origin: origin }, data: { sections: [], scoreScale: 'NONE', scoreTable: {}, role: config.role, rules: config.rules, draw: config.draw } });
  expect(res.ok()).toBeTruthy();
  config = await (await page.request.get(url)).json();
  expect(config.role).toBe('CERT');
  expect(config.draw.rules).toEqual([{ tag: 'de', count: 2 }]);

  // Bỏ vai trò rồi lưu: vai trò mất, nhưng luật thi giữ nguyên vì từ Nhóm 12 luật áp cho MỌI đề, không cần vai trò.
  await page.reload();
  await page.getByLabel('Vai trò của đề').selectOption('');
  await page.getByRole('button', { name: 'Lưu vai trò, luật thi và cách bốc' }).click();
  await expect(page.getByText('Đã lưu vai trò, luật thi và luật bốc.')).toBeVisible();
  config = await (await page.request.get(url)).json();
  expect(config.role ?? null).toBeNull();
  expect(config.rules).toMatchObject({ passMode: 'PERCENT', passScore: 70, maxAttempts: 3 });
});
