import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * Khoá nhiều ngôn ngữ (V84): em chọn "Học bằng" ngay sau khi kích hoạt (chọn sẵn theo ngôn ngữ app), đổi lại ở bản đồ khoá bất cứ lúc nào, và
 * chữ của khoá, bài và câu hỏi đổi theo; tiến độ giữ nguyên.
 */
test('em chọn ngôn ngữ học sau khi kích hoạt, bản đồ không hỏi lại', async ({ page, browser }) => {
  const { student, home } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, null, 0, true);

  // Kích hoạt xong: hỏi "Học bằng", chọn sẵn Tiếng Việt (ngôn ngữ app của em).
  const group = student.getByRole('radiogroup', { name: 'Học bằng' });
  await expect(group).toBeVisible();
  await expect(group.getByRole('radio', { name: 'Tiếng Việt' })).toBeChecked();
  await group.getByRole('radio', { name: 'English' }).click();
  await expect(group.getByRole('radio', { name: 'English' })).toBeChecked();
  await group.getByRole('radio', { name: 'Tiếng Việt' }).click();
  await expect(group.getByRole('radio', { name: 'Tiếng Việt' })).toBeChecked();

  // Bản đồ khoá không còn ô "Học bằng" (chỉ hỏi sau khi kích hoạt): đang học bằng Tiếng Việt nên tên khoá và bài là bản Việt.
  await student.goto(`${home}/map`);
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  await expect(student.getByRole('radiogroup', { name: 'Học bằng' })).toHaveCount(0);
  await expect(student.getByRole('heading', { name: 'Cambridge Movers bản Việt' }).first()).toBeVisible();
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByText('Chọn màu xanh (1)')).toBeVisible();
  await student.getByRole('radio', { name: 'Xanh dương' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
});
