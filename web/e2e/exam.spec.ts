import { expect, test, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, resetRateLimits } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';
import { skipIntro } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

// Gài trong đáp án và lời giải: không được xuất hiện trước khi nộp (AGENTS.md, quy tắc 6).
const SECRET = 'LOI-GIAI-BI-MAT';

/**
 * Khoá 1 module: bài 1 là hội thoại (DIALOGUE), bài 2 là đề thi 10 phút có hai phần: "Reading" (một đoạn đọc làm tài liệu
 * và một câu trắc nghiệm) và "Writing" (một bài viết). Soạn qua API cho nhanh: giao diện soạn hai loại bài này và đề thi có
 * e2e riêng ở `exam-studio.spec.ts`.
 */
async function publishCourse(page: Page): Promise<string> {
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Cambridge Movers' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  const moduleId = tree.modules[0].id;
  tree = await post(`/courses/${course.id}/modules/${moduleId}/lessons`, { title: 'At the bakery', kind: 'STANDARD' });
  const dialogueLesson: string = tree.modules[0].lessons[0].id;
  tree = await post(`/courses/${course.id}/modules/${moduleId}/lessons`, { title: 'Đề 01', kind: 'EXAM', timeLimitMinutes: 10 });
  const examLesson: string = tree.modules[0].lessons[1].id;

  await post(`/courses/${course.id}/lessons/${dialogueLesson}/activities`, {
    type: 'DIALOGUE',
    title: 'Ở tiệm bánh',
    content: {
      partnerName: 'Cô Lily',
      turns: [
        { id: 'p1', speaker: 'PARTNER', text: 'Good morning! What would you like?' },
        { id: 's1', speaker: 'STUDENT', options: [{ id: 'a', text: 'Two cupcakes, please.', correct: true }, { id: 'b', text: 'It is two o clock.' }] },
        { id: 'p2', speaker: 'PARTNER', text: 'Chocolate or strawberry?' },
        { id: 's2', speaker: 'STUDENT', options: [{ id: 'c', text: 'Strawberry, please.', correct: true }, { id: 'd', text: 'Yes, I am.' }] },
      ],
      explanation: SECRET,
    },
  });
  await post(`/courses/${course.id}/lessons/${examLesson}/activities`, {
    type: 'CONTENT',
    title: 'A trip to the market',
    section: 'Reading',
    content: { blocks: [{ type: 'TEXT', markdown: 'Vicky went to the market with her grandpa.' }] },
  });
  await post(`/courses/${course.id}/lessons/${examLesson}/activities`, {
    type: 'MCQ',
    title: 'Where did Vicky go?',
    section: 'Reading',
    content: { prompt: [{ type: 'TEXT', markdown: 'Where did Vicky go?' }], options: [{ id: 'a', text: 'the park' }, { id: 'b', text: 'the market', correct: true }], explanation: SECRET },
  });
  await post(`/courses/${course.id}/lessons/${examLesson}/activities`, {
    type: 'WRITING',
    title: 'Write about your weekend',
    section: 'Writing',
    content: { prompt: [{ type: 'TEXT', markdown: 'Write 3 sentences about your weekend.' }], maxWords: 50 },
  });
  await post(`/courses/${course.id}/publish`, {});
  return course.id;
}

