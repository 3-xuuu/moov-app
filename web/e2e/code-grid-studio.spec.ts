import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

function nextSave(page: Page, method: 'POST' | 'PUT') {
  return page.waitForResponse((res) => res.request().method() === method && /\/api\/admin\/courses\/[^/]+\/(lessons\/[^/]+\/activities|activities\/[0-9a-f-]{36})$/.test(res.url()) && res.ok());
}

test('giáo viên soạn bài lập trình Robot: lưới, khối cho phép, lời giải mẫu chạy thử; bài không giải được thì chưa lưu', async ({ page, isMobile }, testInfo) => {
  test.setTimeout(90_000);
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
  const course = await post('/courses', { title: 'Lập trình Scratch cơ bản' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Màn 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Robot đi bộ', kind: 'STANDARD' });
  const lessonId = withLesson.modules[0].lessons[0].id;
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/lessons/${lessonId}`));
  await show('Bài tập');

  // Loại mới có trong bảng Khối; bài mới đã có lưới mẫu giải được nên điền tên là tự lưu.
  await page.getByRole('button', { name: 'Lập trình Robot', exact: true }).click();
  await show('Thuộc tính');
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Lập trình Robot' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('Đi tới đích');
  await page.getByLabel('Nội dung chữ').fill('Giúp Robot đi tới lá cờ.');
  const created = nextSave(page, 'POST');
  await created;
  await expect(page.getByText('Đã lưu nháp', { exact: false })).toBeVisible();

  // Lời giải mẫu chạy được: 3 sao, về đích.
  await page.getByRole('button', { name: 'Chạy thử lời giải mẫu' }).click();
  await expect(page.getByText('Robot đã về đích!')).toBeVisible();
  await page.screenshot({ path: testInfo.outputPath('code-grid-studio.png'), fullPage: true });

  // Đặt thêm một xu lên lưới: lời giải mẫu không nhặt xu nên chưa giải trọn bài => báo lỗi, không lưu đè.
  await page.getByRole('radio', { name: 'Xu', exact: true }).click();
  const grid = page.getByRole('img', { name: /Lưới 5 cột 4 hàng/ });
  const box = (await grid.boundingBox())!;
  await page.mouse.click(box.x + box.width * 0.5 + 4, box.y + box.height * 0.125);
  await expect(page.getByText(/Lời giải mẫu chưa giải được bài/)).toBeVisible();

  // Gỡ xu về cỏ: hợp lệ lại, tự lưu.
  await page.getByRole('radio', { name: 'Cỏ', exact: true }).click();
  const saved = nextSave(page, 'PUT');
  await page.mouse.click(box.x + box.width * 0.5 + 4, box.y + box.height * 0.125);
  await saved;

  // Dữ liệu lưu ở api đúng hình dạng (lời giải mẫu còn trong bản của Studio).
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  const id = tree.modules[0].lessons[0].activities[0].id;
  const stored = await (await page.request.get(`${origin}/api/admin/courses/${course.id}/activities/${id}`)).json();
  expect(stored.type).toBe('CODE_GRID');
  expect(stored.content.rows).toEqual(['>...*', '.....', '.....', '.....']);
  expect(stored.content.sampleSolution[0].type).toBe('REPEAT');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
