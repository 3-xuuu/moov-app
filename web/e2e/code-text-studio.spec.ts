import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

function nextSave(page: Page, method: 'POST' | 'PUT') {
  return page.waitForResponse((res) => res.request().method() === method && /\/api\/admin\/courses\/[^/]+\/(lessons\/[^/]+\/activities|activities\/[0-9a-f-]{36})$/.test(res.url()) && res.ok());
}

test('giáo viên soạn bài lập trình Python: bài chỉ lưu khi lời giải mẫu chạy đúng hết bộ test (A13)', async ({ page, isMobile }, testInfo) => {
  test.setTimeout(240_000);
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
  const course = await post('/courses', { title: 'Python cơ bản' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Bài 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Cộng hai số', kind: 'STANDARD' });
  const lessonId = withLesson.modules[0].lessons[0].id;
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/lessons/${lessonId}`));
  await show('Bài tập');

  await page.getByRole('button', { name: 'Lập trình Python, JavaScript', exact: true }).click();
  await show('Thuộc tính');
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Lập trình Python, JavaScript' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('Cộng hai số');
  await page.getByLabel('Nội dung chữ').fill('Đọc hai số nguyên rồi in tổng.');
  // Chưa chạy lời giải mẫu thì chưa lưu được.
  await expect(page.getByText(/Hãy bấm "Chạy lời giải mẫu"/)).toBeVisible();
  await expect(page.getByText('Chưa kiểm: chạy lời giải mẫu')).toBeVisible();

  // Điền đầu ra mong đợi từ lời giải mẫu: bộ test qua theo định nghĩa, bài tự lưu.
  const created = nextSave(page, 'POST');
  await page.getByRole('button', { name: 'Điền đầu ra mong đợi từ lời giải mẫu' }).click();
  await created;
  await expect(page.getByText('Lời giải mẫu đã qua hết bộ test.').first()).toBeVisible({ timeout: 120_000 });
  await page.screenshot({ path: testInfo.outputPath('code-text-studio.png'), fullPage: true });

  // Sửa lời giải mẫu thành sai: dấu "đã kiểm" mất, báo lỗi; chạy lại thì báo test trượt.
  const solution = page.getByRole('textbox', { name: 'Lời giải mẫu', exact: true });
  await solution.click();
  await page.keyboard.press('ControlOrMeta+A');
  await page.keyboard.insertText('print(0)');
  await expect(page.getByText(/Hãy bấm "Chạy lời giải mẫu"/)).toBeVisible();
  await page.getByRole('button', { name: 'Chạy lời giải mẫu', exact: true }).click();
  await expect(page.getByText('Lời giải mẫu chưa đúng test này.').first()).toBeVisible({ timeout: 60_000 });
  await expect(page.getByText(/Hãy bấm "Chạy lời giải mẫu"/)).toBeVisible();

  // Dữ liệu lưu ở api: bản đã kiểm (lời giải đúng), không phải bản sai.
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  const id = tree.modules[0].lessons[0].activities[0].id;
  const stored = await (await page.request.get(`${origin}/api/admin/courses/${course.id}/activities/${id}`)).json();
  expect(stored.type).toBe('CODE_TEXT');
  expect(stored.content.sampleSolution).toContain('a + b');
  expect(stored.content.tests).toHaveLength(2);
  expect(stored.content.tests[0].expected).toBe('5');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