test('hội thoại và phòng thi: chọn từng lượt, thi có giờ, lưu nháp, mở lại, nộp, điểm theo phần', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const courseId = await publishCourse(page);
  const origin = new URL(page.url()).origin;
  const batch = await page.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() },
  });
  expect(batch.ok()).toBeTruthy();
  const [code] = availableCodes(center.slug);

  const email = `${unique('hs')}@example.com`;
  const student = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? { width: 390, height: 844 } })).newPage();
  await student.goto(`http://${center.slug}.app.localhost:3000/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await skipIntro(student);
  await student.getByRole('link', { name: 'Vào thế giới' }).click();
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();

  // ── Hội thoại: lời nhân vật hiện tới lượt em, chọn xong mới hiện tiếp ──
  const lessonResponse = student.waitForResponse((res) => /\/lessons\/[0-9a-f-]+$/.test(res.url()) && res.request().method() === 'GET');
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  expect(await (await lessonResponse).text()).not.toContain(SECRET);
  await expect(student.getByText('Good morning! What would you like?')).toBeVisible();
  await expect(student.getByText('Chocolate or strawberry?')).toHaveCount(0);
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeDisabled();
  await student.getByRole('button', { name: /Two cupcakes/ }).click();
  await expect(student.getByText('Chocolate or strawberry?')).toBeVisible();
  await student.getByRole('button', { name: /Yes, I am/ }).click();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Gần đúng rồi' })).toBeVisible();
  await expect(student.locator('[data-correct-answer]', { hasText: 'Strawberry, please.' })).toBeVisible();
  await expect(student.getByText(SECRET)).toBeVisible();
  await student.getByRole('button', { name: 'Hoàn thành bài học' }).click();
  await student.getByRole('link', { name: 'Bài tiếp theo' }).click();

  // ── Phòng thi: sảnh không tự bắt đầu, bắt đầu thì có giờ ──
  await expect(student.getByRole('heading', { name: 'Đề 01' })).toBeVisible();
  await expect(student.getByText('10 phút')).toBeVisible();
  await student.getByRole('button', { name: 'Bắt đầu thi' }).click();
  await expect(student.getByRole('timer')).toBeVisible();
  await expect(student.getByText('Vicky went to the market with her grandpa.')).toBeVisible();
  // Nền cảnh (Nhóm 14, U4): đổi lúc đang thi thì đồng hồ và câu trả lời không bị động tới.
  await expect(student.locator('img[data-scene]')).toHaveCount(1);
  await student.getByRole('button', { name: 'Chọn hình nền' }).click();
  await student.getByRole('dialog', { name: 'Hình nền khi làm bài' }).getByRole('button', { name: /Lâu Đài/i }).click();
  await student.keyboard.press('Escape');
  await expect(student.locator('img[data-scene="castle"]')).toHaveCount(1);
  await expect.poll(() => student.locator('img[data-scene]').evaluate((img: HTMLImageElement) => img.complete && img.naturalWidth > 0)).toBe(true);
  if (process.env.E2E_SHOT) await student.screenshot({ path: `${process.env.E2E_SHOT}-exam-${test.info().project.name}.png` });
  await student.getByRole('radio', { name: 'the market' }).check();
  await expect(student.getByRole('link', { name: 'Câu 1, đã lưu' })).toBeVisible();
  // Đánh dấu xem lại: chỉ trên màn hình, bật rồi tắt được.
  const flag = student.getByRole('button', { name: 'Đánh dấu để xem lại' });
  await flag.click();
  await expect(flag).toHaveAttribute('aria-pressed', 'true');
  await flag.click();
  await expect(flag).toHaveAttribute('aria-pressed', 'false');
  await flag.click();

  await student.getByRole('button', { name: 'Thoát', exact: true }).click();
  const leaveDialog = student.getByRole('dialog', { name: 'Thoát bài kiểm tra?' });
  await expect(leaveDialog.getByText(/Đồng hồ vẫn chạy/)).toBeVisible();
  await leaveDialog.getByRole('button', { name: 'Làm tiếp' }).click();
  await expect(leaveDialog).toBeHidden();
  await expect(student.getByRole('timer')).toBeVisible();

  // Mở lại giữa chừng: cùng lần thi, câu đã lưu còn nguyên.
  const reloadWarning = student.waitForEvent('dialog').then(async (dialog) => {
    await dialog.accept();
    return dialog.type();
  });
  await student.reload();
  expect(await reloadWarning).toBe('beforeunload');
  await student.getByRole('button', { name: 'Làm tiếp' }).click();
  await expect(student.getByRole('radio', { name: 'the market' })).toBeChecked();
  // Cờ đánh dấu chỉ nằm trên màn hình (không lưu): tải lại thì mất, câu trả lời thì còn.
  await expect(student.getByRole('button', { name: 'Đánh dấu để xem lại' })).toHaveAttribute('aria-pressed', 'false');

  // Phần Writing; nộp khi còn câu chưa làm thì hỏi lại.
  await student.getByRole('navigation', { name: 'Các phần của đề' }).getByRole('button', { name: 'Writing' }).click();
  await student.getByRole('button', { name: 'Nộp bài' }).click();
  await expect(student.getByText('Còn 1 câu chưa làm')).toBeVisible();
  await student.getByRole('button', { name: 'Làm tiếp' }).click();
  const essay = 'I played football. I read a book. I visited my grandma.';
  const sections = student.getByRole('navigation', { name: 'Các phần của đề' });
  await student.getByLabel('Bài viết của em').fill(essay);
  await expect(student.getByRole('link', { name: 'Câu 2, đã lưu' })).toBeVisible();
  // Đổi phần rồi quay lại: bài viết vừa gõ còn nguyên (player không bị tháo khi đổi phần).
  await sections.getByRole('button', { name: 'Reading' }).click();
  await expect(student.getByRole('radio', { name: 'the market' })).toBeChecked();
  await sections.getByRole('button', { name: 'Writing' }).click();
  await expect(student.getByLabel('Bài viết của em')).toHaveValue(essay);
  // Xoá trắng: nháp bị xoá ở api, câu thành chưa làm; viết lại thì lưu lại.
  await student.getByLabel('Bài viết của em').fill('');
  await expect(student.getByRole('link', { name: 'Câu 2, chưa làm' })).toBeVisible();
  await student.getByLabel('Bài viết của em').fill(essay);
  await expect(student.getByRole('link', { name: 'Câu 2, đã lưu' })).toBeVisible();
  // Ô số ở thanh dưới mở đúng phần của câu, kể cả khi dùng bàn phím.
  await student.getByRole('link', { name: 'Câu 1, đã lưu' }).press('Enter');
  await expect(student.getByRole('radio', { name: 'the market' })).toBeVisible();
  await student.getByRole('button', { name: 'Nộp bài' }).click();

  // ── Kết quả: điểm phần Reading, bài viết chờ giáo viên chấm ──
  await expect(student.getByRole('heading', { name: 'Kết quả Đề 01' })).toBeVisible();
  await expect(student.getByText('Reading')).toBeVisible();
  await expect(student.getByText('chờ giáo viên')).toBeVisible();
  await expect(student.getByText('Đúng', { exact: true })).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await student.context().close();
});
