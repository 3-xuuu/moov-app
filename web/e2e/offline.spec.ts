import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('mất mạng giữa bài: lần nộp được giữ trên máy, làm tiếp được, có mạng thì tự gửi và tính điểm một lần (U17)', async ({ page, browser }, testInfo) => {
  test.setTimeout(120_000);
  const { student, home } = await studentWithCourse(page, browser, 2);

  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('radio', { name: 'Blue' })).toBeVisible();

  // Mất mạng: nộp câu 1, thanh "Đã lưu trên máy" thay cho kết quả, banner đếm số bài chờ gửi.
  await student.context().setOffline(true);
  await student.getByRole('radio', { name: 'Blue' }).check();
  await student.getByRole('button', { name: 'Lưu bài, làm tiếp' }).click();
  await expect(student.getByText('Đã lưu trên máy', { exact: true })).toBeVisible();
  await expect(student.getByText('1 bài đang chờ gửi')).toBeVisible();
  await student.screenshot({ path: `${testInfo.outputPath('offline-queued')}.png` });

  // Làm tiếp câu 2 vẫn không có mạng: giữ thêm một lần nộp.
  await student.getByRole('button', { name: 'Tiếp tục' }).click();
  await student.getByRole('radio', { name: 'Blue' }).check();
  await student.getByRole('button', { name: 'Lưu bài, làm tiếp' }).click();
  await expect(student.getByText('2 bài đang chờ gửi')).toBeVisible();

  // Có mạng lại: cả hai lần nộp tự gửi, banner biến mất.
  await student.context().setOffline(false);
  await expect(student.getByText(/bài đang chờ gửi/)).toHaveCount(0, { timeout: 30_000 });

  // Điểm được tính đúng một lần (hai câu đúng liên tiếp), kể cả sau khi tải lại: gửi lặp không cộng thêm.
  await student.reload();
  await student.goto(`${home}/quests`);
  const streak = student.getByRole('listitem').filter({ hasText: 'Trả lời đúng 5 câu liên tiếp' });
  await expect(streak.getByText('2/5')).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
