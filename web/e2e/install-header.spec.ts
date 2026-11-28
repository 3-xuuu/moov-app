import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

// Chỉ máy cảm ứng (project phone) có "Thêm vào màn hình chính".
test('điện thoại: gợi ý cài app ở trang chủ ẩn được, luôn có ở menu Em; thanh trên chỉ chuỗi ngày, năng lượng, avatar; tắt âm thanh hiệu ứng', async ({ page, browser }, testInfo) => {
  test.skip(testInfo.project.name !== 'phone', 'gợi ý cài app và thanh trên gọn chỉ dành cho điện thoại');
  const { student, home } = await studentWithCourse(page, browser, 1);

  await student.goto(home);
  const guide = student.getByRole('region', { name: 'Thêm app vào màn hình chính' });
  await expect(guide).toBeVisible();
  // Figma V3-07: không chuông, không chip cấp ở thanh trên điện thoại.
  await expect(student.getByRole('banner').getByRole('link', { name: /^Thông báo/ })).toBeHidden();
  await expect(student.getByRole('banner').getByRole('link', { name: /Cấp/ })).toBeHidden();
  await expect(student.getByRole('banner').getByRole('link', { name: 'Em', exact: true })).toBeVisible();

  await guide.getByRole('button', { name: 'Để sau' }).click();
  await expect(guide).toBeHidden();
  await student.reload();
  await expect(student.getByRole('region', { name: 'Thêm app vào màn hình chính' })).toHaveCount(0);

  await student.goto(`${home}/me`);
  await expect(student.getByRole('region', { name: 'Thêm app vào màn hình chính' })).toBeVisible();

  // Âm thanh hiệu ứng (Figma V3-17): bật mặc định, tắt được, nhớ sau khi tải lại.
  const sound = student.getByRole('switch', { name: 'Âm thanh hiệu ứng' });
  await expect(sound).toHaveAttribute('aria-checked', 'true');
  await sound.click();
  await expect(sound).toHaveAttribute('aria-checked', 'false');
  await student.reload();
  await expect(student.getByRole('switch', { name: 'Âm thanh hiệu ứng' })).toHaveAttribute('aria-checked', 'false');
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
