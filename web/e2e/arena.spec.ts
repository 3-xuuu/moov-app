import { expect, test } from '@playwright/test';
import { arenaCorrectOptions, resetRateLimits } from './devDb';
import { answerCorrectly, enterLobby, EVENTS, fastArenaRules, restoreArenaRules, secondStudent } from './arenaFlow';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('đấu trường: hai em cùng trung tâm xếp hàng, ghép trận, trả lời, ra kết quả có điểm hạng; mất mạng giữa trận rồi nối lại', async ({ page, browser }, testInfo) => {
  test.setTimeout(150_000);
  const before = fastArenaRules();
  try {
    const { student: anna, home, center } = await studentWithCourse(page, browser, 1);
    const bob = await secondStudent(page, browser, center.slug, home);
    await enterLobby(anna, home, 'Anna Nhanh');
    await enterLobby(bob, home, 'Bob Chậm');

    await bob.route(EVENTS, (route) => route.abort());
    await anna.getByRole('button', { name: 'Tìm trận 1 vs 1' }).click();
    await expect(anna.getByRole('status').filter({ hasText: 'Đang tìm đối thủ' })).toBeVisible();
    await bob.getByRole('button', { name: 'Tìm trận 1 vs 1' }).click();

    // Ghép trận: cả hai sang màn trận; màn đếm ngược có tên đối thủ.
    await expect(anna).toHaveURL(/\/arena\/match\/[0-9a-f-]{36}$/);
    await expect(bob).toHaveURL(/\/arena\/match\/[0-9a-f-]{36}$/);
    const matchId = anna.url().split('/').pop() as string;
    await expect(anna.getByText('Bob Chậm')).toBeVisible();
    const correct = arenaCorrectOptions(matchId);
    expect(correct).toHaveLength(3);

    // Câu 1: Anna trả lời đúng ngay. Bob bị chặn luồng SSE (như proxy đệm hay mất mạng): trận vẫn chạy bằng hỏi định kỳ, có dải "Mất kết nối".
    await answerCorrectly(anna, correct, 1, 3);
    await expect(anna.getByText('Em đã chọn. Chờ các bạn…')).toBeVisible();
    await expect(bob.getByText('Mất kết nối, đang nối lại…')).toBeVisible({ timeout: 20_000 });
    await expect(bob.getByText(/Câu \d\/3/)).toBeVisible();
    // Bỏ chặn: EventSource tự nối lại, nhận ảnh chụp mới nhất và dải biến mất.
    await bob.unroute(EVENTS);
    await expect(bob.getByText('Mất kết nối, đang nối lại…')).toBeHidden({ timeout: 30_000 });

    // Bob bỏ câu 1; câu 2 và 3 cả hai đều đúng.
    for (const questionNo of [2, 3]) {
      await answerCorrectly(anna, correct, questionNo, 3);
      await answerCorrectly(bob, correct, questionNo, 3);
    }

    // Kết quả: có tiêu đề kết quả, điểm hạng thật, nút Đấu lại; Anna đúng nhiều câu hơn nên thắng.
    await expect(anna.getByRole('heading', { level: 1 })).toHaveText('Chiến thắng!', { timeout: 30_000 });
    await expect(anna.getByText(/\+\d+ điểm hạng/)).toBeVisible({ timeout: 15_000 });
    await expect(anna.getByRole('link', { name: 'Đấu lại' })).toBeVisible();
    await expect(bob.getByRole('heading', { level: 1 })).toContainText('thua', { timeout: 30_000 });
    await expect(bob.getByText(/\d+ điểm hạng/)).toBeVisible({ timeout: 15_000 });
    await anna.screenshot({ path: testInfo.outputPath('arena-result.png') });

    // "Đấu lại": về sảnh và xếp hàng ngay (không bị chuyển ngược về trận vừa xong vì hàng chờ cũ còn trong bộ nhớ đệm), rồi huỷ.
    await anna.getByRole('link', { name: 'Đấu lại' }).click();
    await expect(anna.getByRole('status').filter({ hasText: 'Đang tìm đối thủ' })).toBeVisible();
    await expect(anna).toHaveURL(/\/arena$/);
    await anna.getByRole('button', { name: 'Huỷ tìm trận' }).click();
    await expect(anna.getByRole('button', { name: 'Tìm trận 1 vs 1' })).toBeVisible();

    // Điểm hạng đã đổi, trận hiện ở "Trận gần đây".
    await expect(anna.getByRole('heading', { name: 'Trận gần đây' })).toBeVisible();
    await expect(anna.getByText('Toán nhanh').first()).toBeVisible();
    expect(await anna.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    await bob.context().close();
  } finally {
    restoreArenaRules(before);
  }
});

test('đấu trường: huỷ tìm trận, và mở trận ở tab thứ hai thì tab đầu được báo (không nối lại đá nhau)', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const before = fastArenaRules();
  try {
    const { student: anna, home, center } = await studentWithCourse(page, browser, 1);
    const bob = await secondStudent(page, browser, center.slug, home);
    await enterLobby(anna, home, 'Anna Hai Tab');
    await enterLobby(bob, home, 'Bob Hai Tab');

    // Huỷ: về lại màn chọn, không bị giữ trong hàng chờ.
    await anna.getByRole('button', { name: 'Tìm trận 1 vs 1' }).click();
    await expect(anna.getByRole('button', { name: 'Huỷ tìm trận' })).toBeVisible();
    await anna.getByRole('button', { name: 'Huỷ tìm trận' }).click();
    await expect(anna.getByRole('button', { name: 'Tìm trận 1 vs 1' })).toBeVisible();

    await anna.getByRole('button', { name: 'Tìm trận 1 vs 1' }).click();
    await bob.getByRole('button', { name: 'Tìm trận 1 vs 1' }).click();
    await expect(anna).toHaveURL(/\/arena\/match\/[0-9a-f-]{36}$/);
    const matchUrl = anna.url();
    await expect(anna.getByText('Câu 1/3')).toBeVisible();

    // Tab thứ hai của Anna mở cùng trận: tab đầu nhận `end: replaced` và hiện nút "Chơi ở đây".
    const second = await anna.context().newPage();
    await second.goto(matchUrl);
    await expect(second.getByText(/Câu \d\/3/)).toBeVisible();
    await expect(anna.getByRole('heading', { name: 'Trận đang mở ở nơi khác' })).toBeVisible();
    await anna.getByRole('button', { name: 'Chơi ở đây' }).click();
    await expect(second.getByRole('heading', { name: 'Trận đang mở ở nơi khác' })).toBeVisible();
    await bob.context().close();
  } finally {
    restoreArenaRules(before);
  }
});
