import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('Luyện nói và Luyện viết: danh sách bài có loại bài tập đó, mở được bài, loại lạ là 404', async ({ page, browser }) => {
  // Bài đầu có một câu Nói; đề IELTS mock có phần Writing.
  const { student, home } = await studentWithCourse(page, browser, 1, false, false, true, false, true);

  await student.goto(`${home}/practice/speaking`);
  await expect(student.getByRole('heading', { level: 1, name: 'Luyện nói' })).toBeVisible();
  const speaking = student.getByRole('list', { name: 'Luyện nói' }).getByRole('listitem');
  await expect(speaking).toHaveCount(1);
  await expect(speaking.first().getByText('0/1 bài nói')).toBeVisible();
  // Bài không thuộc hệ thi nào nằm ở mục "Bài trong khoá học"; chỉ một mục thì không có nút chọn hệ.
  await expect(student.getByText('Bài trong khoá học: chưa làm 1 đề.')).toBeVisible();
  await expect(student.getByRole('group', { name: 'Hệ thi' })).toHaveCount(0);
  await speaking.first().getByRole('link', { name: /Làm đề này/ }).click();
  await student.waitForURL(/\/courses\/[^/]+\/lessons\/[^/]+\?only=SPEAKING$/);

  await student.goto(`${home}/practice/writing`);
  await expect(student.getByRole('heading', { level: 1, name: 'Luyện viết' })).toBeVisible();
  const writing = student.getByRole('list', { name: 'Luyện viết' }).getByRole('listitem');
  await expect(writing).toHaveCount(1);
  await expect(writing.first().getByText('IELTS mock')).toBeVisible();
  await writing.first().getByRole('link', { name: /Làm đề này/ }).click();
  await student.waitForURL(/\/courses\/[^/]+\/exams\/[^/]+$/);

  // Đường vào ở trang Em, và loại lạ không có trang.
  await student.goto(`${home}/me`);
  await expect(student.getByRole('link', { name: /Luyện tập/ }).first()).toBeVisible();
  await student.goto(`${home}/practice/listening`);
  await expect(student.getByRole('heading', { level: 1, name: 'Nghe' })).toBeVisible();
  await student.goto(`${home}/practice/reading`);
  await expect(student.getByRole('heading', { level: 1, name: 'Đọc' })).toBeVisible();
  await student.goto(`${home}/practice/unknown`);
  await expect(student.getByText(/404|could not be found|Không tìm thấy/i).first()).toBeVisible();
});
