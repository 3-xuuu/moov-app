import { expect, test } from '@playwright/test';
import { resetRateLimits, setSetting, setStudentXp, settingValue } from './devDb';
import { finishLesson, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('cửa hàng: thiếu năng lượng thì không mua được, đủ thì mua, mặc, bỏ ra; hồ sơ hiện trang phục', async ({ page, browser }) => {
  // Rương chặng đặt đủ lớn để mua Hiệp sĩ (600): kiếm năng lượng bằng đường thật (làm xong chặng, nhận rương).
  const before = settingValue('chest.module_energy');
  setSetting('chest.module_energy', '700');
  try {
    const { student, home } = await studentWithCourse(page, browser, 1);

    // Cấp 1: Hiệp sĩ mở ở cấp 8 (V79), chưa có nút Mua, chỉ ghi cấp cần.
    await student.goto(`${home}/shop`);
    await expect(student.getByRole('heading', { name: 'Cửa hàng' })).toBeVisible();
    await student.getByRole('button', { name: /Hiệp sĩ Moov/ }).click();
    await expect(student.getByRole('button', { name: /^Mua/ })).toHaveCount(0);
    await expect(student.getByText(/Em đạt cấp 8 thì mở được món này/)).toBeVisible();

    await finishLesson(student, home, 1);
    await student.getByRole('button', { name: 'Mở rương' }).click();
    await expect(student.getByRole('status').filter({ hasText: '+700 năng lượng' })).toBeVisible();

    // Đủ XP cho cấp 8 thì Hiệp sĩ mua được.
    setStudentXp(new URL(home).hostname.split('.')[0], 100_000);
    // Mua Hiệp sĩ: số dư còn 100, món chuyển sang "Đang dùng" sau khi mặc. Vừa lên cấp 8 nên hộp chúc mừng hiện trước, đóng nó đã.
    await student.goto(`${home}/shop`);
    await student.getByRole('dialog', { name: /Em lên cấp/ }).getByRole('button', { name: 'Tiếp tục học' }).click();
    await student.getByRole('button', { name: /Hiệp sĩ Moov/ }).click();
    await student.getByRole('button', { name: /^Mua/ }).click();
    await expect(student.getByRole('button', { name: 'Mặc' })).toBeVisible();
    await expect(student.getByText('Em có 100 năng lượng')).toBeVisible();
    await student.getByRole('button', { name: 'Mặc' }).click();
    await expect(student.getByRole('button', { name: 'Bỏ ra' })).toBeVisible();
    await expect(student.getByRole('button', { name: /Hiệp sĩ Moov/ }).getByText('Đang dùng')).toBeVisible();

    // Món đắt hơn số dư vẫn bị khoá.
    await student.getByRole('button', { name: /Nhà thám hiểm/ }).click();
    await expect(student.getByRole('button', { name: /^Mua/ })).toBeDisabled();
    // Khung Rồng Lửa cần huy hiệu Top 3 tuần: chưa mở.
    await student.getByRole('button', { name: 'Khung avatar' }).click();
    await student.getByRole('button', { name: /Khung Rồng Lửa/ }).click();
    await expect(student.getByText(/Mở khi em có huy hiệu/)).toBeVisible();

    // Hồ sơ hiện trang phục đang mặc, và avatar nhỏ ở thanh trên cũng mặc bộ đó (Moov AI mặc đồ đã mua).
    await student.goto(`${home}/profile`);
    await expect(student.locator('img[src="/site/shop/outfit-knight-bust.webp"]').filter({ visible: true }).first()).toBeVisible();
    // Avatar nhỏ cũng mặc bộ đó: HUD ở máy tính (màn game), thanh tab dưới ở điện thoại.
    const small = test.info().project.name === 'desktop' ? student.getByRole('banner') : student.getByRole('navigation').last();
    await expect(small.locator('img[src="/site/shop/outfit-knight-bust.webp"]').filter({ visible: true }).first()).toBeVisible();
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  } finally {
    setSetting('chest.module_energy', before);
  }
});

test('cửa hàng khoá món theo cấp; lên cấp thì hộp chúc mừng hiện cấp mới và món vừa mở', async ({ page, browser }) => {
  const { student, home } = await studentWithCourse(page, browser, 1);
  const slug = new URL(home).hostname.split('.')[0];
  await finishLesson(student, home, 1);

  // Cấp 1: Dây chuyền DJ (cấp 2) ghi "Mở ở cấp 2" và không mua được.
  await student.goto(`${home}/shop`);
  await expect(student.getByRole('button', { name: /DJ/ }).getByText('Mở ở cấp 2')).toBeVisible();
  await student.getByRole('button', { name: /DJ/ }).click();
  await expect(student.getByText(/Em đạt cấp 2 thì mở được món này/)).toBeVisible();
  await expect(student.getByRole('button', { name: /^Mua/ })).toHaveCount(0);

  // Máy này đã thấy cấp 1 (hộp chỉ chúc mừng khi cấp TĂNG so với lần trước). XP đủ cấp 2: tải lại thì hộp hiện.
  await student.goto(home);
  await expect(student.getByRole('dialog')).toHaveCount(0);
  setStudentXp(slug, 100_000);
  await student.goto(home);
  const dialog = student.getByRole('dialog', { name: /Em lên cấp \d+!/ });
  await expect(dialog).toBeVisible();
  await expect(dialog.getByText('Món vừa mở ở cửa hàng')).toBeVisible();
  await expect(dialog.getByText(/DJ/)).toBeVisible();
  await dialog.getByRole('button', { name: 'Tiếp tục học' }).click();
  await expect(dialog).toHaveCount(0);
  // Đã thấy cấp mới: tải lại không hiện lại.
  await student.reload();
  await expect(student.getByRole('dialog')).toHaveCount(0);
});
