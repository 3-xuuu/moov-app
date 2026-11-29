import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

function nextSave(page: Page, method: 'POST' | 'PUT') {
  return page.waitForResponse((res) => res.request().method() === method && /\/api\/admin\/courses\/[^/]+\/(lessons\/[^/]+\/activities|activities\/[0-9a-f-]{36})$/.test(res.url()) && res.ok());
}

test('giáo viên soạn bài Xưởng App: dự án mẫu, rubric, và bài không dùng được trong đề thi (A14)', async ({ page, isMobile }, testInfo) => {
  test.setTimeout(120_000);
  const show = async (tab: 'Bài tập' | 'Thuộc tính') => {
    if (isMobile) await page.getByRole('tab', { name: tab }).click();
  };
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Làm app đầu tay' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Bài 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'App đếm', kind: 'STANDARD' });
  const lessonId = withLesson.modules[0].lessons[0].id;
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/lessons/${lessonId}`));
  await show('Bài tập');

  // Loại mới có trong bảng Khối; bài mới đã có dự án mẫu hợp lệ nên điền tên là tự lưu.
  await page.getByRole('button', { name: 'Xưởng App', exact: true }).click();
  await show('Thuộc tính');
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Xưởng App' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('App đếm số');
  await page.getByLabel('Nội dung chữ').fill('Làm app có nút và nhãn.');
  await nextSave(page, 'POST');
  await expect(page.getByText('Đã lưu nháp', { exact: false })).toBeVisible();
  // Trình soạn nằm trong vùng Thuộc tính; cạnh nó còn bản xem trước của học sinh (cùng giao diện), nên mọi thao tác dưới đây giới hạn trong vùng này.
  const editor = page.getByRole('region', { name: /^Thuộc tính · Xưởng App/ });
  await expect(editor.getByText('0 lỗi · 1 cảnh báo')).toBeVisible();

  // Thêm một Hẹn giờ vào dự án mẫu, đòi nó trong rubric và đặt số khối tối thiểu: tự lưu.
  await editor.getByRole('region', { name: 'Thành phần', exact: true }).getByRole('button', { name: 'Hẹn giờ', exact: true }).click();
  await expect(editor.getByRole('button', { name: 'Timer1 Hẹn giờ' })).toBeVisible();
  const saved = nextSave(page, 'PUT');
  await editor.getByRole('group', { name: 'Thành phần bắt buộc' }).getByLabel('Hẹn giờ').check();
  await saved;
  const savedBlocks = nextSave(page, 'PUT');
  await editor.getByLabel('Số khối tối thiểu').fill('5');
  await savedBlocks;
  await page.screenshot({ path: testInfo.outputPath('app-builder-studio.png'), fullPage: true });

  // Dữ liệu lưu ở api đúng hình dạng (dự án mẫu đã chuẩn hoá, rubric đủ).
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  const id = tree.modules[0].lessons[0].activities[0].id;
  const stored = await (await page.request.get(`${origin}/api/admin/courses/${course.id}/activities/${id}`)).json();
  expect(stored.type).toBe('APP_BUILDER');
  expect(stored.content.design.components.map((c: { id: string }) => c.id)).toEqual(['Button1', 'Label1', 'Timer1']);
  expect(stored.content.rubric).toEqual({ requiredComponents: ['Button', 'Label', 'Timer'], requiredEvents: ['Button.Click'], minBlocks: 5 });

  // Đề thi không nhận loại này (api từ chối, bảng Khối của đề thi cũng không có).
  const exam = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Đề thi thử', kind: 'EXAM', timeLimitMinutes: 30 });
  const examLesson = exam.modules[0].lessons.find((l: { kind: string }) => l.kind === 'EXAM').id;
  const refused = await page.request.post(`${origin}/api/admin/courses/${course.id}/lessons/${examLesson}/activities`, {
    headers: { Origin: origin },
    data: { type: 'APP_BUILDER', title: 'x', content: stored.content },
  });
  expect(refused.status()).toBe(400);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
