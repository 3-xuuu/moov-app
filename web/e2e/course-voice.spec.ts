import { expect, test } from '@playwright/test';
import { grantCredits, resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter, signInAsMoovAdmin } from './helpers';

test.use({ locale: 'vi-VN' });
let aiEnabled = 'false';
test.beforeEach(() => {
  resetRateLimits();
  // Mặc định AI tắt (seed của migration): mục Giọng đọc AI ẩn hẳn.
  aiEnabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
});
test.afterEach(() => setSetting('ai.enabled', aiEnabled));

// Giọng đọc AI của khoá, trung tâm trả bằng credit (V147). Api dev dùng cổng AI giả nên không gọi TTS thật; worker nhận job mỗi 10 giây.
test('chủ trung tâm bật giọng đọc, thấy giá, trả code và sổ ghi đúng', async ({ page }, testInfo) => {
  test.setTimeout(120_000);
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Toán lớp 3', teachingLanguage: 'vi' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Chương 1' });
  tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Phép cộng', kind: 'STANDARD' });
  await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
    type: 'MCQ',
    title: 'Câu 1',
    content: { prompt: [{ type: 'TEXT', markdown: 'Hai cộng ba bằng mấy?' }], options: [{ id: 'a', text: '5', correct: true }, { id: 'b', text: '6', correct: false }], multiple: false },
  });
  await post(`/courses/${course.id}/publish`, {});

  await page.goto(adminUrl(center.slug, `/courses/${course.id}`));
  const panel = page.getByRole('region', { name: 'Giọng đọc AI' });
  await expect(panel.getByRole('checkbox', { name: /Tiếng Việt/ })).toBeChecked();
  await expect(panel).toContainText('21 ký tự chưa có giọng, khoảng 1 code');
  await panel.scrollIntoViewIfNeeded();
  await page.screenshot({ path: testInfo.outputPath('1-bat.png') });
  // File nghe thử có thật và phát được dưới CSP của trang.
  const sample = page.waitForResponse((r) => r.url().endsWith('/voices/vi-VN-Chirp3-HD-Despina.mp3'));
  await panel.getByRole('button', { name: /Nghe thử giọng/ }).click();
  expect((await sample).ok()).toBeTruthy();
  await panel.getByRole('button', { name: 'Bật giọng đọc' }).click();

  // Chưa có credit: hộp báo thiếu, không trả được, có lối sang trang nạp.
  await panel.getByRole('button', { name: 'Tạo giọng · 1 code' }).click();
  const dialog = page.getByRole('dialog', { name: 'Tạo giọng đọc cho khoá này?' });
  await expect(dialog.getByRole('button', { name: 'Trả 1 code và tạo giọng' })).toBeDisabled();
  await expect(dialog.getByRole('link', { name: 'Nạp code' })).toHaveAttribute('href', '/admin/wallet/topup');
  await page.screenshot({ path: testInfo.outputPath('2-thieu.png') });
  await dialog.getByRole('button', { name: 'Huỷ' }).click();

  grantCredits(center.slug, 3);
  await page.reload();
  await panel.getByRole('button', { name: 'Tạo giọng · 1 code' }).click();
  await expect(dialog).toContainText('2.979');
  await page.screenshot({ path: testInfo.outputPath('3-xac-nhan.png') });
  await dialog.getByRole('button', { name: 'Trả 1 code và tạo giọng' }).click();
  await expect(dialog).toBeHidden();
  // Ô Code trên thanh đầu trang theo kịp số dư mà không phải tải lại (điện thoại: nằm trong menu).
  if (testInfo.project.name === 'desktop') await expect(page.getByRole('link', { name: /^Code/ })).toContainText('2');
  await expect(panel).toContainText('Đã có giọng cho 1 đoạn.', { timeout: 60_000 });
  await expect(panel).toContainText('Ký tự dư của trung tâm: 2.979');
  await page.screenshot({ path: testInfo.outputPath('4-xong.png') });

  await page.goto(adminUrl(center.slug, '/wallet'));
  const entry = page.getByRole('region', { name: 'Sổ code' }).locator('tr:visible, li:visible').filter({ hasText: 'Tạo giọng đọc AI' });
  await expect(entry).toContainText('Toán lớp 3');
});

test('khoá tiếng Việt có bài luyện nói: chọn sẵn cả tiếng Anh cho câu luyện nói', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Luyện nói tiếng Anh', teachingLanguage: 'vi' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Chương 1' });
  tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Con vật', kind: 'STANDARD' });
  const activities = `/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`;
  await post(activities, {
    type: 'MCQ',
    title: 'Câu 1',
    content: { prompt: [{ type: 'TEXT', markdown: 'Con hươu cao cổ tiếng Anh là gì?' }], options: [{ id: 'a', text: 'giraffe', correct: true }, { id: 'b', text: 'zebra', correct: false }], multiple: false },
  });
  await post(activities, { type: 'SPEAKING', title: 'Đọc to', content: { sentences: [{ id: 's1', text: 'The giraffe is tall' }] } });
  await post(`/courses/${course.id}/publish`, {});

  await page.goto(adminUrl(center.slug, `/courses/${course.id}`));
  const panel = page.getByRole('region', { name: 'Giọng đọc AI' });
  await expect(panel.getByRole('checkbox', { name: /Tiếng Việt/ })).toBeChecked();
  await expect(panel.getByRole('checkbox', { name: /Tiếng Anh \(câu luyện nói\)/ })).toBeChecked();
  await expect(panel).toContainText('trừ câu đọc to của bài Luyện nói');
});

test('Moov admin đổi giá và giọng ở Cài đặt; để trống một giọng thì ngôn ngữ đó ngừng tạo giọng', async ({ page }) => {
  const rate = settingValue('read_aloud.chars_per_credit');
  const voices = settingValue('read_aloud.voices');
  try {
    setSetting('read_aloud.voices', '{"vi": "vi-VN-Chirp3-HD-Despina", "en": "en-US-Chirp3-HD-Aoede"}');
    await signInAsMoovAdmin(page);
    await page.goto('http://app.localhost:3000/moov-admin/settings');
    const field = page.getByLabel('Số ký tự cho 1 code');
    const form = page.locator('form').filter({ has: field });
    await expect(form.getByLabel('Giọng tiếng Việt')).toHaveValue('vi-VN-Chirp3-HD-Despina');
    await field.fill('12000');
    await form.getByLabel('Giọng tiếng Anh').fill('');
    await form.getByRole('button', { name: 'Lưu' }).click();
    await expect(form.getByText('Đã lưu.')).toBeVisible();
    expect(settingValue('read_aloud.chars_per_credit')).toBe('12000');
    expect(JSON.parse(settingValue('read_aloud.voices'))).toEqual({ vi: 'vi-VN-Chirp3-HD-Despina' });
  } finally {
    setSetting('read_aloud.chars_per_credit', rate);
    setSetting('read_aloud.voices', voices);
  }
});
