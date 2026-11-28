import { expect, test } from '@playwright/test';
import { addNotification, resetRateLimits } from './devDb';
import { finishLesson, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('thông báo và lịch sử: chuông có số chưa đọc, mở thông báo, đánh dấu đã đọc, lịch sử có bài vừa học', async ({ page, browser }) => {
  const { center, student, home } = await studentWithCourse(page, browser, 1);
  addNotification(center.slug, 'RANK_UP', '{"from":9,"to":4}');
  addNotification(center.slug, 'COURSE_EXPIRING', '{"courseTitle":"Cambridge Movers","daysLeft":9}');

  // Điện thoại (Figma V3-07) không có chuông ở thanh trên: lối vào là dòng "Thông báo" ở menu "Em".
  const phone = (student.viewportSize()?.width ?? 1280) < 640;
  if (phone) {
    await student.goto(`${home}/me`);
    await expect(student.getByRole('link', { name: /2 thông báo chưa đọc/ })).toBeVisible();
    await student.getByRole('link', { name: /2 thông báo chưa đọc/ }).click();
  } else {
    await student.goto(home);
    await expect(student.getByRole('link', { name: 'Thông báo, 2 chưa đọc' })).toBeVisible();
    await student.getByRole('link', { name: 'Thông báo, 2 chưa đọc' }).click();
  }
  await expect(student.getByRole('heading', { name: 'Thông báo', exact: true })).toBeVisible();
  await expect(student.getByText('Em lên hạng 4 tuần này')).toBeVisible();
  await expect(student.getByText('Khoá Cambridge Movers còn 9 ngày')).toBeVisible();

  // Đánh dấu cả hộp thư: chuông hết số, nút biến mất.
  await student.getByRole('button', { name: 'Đánh dấu đã đọc' }).click();
  await expect(student.getByRole('button', { name: 'Đánh dấu đã đọc' })).toHaveCount(0);
  if (!phone) await expect(student.getByRole('link', { name: 'Thông báo', exact: true })).toBeVisible();

  // Lịch sử: chưa học gì thì trống; học xong một bài thì có dòng hôm nay.
  await expect(student.getByText('Chưa có bài nào trong khoảng này.')).toBeVisible();
  await finishLesson(student, home, 1);
  await student.goto(`${home}/notifications`);
  await expect(student.getByRole('heading', { name: 'Hôm nay' })).toBeVisible();
  await expect(student.getByText('Colours')).toBeVisible();
  await student.getByRole('button', { name: '30 ngày' }).click();
  await expect(student.getByText('Colours')).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('chưa đăng nhập mở /notifications thì thấy lời nhắc đăng nhập', async ({ page, browser }) => {
  const { center } = await studentWithCourse(page, browser, 1);
  const anon = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  await anon.goto(`http://${center.slug}.app.localhost:3000/notifications`);
  await expect(anon.getByText('Em chưa đăng nhập')).toBeVisible();
});
