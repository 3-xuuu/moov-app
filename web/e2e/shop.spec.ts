import { expect, test } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { finishLesson, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('cửa hàng: thiếu năng lượng thì không mua được, đủ thì mua, mặc, bỏ ra; hồ sơ hiện trang phục', async ({ page, browser }) => {
  // Rương chặng đặt đủ lớn để mua Hiệp sĩ (600): kiếm năng lượng bằng đường thật (làm xong chặng, nhận rương).
  const before = settingValue('chest.module_energy');
  setSetting('chest.module_energy', '700');
  try {
    const { student, home } = await studentWithCourse(page, browser, 1);

    // Chưa có năng lượng: nút Mua khoá, báo còn thiếu bao nhiêu.
    await student.goto(`${home}/shop`);
    await expect(student.getByRole('heading', { name: 'Cửa hàng' })).toBeVisible();
    await student.getByRole('button', { name: /Hiệp sĩ Moov/ }).click();
    await expect(student.getByRole('button', { name: /^Mua/ })).toBeDisabled();
    await expect(student.getByText('Còn thiếu 600 năng lượng')).toBeVisible();

    await finishLesson(student, home, 1);
    await student.getByRole('button', { name: 'Mở rương' }).click();
    await expect(student.getByRole('status').filter({ hasText: '+700 năng lượng' })).toBeVisible();

    // Mua Hiệp sĩ: số dư còn 100, món chuyển sang "Đang dùng" sau khi mặc.
    await student.goto(`${home}/shop`);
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
    await expect(student.locator('img[src="/site/shop/outfit-knight.webp"]').first()).toBeVisible();
    await expect(student.getByRole('banner').locator('img[src="/site/shop/outfit-knight.webp"]')).toBeVisible();
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  } finally {
    setSetting('chest.module_energy', before);
  }
});
