import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('đề IELTS: danh sách đề, làm từng phần có đồng hồ riêng, band theo bảng quy đổi, giáo viên chấm Writing thì có điểm tổng', async ({ page, browser }, testInfo) => {
  test.setTimeout(150_000);
  const { student, home, center, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, true);

  // Danh sách đề: đề IELTS·TOEIC có giờ từng phần.
  await student.goto(`${home}/exams`);
  await expect(student.getByRole('heading', { level: 1, name: 'Phòng thi' })).toBeVisible();
  const card = student.getByRole('listitem').filter({ hasText: 'IELTS mock' });
  await expect(card).toContainText('Listening');
  await expect(card).toContainText('Em chưa làm đề này.');
  await card.getByRole('link', { name: 'Xem đề' }).click();

  // Phòng thi: bắt đầu (giờ chạy từ đây), phần Listening trước, các phần khác chưa lộ.
  await student.getByRole('button', { name: 'Bắt đầu thi' }).click();
  await expect(student.getByRole('list', { name: 'Các phần của đề' }).getByRole('listitem')).toHaveCount(3);
  await expect(student.getByText('The giraffe is the tallest land animal.')).toBeVisible();
  await expect(student.getByText('Pick blue')).toHaveCount(0);
  await expect(student.getByText('Describe your city.')).toHaveCount(0);
  await student.screenshot({ path: testInfo.outputPath('ielts-listening.png') });

  // Trả lời đúng cả hai câu con của bài đọc, rồi sang phần kế (có hộp xác nhận vì phần khoá không quay lại được).
  await student.getByRole('radio', { name: 'Giraffe' }).check();
  await student.getByRole('radio', { name: 'Sai (False)' }).check();
  await expect(student.getByText('đã lưu').first()).toBeVisible();
  await student.getByRole('button', { name: 'Nộp phần này, sang phần kế' }).click();
  await expect(student.getByRole('alertdialog')).toContainText('Sang phần kế?');
  await student.getByRole('button', { name: 'Sang phần kế', exact: true }).click();
  await expect(student.getByText('Pick blue')).toBeVisible();
  await expect(student.getByText('The giraffe is the tallest land animal.')).toHaveCount(0);

  await student.getByRole('radio', { name: 'Blue' }).check();
  await expect(student.getByText('đã lưu').first()).toBeVisible();
  await student.getByRole('button', { name: 'Nộp phần này, sang phần kế' }).click();
  await student.getByRole('button', { name: 'Sang phần kế', exact: true }).click();
  await expect(student.getByText('Describe your city.')).toBeVisible();
  // Phần chỉ có bài viết là phòng viết: điện thoại chuyển sang tab "Bài viết".
  const writeTab = student.getByRole('tab', { name: 'Bài viết' });
  if (await writeTab.isVisible()) await writeTab.click();
  await student.getByRole('textbox').first().fill('My city is lovely and big.');
  await expect(student.getByText('đã lưu').first()).toBeVisible();

  // Phần cuối: nộp bài. Listening thô 2 -> 7.0, Reading thô 1 -> 6.0; Writing chờ giáo viên chấm nên chưa có band tổng.
  await student.getByRole('button', { name: 'Nộp bài' }).click();
  await expect(student.getByText('Chờ giáo viên chấm Writing').first()).toBeVisible({ timeout: 20_000 });
  await expect(student.getByRole('heading', { name: 'Điểm từng kỹ năng' })).toBeVisible();
  await student.screenshot({ path: testInfo.outputPath('ielts-result-pending.png'), fullPage: true });

  // Giáo viên chấm Writing: band 6.5 kèm nhận xét.
  const teacher = page;
  await teacher.goto(`http://${center.slug}.app.localhost:3000/admin/exam-writings`);
  await expect(teacher.getByRole('heading', { level: 1, name: 'Chấm bài viết' })).toBeVisible();
  const writing = teacher.getByRole('listitem').filter({ hasText: 'IELTS mock' });
  await expect(writing).toContainText('Writing');
  await writing.getByRole('button', { name: /^Chấm bài của/ }).click();
  // Đề soạn tay không chọn dạng đề nên không có bộ tiêu chí: một ô điểm theo thang của đề.
  await expect(teacher.getByRole('region', { name: 'Đề bài' })).toContainText('Describe your city.');
  await expect(teacher.getByRole('region', { name: 'Bài làm' })).toContainText('My city is lovely and big.');
  await teacher.getByLabel(/Điểm \(band IELTS\)/).fill('6.5');
  await teacher.getByLabel('Nhận xét cho học sinh (tuỳ chọn)').fill('Good ideas, fix the grammar.');
  await teacher.getByRole('button', { name: 'Lưu điểm' }).click();
  await expect(teacher.getByText('Đã lưu Bài 1: 6,5.')).toBeVisible();
  await teacher.getByRole('button', { name: 'Danh sách' }).click();
  await expect(teacher.getByText('Không có bài viết nào chờ chấm.')).toBeVisible();
  await teacher.getByRole('tab', { name: 'Đã chấm' }).click();
  await expect(teacher.getByRole('listitem').filter({ hasText: 'IELTS mock' }).getByRole('button', { name: /^Xem lại bài của/ })).toBeVisible();

  // Học sinh mở lại kết quả: band tổng = (7.0 + 6.0 + 6.5) / 3 = 6.5 và nhận xét.
  await student.goto(`${home}/exams`);
  await expect(student.getByRole('listitem').filter({ hasText: 'IELTS mock' })).toContainText('Band 6.5');
  expect(courseId).toBeTruthy();
});
