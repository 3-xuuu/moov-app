import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { secondStudent } from './arenaFlow';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('mời bạn: link /moi/<mã> ghi cookie, bạn kích hoạt xong thì hiện trong danh sách đã mời; mã sai dạng không ghi gì', async ({ page, browser }, testInfo) => {
  test.setTimeout(120_000);
  const { student: anna, home, center } = await studentWithCourse(page, browser, 1);
  await anna.goto(`${home}/refer`);
  await expect(anna.getByRole('heading', { name: 'Rủ bạn cùng học', level: 2 })).toBeVisible();
  const linkText = (await anna.locator('main p.num').first().textContent()) ?? '';
  const match = /\/moi\/([A-HJKMNP-Z2-9]{8})$/.exec(linkText.trim());
  expect(match, linkText).not.toBeNull();
  const code = (match as RegExpExecArray)[1];
  await expect(anna.getByText('Em chưa mời bạn nào.')).toBeVisible();
  await expect(anna.getByText(/Tháng này em đã dùng 0\/\d+ lượt mời/)).toBeVisible();
  await anna.screenshot({ path: testInfo.outputPath('refer-empty.png') });

  // Mã sai dạng: vẫn tới trang kích hoạt nhưng không có cookie.
  const stranger = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  await stranger.goto(`${home}/moi/ILO0ILO0`);
  await expect(stranger).toHaveURL(/\/activate$/);
  expect((await stranger.context().cookies()).some((cookie) => cookie.name === 'moov_ref')).toBe(false);
  await stranger.context().close();

  // Bạn vào bằng link mời rồi kích hoạt mã: cookie được dùng và bỏ đi.
  const friend = await secondStudent(page, browser, center.slug, home, code);
  await expect.poll(async () => (await friend.context().cookies()).some((cookie) => cookie.name === 'moov_ref')).toBe(false);
  await expect(async () => {
    await anna.reload();
    await expect(anna.getByText('Đang chờ bạn học bài đầu tiên')).toBeVisible({ timeout: 2000 });
  }).toPass({ timeout: 20_000 });
  await expect(anna.getByText('Bạn đã mời · 1')).toBeVisible();
  await expect(anna.getByText(/Tháng này em đã dùng 1\/\d+ lượt mời/)).toBeVisible();
  await anna.screenshot({ path: testInfo.outputPath('refer-invited.png') });
  expect(await anna.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await friend.context().close();
});
