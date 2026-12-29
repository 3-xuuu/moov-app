import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

/** Thêm một chương; có {@code question} thì kèm một bài học có một câu trắc nghiệm (chương có chữ để ra đề). Trả id chương. */
async function addChapter(page: Page, origin: string, course: string, title: string, question: string | null) {
  const headers = { Origin: origin };
  const response = await page.request.post(`${origin}/api/admin/courses/${course}/modules`, { headers, data: { title } });
  expect(response.ok()).toBeTruthy();
  const chapter = ((await response.json()).modules as { id: string; title: string }[]).find((m) => m.title === title)!.id;
  if (!question) return chapter;
  const added = await page.request.post(`${origin}/api/admin/courses/${course}/modules/${chapter}/lessons`, { headers, data: { title: `Bài của ${title}`, kind: 'STANDARD' } });
  expect(added.ok()).toBeTruthy();
  const modules = (await added.json()).modules as { id: string; lessons: { id: string }[] }[];
  const lesson = modules.find((m) => m.id === chapter)!.lessons[0].id;
  const activity = await page.request.post(`${origin}/api/admin/courses/${course}/lessons/${lesson}/activities`, {
    headers,
    data: {
      type: 'MCQ',
      title: 'Câu hỏi',
      content: {
        prompt: [{ type: 'TEXT', markdown: question }],
        options: [{ id: 'a', text: 'Đúng', correct: true }, { id: 'b', text: 'Sai', correct: false }],
        multiple: false,
      },
    },
  });
  expect(activity.ok()).toBeTruthy();
  return chapter;
}

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * AI tạo trọn đề thi (Nhóm 12, lát X). Dùng cổng AI giả của dev: ngân hàng câu theo độ khó, rồi "Tạo đề" dựng một đề nháp vào chương đã chọn và mở màn soạn đề.
 * Cần api dev chạy với `moovapp.ai.mode=fake` (mặc định của profile dev).
 */
