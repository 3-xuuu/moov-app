import { expect, type Browser, type Page } from '@playwright/test';
import { availableCodes, latestOtp, setSetting, settingValue } from './devDb';
import { unique } from './helpers';

export const EVENTS = '**/api/student/arena/matches/*/events';
export const ARENA_SETTINGS = ['arena.questions_per_match', 'arena.countdown_seconds', 'arena.reveal_seconds', 'arena.question_seconds'];

/** Luật trận nhanh cho e2e (3 câu, đếm ngược và xem đáp án ngắn); trả giá trị cũ để khôi phục bằng `restoreArenaRules`. */
export function fastArenaRules(overrides: Record<string, string> = {}): Record<string, string> {
  const before = Object.fromEntries(ARENA_SETTINGS.map((key) => [key, settingValue(key)]));
  const rules = { 'arena.questions_per_match': '3', 'arena.countdown_seconds': '1', 'arena.reveal_seconds': '2', 'arena.question_seconds': '15', ...overrides };
  for (const [key, value] of Object.entries(rules)) setSetting(key, value);
  return before;
}

export function restoreArenaRules(before: Record<string, string>) {
  for (const key of ARENA_SETTINGS) setSetting(key, before[key]);
}

/** Em thứ hai ở CÙNG trung tâm của `studentWithCourse`: mã kích hoạt mới từ trang chủ trung tâm (`owner` vẫn đăng nhập). `referralCode` thì vào bằng link mời `/moi/<mã>` trước. */
export async function secondStudent(owner: Page, browser: Browser, slug: string, home: string, referralCode?: string): Promise<Page> {
  const origin = new URL(owner.url()).origin;
  const courses = await (await owner.request.get(`${origin}/api/admin/courses`, { headers: { Origin: origin } })).json();
  const courseId = courses.items?.[0]?.id ?? courses[0]?.id;
  const batch = await owner.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() },
  });
  expect(batch.ok(), await batch.text()).toBeTruthy();
  const [code] = availableCodes(slug);
  const email = `${unique('hs')}@example.com`;
  const page = await (await browser.newContext({ locale: 'vi-VN', viewport: owner.viewportSize() ?? { width: 390, height: 844 } })).newPage();
  if (referralCode) {
    // Link mời bạn: ghi cookie rồi chuyển tới trang kích hoạt.
    await page.goto(`${home}/moi/${referralCode}`);
    await expect(page).toHaveURL(/\/activate$/);
  }
  await page.goto(`${home}/activate?code=${code}`);
  await page.getByLabel('Email', { exact: true }).fill(email);
  await page.getByRole('button', { name: 'Gửi mã' }).click();
  await page.getByLabel('Mã 6 số').fill(latestOtp(email));
  await page.getByRole('button', { name: 'Đăng nhập' }).click();
  await page.getByLabel(/Tôi đồng ý/).check();
  await page.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  return page;
}

export async function enterLobby(student: Page, home: string, nickname: string) {
  await student.goto(`${home}/arena`);
  await expect(student.getByRole('heading', { name: 'Đấu trường tri thức' })).toBeVisible();
  await student.getByLabel('Biệt danh').fill(nickname);
  await student.getByRole('button', { name: 'Lưu biệt danh' }).click();
  await expect(student.getByRole('button', { name: 'Tìm trận 1 vs 1' })).toBeEnabled();
}

/** Chọn đúng đáp án của câu đang mở (đáp án đọc từ DB: chỉ số lựa chọn trong danh sách đã xáo) và chờ tới khi câu được ghi nhận. */
export async function answerCorrectly(student: Page, correct: number[], questionNo: number, total: number) {
  await expect(student.getByText(`Câu ${questionNo}/${total}`)).toBeVisible();
  await student.locator('main ul').last().getByRole('button').nth(correct[questionNo - 1]).click();
  await expect(student.getByText('Chính xác!').or(student.getByText('Em đã chọn. Chờ các bạn…'))).toBeVisible();
}
