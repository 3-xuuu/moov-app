import { expect, test } from '@playwright/test';
import { arenaCorrectOptions, resetRateLimits } from './devDb';
import { answerCorrectly, enterLobby, fastArenaRules, restoreArenaRules, secondStudent } from './arenaFlow';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('thách đấu bằng mã: em tạo mã, bạn nhập mã (mã sai báo lỗi), cả hai sẵn sàng, đấu giao hữu không điểm hạng', async ({ page, browser }, testInfo) => {
  test.setTimeout(150_000);
  const before = fastArenaRules();
  try {
    const { student: anna, home, center } = await studentWithCourse(page, browser, 1);
    const bob = await secondStudent(page, browser, center.slug, home);
    await enterLobby(anna, home, 'Anna Thach');
    await enterLobby(bob, home, 'Bob Nhan');

    // Anna: sảnh có lối vào thách đấu; chọn chủ đề mặc định, tạo mã 6 ký tự.
    await anna.getByRole('link', { name: /Thách đấu bạn bằng mã/ }).click();
    await expect(anna).toHaveURL(/\/arena\/challenge$/);
    await anna.getByRole('button', { name: 'Tạo mã thách đấu' }).click();
    await expect(anna.getByText('Đang chờ bạn nhập mã…')).toBeVisible();
    const code = ((await anna.locator('main p[aria-label]').first().getAttribute('aria-label')) ?? '').replace(/\s/g, '');
    expect(code).toMatch(/^[A-HJKMNP-Z2-9]{6}$/);
    await expect(anna.getByText(/Mã hết hạn sau \d+ phút/)).toBeVisible();
    await anna.screenshot({ path: testInfo.outputPath('challenge-waiting.png') });

    // Bob: mã sai báo lỗi, mã đúng vào thách đấu của Anna.
    await bob.goto(`${home}/arena/challenge`);
    const input = bob.getByLabel('Mã thách đấu');
    await input.fill('AAAAAA'.replace('A', code[0] === 'A' ? 'B' : 'A'));
    await bob.getByRole('button', { name: 'Vào thách đấu' }).click();
    await expect(bob.getByText('Không tìm thấy thách đấu. Kiểm tra lại mã nhé.')).toBeVisible();
    await input.fill(code.toLowerCase());
    await bob.getByRole('button', { name: 'Vào thách đấu' }).click();
    await expect(bob.getByText('Em đã vào thách đấu của Anna Thach.')).toBeVisible();
    await expect(anna.getByText('Bob Nhan đã nhận lời!')).toBeVisible({ timeout: 15_000 });
    await anna.screenshot({ path: testInfo.outputPath('challenge-ready.png') });

    // Cả hai sẵn sàng thì sang màn trận.
    await anna.getByRole('button', { name: 'Sẵn sàng', exact: true }).click();
    await expect(anna.getByText('Em đã sẵn sàng. Đang chờ Bob Nhan…')).toBeVisible();
    await expect(bob.getByText('Anna Thach đã sẵn sàng.')).toBeVisible({ timeout: 15_000 });
    await bob.getByRole('button', { name: 'Sẵn sàng', exact: true }).click();
    await expect(anna).toHaveURL(/\/arena\/match\/[0-9a-f-]{36}$/, { timeout: 20_000 });
    await expect(bob).toHaveURL(/\/arena\/match\/[0-9a-f-]{36}$/, { timeout: 20_000 });
    const correct = arenaCorrectOptions(anna.url().split('/').pop() as string);
    expect(correct).toHaveLength(3);
    for (const questionNo of [1, 2, 3]) {
      await answerCorrectly(anna, correct, questionNo, 3);
      await answerCorrectly(bob, correct, questionNo, 3);
    }

    // Trận giao hữu (hai em cùng đúng cả ba câu): có kết quả nhưng nói rõ không đổi điểm hạng và không thưởng năng lượng.
    await expect(anna.getByText('Đây là trận giao hữu: không đổi điểm hạng và không có thưởng năng lượng.')).toBeVisible({ timeout: 15_000 });
    await expect(anna.getByText(/\+\d+ điểm hạng/)).toHaveCount(0);
    expect(await anna.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    await bob.context().close();
  } finally {
    restoreArenaRules(before);
  }
});

test('thách đấu bằng mã: người tạo huỷ thì bạn không còn thấy', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { student: anna, home, center } = await studentWithCourse(page, browser, 1);
  const bob = await secondStudent(page, browser, center.slug, home);
  await enterLobby(anna, home, 'Anna Huy');
  await enterLobby(bob, home, 'Bob Huy');

  await anna.goto(`${home}/arena/challenge`);
  await anna.getByRole('button', { name: 'Tạo mã thách đấu' }).click();
  const code = ((await anna.locator('main p[aria-label]').first().getAttribute('aria-label')) ?? '').replace(/\s/g, '');

  await bob.goto(`${home}/arena/challenge`);
  await bob.getByLabel('Mã thách đấu').fill(code);
  await bob.getByRole('button', { name: 'Vào thách đấu' }).click();
  await expect(bob.getByRole('button', { name: 'Rời thách đấu' })).toBeVisible();

  // Anna huỷ: Bob (đang hỏi mỗi giây) quay về màn tạo/nhập mã.
  await anna.getByRole('button', { name: 'Huỷ thách đấu' }).click();
  await expect(anna.getByRole('button', { name: 'Tạo mã thách đấu' })).toBeVisible();
  await expect(bob.getByRole('button', { name: 'Tạo mã thách đấu' })).toBeVisible({ timeout: 15_000 });
  await bob.context().close();
});
