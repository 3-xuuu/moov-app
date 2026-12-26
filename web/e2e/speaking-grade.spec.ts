import { expect, test, type Browser, type Page } from '@playwright/test';
import { availableCodes, grantAiCredit, grantCredits, latestOtp, resetRateLimits, setSetting, settingValue } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';
import { skipIntro } from './studentFlow';

// "AI chấm bài nói" ở phòng nói. Api dev chạy cổng AI giả (FakeAiGateway): bản chữ "I like go to the beach.", một từ nghe chưa chắc, một lỗi, một tiêu chí chưa chấm.
test.use({ locale: 'vi-VN' });
const KEYS = ['ai.enabled', 'ai.speaking_practice_enabled', 'ai.free_turns_enabled', 'ai.free_speaking_per_code', 'ai.cost_speaking_cambridge'];
let before: Record<string, string> = {};
test.beforeAll(() => {
  before = Object.fromEntries(KEYS.map((key) => [key, settingValue(key)]));
});
test.afterAll(() => {
  for (const [key, value] of Object.entries(before)) setSetting(key, value);
});
test.beforeEach(() => resetRateLimits());

const fits = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
const shot = async (page: Page, name: string) => {
  if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/${name}-${page.viewportSize()!.width}.png`, fullPage: true, animations: 'disabled' });
};
const seen = (page: Page, text: string) => page.getByText(text, { exact: true }).filter({ visible: true });

/** Trung tâm mới, một khoá có một câu nói tự do A2 Key, một em đã kích hoạt và đang đứng ở màn thử micro. */
async function studentAtMicCheck(page: Page, browser: Browser) {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Luyện nói' });
  const tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  const lessons = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Nói ngắn', kind: 'STANDARD' });
  await post(`/courses/${course.id}/lessons/${lessons.modules[0].lessons[0].id}/activities`, {
    type: 'TALK',
    title: 'Hobbies',
    content: { rubric: 'CAMBRIDGE_A2_KEY', taskType: 'ANSWER_QUESTION', prompt: [{ type: 'TEXT', markdown: 'What do you like doing?' }], prepSeconds: 0, talkSeconds: 30 },
  });
  await post(`/courses/${course.id}/publish`, {});
  await post('/code-batches', { courseId: course.id, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() });
  const [code] = availableCodes(center.slug);

  const email = `${unique('hs')}@example.com`;
  const context = await browser.newContext({ locale: 'vi-VN', permissions: ['microphone'], viewport: page.viewportSize() ?? { width: 390, height: 844 } });
  const student = await context.newPage();
  await student.goto(`${origin}/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await student.getByRole('link', { name: 'Vào thế giới' }).click();
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  await skipIntro(student);
  grantAiCredit(center.slug, 20);

  /** Các lượt gửi bản ghi đi chấm. */
  const sent: string[] = [];
  student.on('request', (request) => {
    if (request.method() === 'POST' && request.url().includes('/speaking-grade')) sent.push(request.url());
  });
  await student.goto(`${origin}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('heading', { name: 'Thử micro trước nhé' })).toBeVisible();
  return { student, sent };
}

async function passMicCheck(student: Page) {
  await student.getByRole('button', { name: 'Thử micro (3 giây)' }).click();
  await expect(student.getByRole('button', { name: 'Nghe lại bản ghi' })).toBeVisible({ timeout: 10_000 });
  await student.getByRole('button', { name: 'Bắt đầu', exact: true }).click();
}

async function talk(student: Page, start: string) {
  await student.getByRole('button', { name: start }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Đang ghi âm' })).toHaveCount(1);
  await student.waitForTimeout(1200);
  await student.getByRole('button', { name: 'Xong', exact: true }).click();
}

test('công tắc bật: nói xong mới gửi khi em bấm, hỏi trước khi dùng Kim cương, kết quả ghi là điểm ước lượng và không có tổng', async ({ page, browser }) => {
  test.setTimeout(150_000);
  setSetting('ai.enabled', 'true');
  setSetting('ai.speaking_practice_enabled', 'true');
  setSetting('ai.free_turns_enabled', 'true');
  setSetting('ai.free_speaking_per_code', '0');
  setSetting('ai.cost_speaking_cambridge', '8');
  const { student, sent } = await studentAtMicCheck(page, browser);

  await expect(student.getByText('Bản ghi chỉ ở máy em', { exact: true })).toHaveCount(0);
  await expect(student.getByText('Bấm AI chấm thì bản ghi được gửi đi chấm, không lưu lại.', { exact: true })).toBeVisible();
  await passMicCheck(student);
  await talk(student, 'Nói luôn');

  await expect(student.getByText(/Bản ghi chỉ ở máy em/)).toHaveCount(0);
  await expect(student.getByText('Phần nói tự do chưa có điểm.')).toHaveCount(0);
  const button = student.getByRole('button', { name: /AI chấm bài nói/ });
  await expect(button).toBeVisible();
  await fits(student);
  expect(sent).toHaveLength(0);
  await shot(student, 'cham-noi-nut');

  // "Để mai/Để sau" thì không gửi gì.
  await button.click();
  const dialog = student.getByRole('dialog', { name: 'Em đã dùng bài nói miễn phí' });
  await expect(dialog).toBeVisible();
  await dialog.getByRole('button', { name: /Để (sau|mai)/ }).click();
  expect(sent).toHaveLength(0);

  await button.click();
  await dialog.getByRole('button', { name: 'Dùng Kim cương' }).click();
  await expect(seen(student, 'Điểm ước lượng của AI')).toBeVisible();
  await expect(seen(student, 'Chưa chấm')).toBeVisible();
  await expect(student.getByText('Tổng ước lượng')).toHaveCount(0);
  await expect(seen(student, 'Máy nghe em nói')).toBeVisible();
  await expect(student.locator('[data-transcript] [data-unsure]')).toHaveText('beach.');
  await expect(seen(student, 'like going')).toBeVisible();
  await expect(student.getByText('Đã dùng 8 Kim cương, còn 12')).toBeVisible();
  await shot(student, 'cham-noi-ket-qua');
  // Cùng bản ghi không chấm lại được.
  await expect(button).toHaveCount(0);
  expect(sent).toHaveLength(1);
  await fits(student);

  await talk(student, 'Ghi lại');
  await expect(seen(student, 'Đây là kết quả của lần nói trước.')).toBeVisible();
  await expect(button).toBeVisible();
  expect(sent).toHaveLength(1);

  await student.getByRole('button', { name: 'Xong đề' }).click();
  await expect(student.getByRole('heading', { name: 'Em đã nói xong 1 câu' })).toBeVisible();
  await expect(seen(student, 'Đã ghi âm')).toBeVisible();
  await expect(student.getByText('Đã ghi âm, chưa có máy chấm')).toHaveCount(0);
  await expect(student.getByText('Bản ghi chỉ ở máy em', { exact: true })).toHaveCount(0);
  await fits(student);
});

test('công tắc tắt: phòng nói như cũ, không có nút chấm, không gửi gì', async ({ page, browser }) => {
  setSetting('ai.enabled', 'true');
  setSetting('ai.speaking_practice_enabled', 'false');
  const { student, sent } = await studentAtMicCheck(page, browser);
  await expect(seen(student, 'Bản ghi chỉ ở máy em')).toBeVisible();
  await passMicCheck(student);
  await talk(student, 'Nói luôn');
  await expect(student.getByText('Phần nói tự do chưa có điểm.')).toBeVisible();
  await expect(student.getByText('Bản ghi chỉ ở máy em, rời trang là mất.')).toBeVisible();
  await expect(student.getByRole('button', { name: /AI chấm bài nói/ })).toHaveCount(0);
  expect(sent).toHaveLength(0);
});