test('AI tạo đề: nhập chủ đề, AI soạn ngân hàng câu, tạo đề nháp trong chương', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    const origin = new URL(page.url()).origin;
    const headers = { Origin: origin };
    const created = await page.request.post(`${origin}/api/admin/courses`, { headers, data: { title: 'Khoá có đề AI' } });
    expect(created.ok()).toBeTruthy();
    const course = (await created.json()).id as string;
    const moduleResponse = await page.request.post(`${origin}/api/admin/courses/${course}/modules`, { headers, data: { title: 'Unit 1' } });
    expect(moduleResponse.ok()).toBeTruthy();

    await page.goto(adminUrl(center.slug, `/courses/${course}`));
    await page.getByRole('link', { name: 'Tạo đề thi bằng AI' }).click();
    await expect(page).toHaveURL(new RegExp(`/courses/${course}/ai-exam$`));

    await page.getByRole('textbox', { name: 'Tên đề' }).fill('Kiểm tra giữa kỳ');
    await page.getByRole('textbox', { name: 'Chủ đề' }).fill('Animals');
    await page.getByRole('spinbutton', { name: 'Số câu mỗi lần thi' }).fill('4');
    await expect(page.getByText('AI sẽ soạn 8 câu; mỗi lần thi bốc 4 câu.')).toBeVisible();

    // Tỉ lệ độ khó phải cộng đúng 100: sai thì nút khoá và báo lý do.
    await page.getByRole('spinbutton', { name: 'Khó' }).fill('30');
    await expect(page.getByText('Tỉ lệ độ khó phải cộng lại đúng 100.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'AI soạn đề' })).toBeDisabled();
    await page.getByRole('spinbutton', { name: 'Khó' }).fill('20');
    await expect(page.getByRole('button', { name: 'AI soạn đề' })).toBeEnabled();

    // Đúng số câu thay vì %: số câu đúng tối đa là số câu mỗi lần thi.
    await page.getByRole('combobox', { name: 'Đạt khi' }).selectOption('CORRECT_COUNT');
    await page.getByRole('spinbutton', { name: /Số câu đúng tối thiểu/ }).fill('3');

    await page.getByRole('button', { name: 'AI soạn đề' }).click();
    const create = page.getByRole('button', { name: 'Tạo đề', exact: true });
    await expect(create).toBeVisible({ timeout: 90_000 });
    await expect(page).toHaveURL(/ai-exam\?job=/);

    await create.click();
    await expect(page).toHaveURL(new RegExp(`/courses/${course}/exams/[0-9a-f-]{36}$`), { timeout: 30_000 });

    // Đề nằm trong chương đã chọn, có 8 câu và đúng luật đã đặt.
    const tree = await (await page.request.get(`${origin}/api/admin/courses/${course}`, { headers })).json();
    const lesson = tree.modules[0].lessons[0];
    expect(lesson.kind).toBe('EXAM');
    expect(lesson.activities).toHaveLength(8);
    const lessonId = lesson.id as string;
    const config = await (await page.request.get(`${origin}/api/admin/courses/${course}/lessons/${lessonId}/exam-config`, { headers })).json();
    expect(config.rules.passMode).toBe('CORRECT_COUNT');
    expect(config.rules.passCount).toBe(3);
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('AI tạo đề từ nhiều file: thêm dần, bỏ bớt, file không nhận được nêu tên, không cần nhập chủ đề', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    const origin = new URL(page.url()).origin;
    const headers = { Origin: origin };
    const created = await page.request.post(`${origin}/api/admin/courses`, { headers, data: { title: 'Khoá đề từ file' } });
    expect(created.ok()).toBeTruthy();
    const course = (await created.json()).id as string;
    const moduleResponse = await page.request.post(`${origin}/api/admin/courses/${course}/modules`, { headers, data: { title: 'Unit 1' } });
    expect(moduleResponse.ok()).toBeTruthy();
    await page.goto(adminUrl(center.slug, `/courses/${course}/ai-exam`));

    const picker = page.getByLabel('File tài liệu', { exact: true });
    const doc = (name: string) => ({ name, mimeType: 'text/plain', buffer: Buffer.from(`Animals: cat, dog, bird. ${name}`) });
    await picker.setInputFiles([doc('bai-1.txt'), doc('bai-2.txt')]);
    // Chọn thêm lần nữa: nối vào danh sách, file không nhận được nêu tên, file còn lại vẫn vào.
    await picker.setInputFiles([doc('bai-3.txt'), { name: 'anh.png', mimeType: 'image/png', buffer: Buffer.from('png') }]);
    await expect(page.getByRole('alert').filter({ hasText: 'Không nhận anh.png' })).toBeVisible();
    await expect(page.getByText('3 file')).toBeVisible();
    await page.getByRole('button', { name: 'Bỏ file bai-2.txt' }).click();
    await expect(page.getByText('2 file')).toBeVisible();
    await expect(page.getByText('bai-2.txt')).toHaveCount(0);

    await page.getByRole('textbox', { name: 'Tên đề' }).fill('Đề từ tài liệu');
    await page.getByRole('spinbutton', { name: 'Số câu mỗi lần thi' }).fill('4');
    const sent = page.waitForRequest((request) => request.url().endsWith('/api/admin/ai/exam') && request.method() === 'POST');
    await page.getByRole('button', { name: 'AI soạn đề' }).click();
    expect((await sent).headers()['content-type']).toContain('multipart/form-data');
    await expect(page.getByRole('button', { name: 'Tạo đề', exact: true })).toBeVisible({ timeout: 90_000 });
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('AI tạo đề từ nhiều chương: chọn chương có bài, chương trống không chọn được, đề đặt ở chương cuối đã chọn', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    const origin = new URL(page.url()).origin;
    const headers = { Origin: origin };
    const created = await page.request.post(`${origin}/api/admin/courses`, { headers, data: { title: 'Khoá đề từ chương' } });
    expect(created.ok()).toBeTruthy();
    const course = (await created.json()).id as string;

    const first = await addChapter(page, origin, course, 'Con vật', 'Con nào kêu meo?');
    const second = await addChapter(page, origin, course, 'Hành tinh', 'Hành tinh nào màu đỏ?');
    await addChapter(page, origin, course, 'Chương chưa soạn', null);
    await page.goto(adminUrl(center.slug, `/courses/${course}/ai-exam`));

    await expect(page.getByRole('checkbox', { name: /Chương chưa soạn/ })).toBeDisabled();
    await page.getByRole('button', { name: 'Chọn tất cả' }).click();
    await expect(page.getByRole('checkbox', { name: 'Con vật' })).toBeChecked();
    await expect(page.getByRole('checkbox', { name: 'Hành tinh' })).toBeChecked();
    await expect(page.getByLabel('Đặt đề ở chương')).toHaveValue(second);

    await page.getByRole('textbox', { name: 'Tên đề' }).fill('Đề tổng hợp');
    await page.getByRole('spinbutton', { name: 'Số câu mỗi lần thi' }).fill('4');
    const sent = page.waitForRequest((request) => request.url().endsWith('/api/admin/ai/exam') && request.method() === 'POST');
    await page.getByRole('button', { name: 'AI soạn đề' }).click();
    const body = (await sent).postDataJSON() as { moduleId: string; moduleIds: string[] };
    expect(body.moduleIds).toEqual([first, second]);
    expect(body.moduleId).toBe(second);
    await expect(page.getByRole('button', { name: 'Tạo đề', exact: true })).toBeVisible({ timeout: 90_000 });
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('AI tạo đề chứng chỉ: lấy mọi chương, đặt cuối khoá, mỗi khoá một đề', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    const origin = new URL(page.url()).origin;
    const headers = { Origin: origin };
    const created = await page.request.post(`${origin}/api/admin/courses`, { headers, data: { title: 'Khoá có chứng chỉ' } });
    expect(created.ok()).toBeTruthy();
    const course = (await created.json()).id as string;
    const first = await addChapter(page, origin, course, 'Con vật', 'Con nào kêu meo?');
    const second = await addChapter(page, origin, course, 'Hành tinh', 'Hành tinh nào màu đỏ?');
    await page.goto(adminUrl(center.slug, `/courses/${course}/ai-exam`));

    await page.getByRole('checkbox', { name: 'Đề thi chứng chỉ (bài cuối khoá)' }).check();
    for (const name of ['Con vật', 'Hành tinh']) {
      await expect(page.getByRole('checkbox', { name })).toBeChecked();
      await expect(page.getByRole('checkbox', { name })).toBeDisabled();
    }
    await expect(page.getByLabel('Đặt đề ở chương')).toHaveValue(second);
    await expect(page.getByRole('combobox', { name: 'Đạt khi' })).toHaveCount(0);

    await page.getByRole('textbox', { name: 'Tên đề' }).fill('Thi chứng chỉ');
    await page.getByRole('spinbutton', { name: 'Số câu mỗi lần thi' }).fill('4');
    const sent = page.waitForRequest((request) => request.url().endsWith('/api/admin/ai/exam') && request.method() === 'POST');
    await page.getByRole('button', { name: 'AI soạn đề' }).click();
    const body = (await sent).postDataJSON() as { certificate: boolean; moduleIds: string[]; rules?: unknown };
    expect(body.certificate).toBe(true);
    expect(body.moduleIds).toEqual([first, second]);
    expect(body.rules).toBeUndefined();
    const create = page.getByRole('button', { name: 'Tạo đề', exact: true });
    await expect(create).toBeVisible({ timeout: 90_000 });
    await create.click();
    await expect(page).toHaveURL(new RegExp(`/courses/${course}/exams/[0-9a-f-]{36}$`), { timeout: 30_000 });

    const lessonId = page.url().split('/').at(-1)!;
    const config = await (await page.request.get(`${origin}/api/admin/courses/${course}/lessons/${lessonId}/exam-config`, { headers })).json();
    expect(config.role).toBe('CERT');

    // Tạo đề chứng chỉ thứ hai: bị từ chối kèm câu giải thích.
    await page.goto(adminUrl(center.slug, `/courses/${course}/ai-exam`));
    await page.getByRole('checkbox', { name: 'Đề thi chứng chỉ (bài cuối khoá)' }).check();
    await page.getByRole('textbox', { name: 'Tên đề' }).fill('Đề nữa');
    await page.getByRole('spinbutton', { name: 'Số câu mỗi lần thi' }).fill('4');
    await page.getByRole('button', { name: 'AI soạn đề' }).click();
    await expect(page.getByText('Khoá đã có đề thi chứng chỉ.')).toBeVisible();
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('AI tạo đề chia phần: Nghe, Đọc, Viết, Nói thành một đề có phần', async ({ page }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const center = await ownerOfNewCenter(page);
    const origin = new URL(page.url()).origin;
    const headers = { Origin: origin };
    const created = await page.request.post(`${origin}/api/admin/courses`, { headers, data: { title: 'Khoá tiếng Anh', subject: 'LANGUAGE' } });
    expect(created.ok()).toBeTruthy();
    const course = (await created.json()).id as string;
    expect((await page.request.post(`${origin}/api/admin/courses/${course}/modules`, { headers, data: { title: 'Unit 1' } })).ok()).toBeTruthy();

    await page.goto(adminUrl(center.slug, `/courses/${course}/ai-exam`));
    await page.getByRole('textbox', { name: 'Tên đề' }).fill('Đề bốn kỹ năng');
    await page.getByRole('textbox', { name: 'Chủ đề' }).fill('Animals');
    await page.getByRole('checkbox', { name: /Chia đề theo phần/ }).check();
    for (let n = 1; n <= 5; n++) await expect(page.getByRole('textbox', { name: `Tên phần ${n}` })).toBeVisible();
    await expect(page.getByRole('spinbutton', { name: 'Số câu mỗi lần thi' })).toHaveCount(0);
    await page.screenshot({ path: 'test-results/ai-exam-parts.png', fullPage: true });
    await page.setViewportSize({ width: 390, height: 800 });
    await page.screenshot({ path: 'test-results/ai-exam-parts-phone.png', fullPage: true });
    await page.setViewportSize({ width: 1280, height: 800 });
    await page.getByRole('button', { name: 'AI soạn đề' }).click();
    await expect(page).toHaveURL(/\?job=/);
    await expect(page.getByRole('button', { name: 'Tạo đề', exact: true })).toBeVisible({ timeout: 60_000 });
  } finally {
    setSetting('ai.enabled', enabled);
  }
});
