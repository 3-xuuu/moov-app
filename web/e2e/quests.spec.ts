import { expect, test, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, resetRateLimits } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';
import { skipIntro } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Khoá 1 chặng, 1 bài, 5 câu trắc nghiệm: làm đúng cả 5 là xong nhiệm vụ "đúng 5 câu liên tiếp" và xong chặng (có rương chặng). */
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
  for (let i = 1; i <= 5; i++) {
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'MCQ',
      title: `Question ${i}`,
      content: { prompt: [{ type: 'TEXT', markdown: `Pick blue (${i})` }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
    });
  }
  await post(`/courses/${course.id}/publish`, {});
  return course.id;
}

test('nhiệm vụ và rương: làm đúng 5 câu, nhận thưởng nhiệm vụ và rương chặng, năng lượng tăng', async ({ page, browser }) => {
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

  // Trước khi học: thẻ nhiệm vụ ở trang chủ, chưa có nhiệm vụ nào xong.
  await student.goto(home);
  const card = student.getByRole('region', { name: 'Nhiệm vụ hôm nay' });
  const streakQuest = card.getByRole('listitem').filter({ hasText: 'Trả lời đúng 5 câu liên tiếp' });
  await expect(streakQuest.getByText('0/5')).toBeVisible();

  // Học bài: 5 câu đúng.
  await student.goto(`${home}/map`);
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  for (let i = 1; i <= 5; i++) {
    await student.getByRole('radio', { name: 'Blue' }).check();
    await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
    await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
    await student.getByRole('button', { name: i === 5 ? 'Hoàn thành bài học' : 'Tiếp tục' }).click();
  }

  // Màn hoàn thành: rương chặng, nhận một lần.
  await expect(student.getByRole('heading', { name: 'Hoàn thành bài học!' })).toBeVisible();
  await expect(student.getByText('Xong chặng! Em có một rương')).toBeVisible();
  await student.getByRole('button', { name: 'Mở rương' }).click();
  await expect(student.getByRole('status').filter({ hasText: /\+\d+ năng lượng/ })).toBeVisible();

  // Nhiệm vụ: đúng 5 câu đã đủ, nhận thưởng; làm lại không cộng hai lần.
  await student.goto(`${home}/quests`);
  await expect(student.getByRole('heading', { name: 'Nhiệm vụ hôm nay' }).first()).toBeVisible();
  const row = student.getByRole('listitem').filter({ hasText: 'Trả lời đúng 5 câu liên tiếp' });
  await expect(row.getByText('5/5')).toBeVisible();
  await row.getByRole('button', { name: 'Nhận' }).click();
  await expect(row.getByText('Đã nhận')).toBeVisible();
  // Rương tuần: mới 1 ngày học, chưa mở được.
  await expect(student.getByText('1/7 ngày')).toBeVisible();
  await expect(student.getByRole('button', { name: 'Mở rương' })).toHaveCount(0);
  // Chip năng lượng ở thanh trên có số dư (thưởng nhiệm vụ + rương chặng).
  await expect(student.getByRole('link', { name: /^\d+ năng lượng$/ }).first()).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('chưa đăng nhập mở /quests thì thấy lời nhắc đăng nhập, không phải khung xám mãi', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  const student = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  await student.goto(`http://${center.slug}.app.localhost:3000/quests`);
  await expect(student.getByText('Em chưa đăng nhập')).toBeVisible();
  await expect(student.getByRole('link', { name: 'Đăng nhập' })).toBeVisible();
});
