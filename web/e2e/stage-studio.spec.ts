import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';
import { stageProject } from './sb3';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

function nextSave(page: Page, method: 'POST' | 'PUT') {
  return page.waitForResponse((res) => res.request().method() === method && /\/api\/admin\/courses\/[^/]+\/(lessons\/[^/]+\/activities|activities\/[0-9a-f-]{36})$/.test(res.url()) && res.ok());
}

test('giáo viên soạn bài Sân khấu Khối: đề, dự án mẫu .sb3, tiêu chí, danh sách bài làm; không dùng trong đề thi (S3)', async ({ page, isMobile }, testInfo) => {
  test.setTimeout(150_000);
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
  const course = await post('/courses', { title: 'Lập trình khối', subject: 'CODING' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Bài 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Cho mèo đi', kind: 'STANDARD' });
  const lessonId = withLesson.modules[0].lessons[0].id;
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/lessons/${lessonId}`));
  await show('Bài tập');

  // Loại mới có trong bảng Khối (môn Lập trình gợi ý sẵn); điền tên và đề là tự lưu.
  await page.getByRole('button', { name: 'Sân khấu Khối', exact: true }).click();
  await show('Thuộc tính');
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Sân khấu Khối' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('Cho mèo đi');
  await page.getByLabel('Nội dung chữ').fill('Khi bấm cờ xanh, cho mèo đi 10 bước.');
  await nextSave(page, 'POST');
  const editor = page.getByRole('region', { name: /^Thuộc tính · Sân khấu Khối/ });
  await expect(editor.getByText('Chưa có học sinh nào lưu dự án.')).toBeVisible();

  // Tải dự án mẫu .sb3 (api kiểm file): được chọn ngay.
  const uploaded = page.waitForResponse((res) => res.request().method() === 'POST' && res.url().endsWith('/api/admin/media/projects') && res.ok());
  await editor.getByLabel('Tải dự án .sb3 lên').setInputFiles({ name: 'meo-di.sb3', mimeType: 'application/octet-stream', buffer: stageProject() });
  const media = await (await uploaded).json();
  await expect(editor.getByLabel('Dự án mẫu')).toHaveValue(media.id);

  // Tiêu chí: nhân vật, khối đi, số khối. Mỗi thay đổi tự lưu.
  const savedWith = (match: (rubric: { requiredSprites: string[]; requiredOpcodes: string[]; minBlocks: number }) => boolean) =>
    page.waitForResponse((res) => {
      if (res.request().method() !== 'PUT' || !res.ok() || !/\/api\/admin\/courses\/[^/]+\/activities\/[0-9a-f-]{36}$/.test(res.url())) return false;
      const rubric = res.request().postDataJSON()?.content?.rubric;
      return rubric !== undefined && match(rubric);
    });
  const savedSprite = savedWith((r) => r.requiredSprites.includes('Sprite1'));
  await editor.getByLabel('Nhân vật bắt buộc').fill('Sprite1');
  await savedSprite;
  const savedBlock = savedWith((r) => r.requiredOpcodes.includes('motion_movesteps'));
  await editor.getByRole('group', { name: 'Khối bắt buộc' }).getByLabel('Di chuyển … bước').check();
  await savedBlock;
  const savedBlocks = savedWith((r) => r.minBlocks === 4);
  await editor.getByLabel('Số khối tối thiểu').fill('4');
  await savedBlocks;
  await page.screenshot({ path: testInfo.outputPath('stage-studio.png'), fullPage: true });

  // Dữ liệu ở api đúng hình dạng.
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  const id = tree.modules[0].lessons[0].activities[0].id;
  const stored = await (await page.request.get(`${origin}/api/admin/courses/${course.id}/activities/${id}`)).json();
  expect(stored.type).toBe('BLOCK_STAGE');
  expect(stored.content.starterMediaId).toMatch(/^[0-9a-f-]{36}$/);
  expect(stored.content.rubric).toEqual({ requiredSprites: ['Sprite1'], requiredOpcodes: ['motion_movesteps'], requiredEvents: ['event_whenflagclicked'], minBlocks: 4, minSprites: 0 });

  // Đề thi không nhận loại này.
  const exam = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Đề thi thử', kind: 'EXAM', timeLimitMinutes: 30 });
  const examLesson = exam.modules[0].lessons.find((l: { kind: string }) => l.kind === 'EXAM').id;
  const refused = await page.request.post(`${origin}/api/admin/courses/${course.id}/lessons/${examLesson}/activities`, {
    headers: { Origin: origin },
    data: { type: 'BLOCK_STAGE', title: 'x', content: stored.content },
  });
  expect(refused.status()).toBe(400);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
