import { expect, test, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, resetRateLimits } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';
import { skipIntro } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Khoá 1 module, 1 bài, 1 câu trắc nghiệm 10 điểm: làm đúng là có XP tuần này và các huy hiệu bài đầu, khoá 25/50/100%. */
async function publishCourse(page: Page): Promise<string> {
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Cambridge Movers' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Colours', kind: 'STANDARD' });
  await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
    type: 'MCQ',
    title: 'Sky colour',
    content: { prompt: [{ type: 'TEXT', markdown: 'What colour is the sky?' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
  });
  await post(`/courses/${course.id}/publish`, {});
  return course.id;
}

test('xếp hạng tuần và hồ sơ: đặt biệt danh, lên bục, huy hiệu, rút khỏi bảng', async ({ page, browser }) => {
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
  const home = `http://${center.slug}.app.localhost:3000`;
  await student.goto(`${home}/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await student.getByRole('link', { name: 'Vào thế giới' }).click();
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await student.getByRole('radio', { name: 'Blue' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();

  // ── Xếp hạng: chưa có biệt danh thì chưa lên bảng, đặt biệt danh là lên bục ──
  await student.goto(`${home}/leaderboard`);
  await expect(student.getByRole('heading', { name: 'Xếp hạng tuần' })).toBeVisible();
  await expect(student.getByRole('button', { name: 'Cambridge Movers' })).toHaveAttribute('aria-pressed', 'true');
  await expect(student.getByText('Em chưa có trên bảng')).toBeVisible();
  // Biệt danh giống số điện thoại bị api từ chối.
  await student.getByLabel('Biệt danh').fill('0912345678');
  await student.getByRole('button', { name: 'Lưu biệt danh' }).click();
  await expect(student.getByText('không quá 4 chữ số')).toBeVisible();
  await student.getByLabel('Biệt danh').fill('Sóc Nhanh');
  await student.getByRole('button', { name: 'Lưu biệt danh' }).click();
  const podium = student.getByRole('region', { name: 'Ba bạn dẫn đầu' });
  await expect(podium.getByText('Sóc Nhanh (em)')).toBeVisible();
  await expect(podium.getByText('Hạng 1')).toBeAttached();
  await expect(student.getByText('Em chưa có trên bảng')).toHaveCount(0);
  // Cả trung tâm: cùng một bạn, cùng hạng.
  await student.getByRole('button', { name: 'Cả trung tâm' }).click();
  await expect(student.getByRole('heading', { name: 'Top 20 · Cả trung tâm' })).toBeVisible();
  await expect(podium.getByText('Sóc Nhanh (em)')).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Nhiều khoá: một ô chọn thay cho nhiều hàng nút; có hai bạn thì hạng 1 vẫn đứng giữa bục.
  await student.route('**/api/student/home', async (route) => {
    const home = await (await route.fetch()).json();
    const course = home.courses[0];
    for (let i = 2; i <= 9; i++) home.courses.push({ ...course, course: { ...course.course, courseId: crypto.randomUUID(), title: `Moov Global Primary Math ${i}` } });
    await route.fulfill({ json: home });
  });
  await student.route('**/api/student/leaderboard*', async (route) => {
    const board = await (await route.fetch()).json();
    board.entries = [{ rank: 1, nickname: 'Nhóc Char', xp: 920, me: false }, { rank: 2, nickname: 'Con ong chăm chỉ', xp: 35, me: true }];
    board.me = board.entries[1];
    await route.fulfill({ json: board });
  });
  await student.reload();
  const picker = student.getByRole('combobox', { name: 'Xếp hạng theo' });
  await expect(picker.getByRole('option')).toHaveCount(10);
  await expect(student.getByRole('button', { name: 'Cả trung tâm' })).toHaveCount(0);
  await expect(podium.getByText('Con ong chăm chỉ (em)')).toBeVisible();
  const [stage, first] = [(await podium.boundingBox())!, (await podium.getByText('Nhóc Char').boundingBox())!];
  expect(Math.abs(first.x + first.width / 2 - (stage.x + stage.width / 2))).toBeLessThan(4);
  if (process.env.SHOTS) await student.screenshot({ path: `${process.env.SHOTS}/xep-hang-${page.viewportSize()!.width}.png` });
  await picker.selectOption({ label: 'Cả trung tâm' });
  await expect(student.getByRole('heading', { name: 'Top 20 · Cả trung tâm' })).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await student.unroute('**/api/student/home');
  await student.unroute('**/api/student/leaderboard*');

  // ── Hồ sơ: mở từ menu Em, số liệu, huy hiệu đã mở và chưa mở ──
  await student.goto(`${home}/me`);
  await student.getByRole('link', { name: /Sóc Nhanh/ }).click();
  await expect(student.getByRole('heading', { name: 'Hồ sơ của em' })).toBeVisible();
  await expect(student.getByRole('heading', { name: 'Sóc Nhanh' })).toBeVisible();
  const badges = student.getByRole('region', { name: /Huy hiệu/ });
  // Khoá chỉ một bài: làm xong là mở luôn 25%, 50% và cả khoá.
  await expect(badges.getByRole('heading', { name: 'Huy hiệu · 4/15' })).toBeVisible();
  await expect(badges.getByRole('listitem').filter({ hasText: 'Bài đầu tiên' })).toContainText('Đã mở');
  await expect(badges.getByRole('listitem').filter({ hasText: 'Xong cả khoá' })).toContainText('Đã mở');
  await expect(badges.getByRole('listitem').filter({ hasText: 'Chuỗi 30 ngày' })).toContainText('Học 30 ngày liền');
  await expect(student.getByRole('link', { name: /Cambridge Movers/ })).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Đổi biệt danh rồi rút khỏi bảng: bảng xếp hạng lại mời đặt biệt danh.
  await student.getByRole('button', { name: 'Đổi biệt danh' }).click();
  await student.getByLabel('Biệt danh').fill('Mây Xanh');
  await student.getByRole('button', { name: 'Đổi biệt danh' }).click();
  await expect(student.getByRole('heading', { name: 'Mây Xanh' })).toBeVisible();
  // Rút khỏi bảng phải hỏi lại; chọn ở lại thì không đổi gì.
  await student.getByRole('button', { name: 'Rút khỏi bảng xếp hạng' }).click();
  await expect(student.getByRole('alertdialog', { name: 'Rút khỏi bảng xếp hạng?' })).toBeVisible();
  await student.getByRole('button', { name: 'Ở lại bảng' }).click();
  await expect(student.getByRole('heading', { name: 'Mây Xanh' })).toBeVisible();
  await student.getByRole('button', { name: 'Rút khỏi bảng xếp hạng' }).click();
  await student.getByRole('button', { name: 'Rút khỏi bảng', exact: true }).click();
  await expect(student.getByRole('heading', { name: 'Em chưa có biệt danh' })).toBeVisible();
  await student.goto(`${home}/leaderboard`);
  await expect(student.getByText('Em chưa có trên bảng')).toBeVisible();
  await expect(student.getByText('Mây Xanh')).toHaveCount(0);
  await student.context().close();
});
