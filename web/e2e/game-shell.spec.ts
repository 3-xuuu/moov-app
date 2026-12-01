import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('khung app học sinh (C6): màn học sáng không menu trung tâm; màn game nền navy, HUD ở máy tính, ribbon và nút về ở điện thoại', async ({ page, browser, isMobile }) => {
  const { student, home } = await studentWithCourse(page, browser, 1);

  // Màn học: thanh trên có logo và tên trung tâm, KHÔNG có nút đổi trung tâm (chuyển ở menu Em).
  await student.goto(home);
  await expect(student.getByRole('button', { name: /đổi trung tâm/ })).toHaveCount(0);
  if (!isMobile) {
    await expect(student.getByRole('banner').getByText('Chạy trên Moov App')).toBeVisible();
    await expect(student.getByRole('banner').getByText(/Lv \d+/).first()).toBeVisible();
  }

  // Màn game: khung có ribbon tiêu đề; h1 của màn con chỉ còn cho trình đọc màn hình.
  await student.goto(`${home}/quests`);
  await expect(student.getByTestId('game-frame')).toBeVisible();
  await expect(student.getByRole('heading', { level: 1 }).first()).toBeAttached();
  const sheetH1 = await student.locator('.game-sheet h1').first().boundingBox();
  expect(sheetH1 === null || (sheetH1.width <= 2 && sheetH1.height <= 2)).toBe(true);
  const background = await student.getByTestId('game-frame').evaluate((el) => getComputedStyle(el).backgroundColor);
  expect(background).toBe('rgb(7, 70, 148)');

  if (isMobile) {
    // Điện thoại: nút về trang chủ và ribbon đầy đủ ở hàng đầu, không có HUD ô icon.
    await expect(student.getByRole('link', { name: 'Về trang chủ' })).toBeVisible();
    await expect(student.getByRole('navigation', { name: 'Điều hướng game' })).toBeHidden();
  } else {
    // Máy tính: HUD với tám ô icon, ô của màn đang mở sáng lên.
    const hud = student.getByRole('navigation', { name: 'Điều hướng game' });
    for (const name of ['Thách đấu', 'Luyện nói', 'Luyện viết', 'Từ vựng', 'Xếp hạng', 'Nhiệm vụ', 'Sổ tay', 'Thông báo']) {
      await expect(hud.getByRole('link', { name: new RegExp(name) })).toBeVisible();
    }
    await expect(hud.getByRole('link', { name: /Nhiệm vụ/ })).toHaveAttribute('aria-current', 'page');
    await hud.getByRole('link', { name: 'Luyện nói' }).click();
    await student.waitForURL(/\/practice\/speaking$/);
    await expect(hud.getByRole('link', { name: 'Luyện nói' })).toHaveAttribute('aria-current', 'page');
  }

  // Menu Em có mục "Trung tâm của em" để chuyển trung tâm.
  await student.goto(`${home}/me`);
  await expect(student.getByRole('heading', { name: /Trung tâm của em/ }).first()).toBeVisible();
});
