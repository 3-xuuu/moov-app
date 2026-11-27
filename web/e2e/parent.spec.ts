import { expect, test } from '@playwright/test';
import { latestOtp, resetRateLimits } from './devDb';
import { finishLesson, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('chế độ phụ huynh: đặt PIN bằng OTP, xem tổng quan, đổi cài đặt, khoá, nhập lại PIN, PIN yếu và sai PIN', async ({ page, browser }) => {
  const { student, home, email } = await studentWithCourse(page, browser, 1);
  await finishLesson(student, home, 1);

  // Chưa có PIN: đặt PIN. Gửi OTP tới email, PIN yếu bị từ chối, PIN khác nhau bị báo.
  await student.goto(`${home}/parent`);
  await expect(student.getByRole('heading', { name: 'Đặt mã PIN phụ huynh' })).toBeVisible();
  await student.getByRole('button', { name: 'Gửi mã xác minh' }).click();
  await student.getByLabel('Mã xác minh 6 số').fill(latestOtp(email, 'parent-pin-otp'));
  await student.getByLabel('PIN mới (4 số)').fill('1111');
  await student.getByLabel('Nhập lại PIN').fill('1111');
  await student.getByRole('button', { name: 'Lưu PIN' }).click();
  await expect(student.getByText('PIN quá dễ đoán')).toBeVisible();
  await student.getByLabel('PIN mới (4 số)').fill('4827');
  await student.getByLabel('Nhập lại PIN').fill('4828');
  await student.getByRole('button', { name: 'Lưu PIN' }).click();
  await expect(student.getByText('Hai lần nhập PIN chưa giống nhau.')).toBeVisible();
  await student.getByLabel('Nhập lại PIN').fill('4827');
  await student.getByRole('button', { name: 'Lưu PIN' }).click();

  // Đặt xong là vào thẳng tổng quan: có bài học vừa xong và thời gian học.
  await expect(student.getByRole('heading', { name: 'Con học thế nào?' })).toBeVisible();
  await expect(student.getByText('Bài học xong')).toBeVisible();
  await expect(student.getByText('Cambridge Movers').first()).toBeVisible();

  // AI Credit và nhật ký AI của con (chưa dùng AI nên trống).
  await expect(student.getByRole('heading', { name: 'AI Credit', exact: true })).toBeVisible();
  await expect(student.getByText('Con chưa dùng AI lần nào.')).toBeVisible();

  // Cài đặt: giới hạn 30 phút, bật báo cáo tuần; lưu xong hiện "Đã lưu" và giữ nguyên khi tải lại.
  await student.getByLabel('Giới hạn thời gian học mỗi ngày').selectOption('30');
  await student.getByLabel('Gửi báo cáo tuần qua email').check();
  await student.getByRole('button', { name: 'Lưu cài đặt' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Đã lưu' })).toBeVisible();

  // Khoá lại: ô nhập PIN, sai PIN bị báo, đúng PIN vào lại.
  await student.getByRole('button', { name: 'Về app của con' }).click();
  await expect(student.getByRole('heading', { name: 'Nhập mã PIN phụ huynh' })).toBeVisible();
  await expect(student.getByText('Bài học xong')).toHaveCount(0); // dữ liệu phụ huynh không còn trên màn
  await student.getByLabel('Mã PIN phụ huynh').fill('0000');
  await student.getByRole('button', { name: 'Mở khu phụ huynh' }).click();
  await expect(student.getByText('PIN không đúng.')).toBeVisible();
  await student.getByLabel('Mã PIN phụ huynh').fill('4827');
  await student.getByRole('button', { name: 'Mở khu phụ huynh' }).click();
  await expect(student.getByRole('heading', { name: 'Con học thế nào?' })).toBeVisible();
  await expect(student.getByLabel('Giới hạn thời gian học mỗi ngày')).toHaveValue('30');
  await expect(student.getByLabel('Gửi báo cáo tuần qua email')).toBeChecked();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('chưa đăng nhập mở /parent thì thấy lời nhắc đăng nhập', async ({ page, browser }) => {
  const { center } = await studentWithCourse(page, browser, 1);
  const anon = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  await anon.goto(`http://${center.slug}.app.localhost:3000/parent`);
  await expect(anon.getByText('Em chưa đăng nhập')).toBeVisible();
});
