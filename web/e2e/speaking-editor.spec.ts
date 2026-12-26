import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

function nextSave(page: Page, method: 'POST' | 'PUT') {
  return page.waitForResponse((res) => res.request().method() === method && /\/api\/admin\/courses\/[^/]+\/(lessons\/[^/]+\/activities|activities\/[0-9a-f-]{36})$/.test(res.url()) && res.ok());
}

test('giáo viên soạn bài luyện nói và bật Auto-Hint cho trắc nghiệm', async ({ page, isMobile }) => {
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
  const course = await post('/courses', { title: 'Cambridge Starters' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  const lessonId = withLesson.modules[0].lessons[0].id;
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/lessons/${lessonId}`));
  await show('Bài tập');

  // ── Luyện nói: câu trống thì chưa lưu; có câu thì tự lưu ──
  await page.getByRole('button', { name: 'Luyện nói', exact: true }).click();
  await show('Thuộc tính');
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Luyện nói' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('Đọc to');
  await expect(page.getByText(/Câu 1 của bài luyện nói còn trống/)).toBeVisible();
  const created = nextSave(page, 'POST');
  await page.getByLabel('Câu hoặc đoạn học sinh đọc').fill('The giraffe is tall');
  await created;
  await expect(page.getByText('Đã lưu nháp', { exact: false })).toBeVisible();
  // Luyện nói không có Auto-Hint (chỉ trắc nghiệm, điền từ, đáp số).
  await expect(page.getByRole('switch', { name: /Gợi ý AI/ })).toHaveCount(0);

  const tree = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  const speakingId = tree.modules[0].lessons[0].activities[0].id;
  const speaking = await (await page.request.get(`${origin}/api/admin/courses/${course.id}/activities/${speakingId}`)).json();
  expect(speaking.type).toBe('SPEAKING');
  expect(speaking.content.sentences[0].text).toBe('The giraffe is tall');

  // ── Trắc nghiệm: bật Auto-Hint rồi tự lưu ──
  await show('Bài tập');
  await page.getByRole('button', { name: 'Trắc nghiệm', exact: true }).click();
  await show('Thuộc tính');
  await page.getByLabel('Tên bài tập').fill('Con mèo');
  await page.getByLabel('Nội dung chữ').fill('Con mèo tiếng Anh là gì?');
  await page.getByLabel('Nội dung đáp án').nth(0).fill('cat');
  await page.getByLabel('Nội dung đáp án').nth(1).fill('dog');
  await expect(page.getByText('Đã lưu nháp', { exact: false })).toBeVisible();
  const toggled = nextSave(page, 'PUT');
  await page.getByRole('switch', { name: /Gợi ý AI/ }).click();
  await toggled;
  const after = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  const mcq = after.modules[0].lessons[0].activities.find((a: { type: string }) => a.type === 'MCQ');
  expect(mcq.hintEnabled).toBe(true);
});

/** Trung tâm mới, mở bài học trống ở trình soạn và thêm một bài Luyện nói có một câu. */
async function newSpeakingActivity(page: Page, isMobile: boolean) {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Cambridge Starters' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/lessons/${withLesson.modules[0].lessons[0].id}`));
  if (isMobile) await page.getByRole('tab', { name: 'Bài tập' }).click();
  await page.getByRole('button', { name: 'Luyện nói', exact: true }).click();
  if (isMobile) await page.getByRole('tab', { name: 'Thuộc tính' }).click();
  await page.getByLabel('Câu hoặc đoạn học sinh đọc').fill('The giraffe is tall');
  return { origin, courseId: course.id as string };
}

test('giáo viên tự thu giọng mẫu: nghe lại, dùng, bài tự lưu có file mới', async ({ page, isMobile }) => {
  const { origin, courseId } = await newSpeakingActivity(page, isMobile);
  // Bấm thu ngay khi bài mới chưa kịp tự lưu: lúc tạo xong, ô thu không được dựng lại và mất bản thu.
  const created = nextSave(page, 'POST');
  await page.getByRole('button', { name: 'Thu giọng của bạn, câu 1' }).click();
  const stop = page.getByRole('button', { name: 'Dừng thu, câu 1' });
  await expect(stop).toBeFocused();
  await created;
  await page.waitForTimeout(1500);
  await stop.click();

  const replay = page.getByLabel('Nghe lại bản thu, câu 1');
  await expect.poll(() => replay.evaluate((audio: HTMLAudioElement) => audio.duration)).toBeGreaterThan(0.5);
  const use = page.getByRole('button', { name: 'Dùng giọng này, câu 1' });
  await expect(use).toBeFocused();

  const uploaded = page.waitForResponse((res) => res.request().method() === 'POST' && new URL(res.url()).pathname === '/api/admin/media');
  const saved = nextSave(page, 'PUT');
  await use.click();
  const response = await uploaded;
  expect(response.ok(), `${response.status()}`).toBeTruthy();
  const media = await response.json();
  expect(media.contentType).toContain('wav');
  expect(media.originalName).toBe('Giọng mẫu - The giraffe is tall.wav');
  await saved;
  await expect(page.getByLabel('Giọng mẫu (tuỳ chọn)', { exact: true }).locator('option:checked')).toHaveText('Giọng mẫu - The giraffe is tall.wav');

  const tree = await (await page.request.get(`${origin}/api/admin/courses/${courseId}`)).json();
  const activityId = tree.modules[0].lessons[0].activities[0].id;
  const speaking = await (await page.request.get(`${origin}/api/admin/courses/${courseId}/activities/${activityId}`)).json();
  expect(speaking.content.sentences[0].audioMediaId).toBe(media.id);
});

test('micro bị từ chối: báo rõ và chỉ sang Thư viện media', async ({ page, isMobile }) => {
  await page.addInitScript(() => {
    navigator.mediaDevices.getUserMedia = () => Promise.reject(new DOMException('denied', 'NotAllowedError'));
  });
  await newSpeakingActivity(page, isMobile);
  // Chờ bài mới tạo xong và chuyển sang sửa (form dựng lại) rồi mới bấm.
  await expect(page.getByRole('button', { name: 'Bỏ bài này' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Thu giọng của bạn, câu 1' }).click();
  await expect(page.getByRole('alert').filter({ hasText: 'Trình duyệt đang chặn micro' })).toContainText('Thư viện media');
  await expect(page.getByRole('button', { name: 'Thu giọng của bạn, câu 1' })).toBeEnabled();
});

test('giáo viên dán một đoạn dài: xuống dòng thành dấu cách, báo số từ, quá 150 từ thì chưa lưu', async ({ page, isMobile }) => {
  await newSpeakingActivity(page, isMobile);
  const field = page.getByLabel('Câu hoặc đoạn học sinh đọc');
  // Lần lưu mang đoạn văn là POST hay PUT tuỳ bài mới đã kịp tự lưu trước đó chưa.
  const saved = page.waitForResponse((res) => (res.request().postData() ?? '').includes('Please return') && /\/activities(\/[0-9a-f-]{36})?$/.test(res.url()));
  await field.fill(`${'The library opens at nine and closes at six. '.repeat(8).trim()}\nPlease return your books on time.`);
  await expect(field).toHaveValue(/at six\. Please return/);
  await expect(page.getByText('Đoạn dài: 78/150 từ. Học sinh được ghi âm tới 60 giây.')).toBeVisible();
  expect((await saved).ok()).toBe(true);
  await field.fill('cat '.repeat(151));
  await expect(page.getByText('151/150 từ. Hãy bớt chữ hoặc tách thành hai câu.')).toBeVisible();
  await expect(page.getByText(/Câu 1 của bài luyện nói dài hơn 150 từ/)).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
