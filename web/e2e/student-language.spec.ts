import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * Khoá nhiều ngôn ngữ (V84): em chọn "Học bằng" ngay sau khi kích hoạt (chọn sẵn theo ngôn ngữ app), đổi lại ở bản đồ khoá bất cứ lúc nào, và
 * chữ của khoá, bài và câu hỏi đổi theo; tiến độ giữ nguyên.
 */
test('em chọn ngôn ngữ học sau khi kích hoạt và đổi lại ở bản đồ khoá', async ({ page, browser }) => {
  const { student, home } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, null, 0, true);

  // Kích hoạt xong: hỏi "Học bằng", chọn sẵn Tiếng Việt (ngôn ngữ app của em).
  const group = student.getByRole('radiogroup', { name: 'Học bằng' });
  await expect(group).toBeVisible();
  await expect(group.getByRole('radio', { name: 'Tiếng Việt' })).toBeChecked();
  await group.getByRole('radio', { name: 'English' }).click();
  await expect(group.getByRole('radio', { name: 'English' })).toBeChecked();

  // Bản đồ khoá: đang học bằng English nên tên khoá là bản gốc; đổi sang Tiếng Việt thì tên khoá đổi, bài học đổi chữ.
  await student.goto(`${home}/map`);
  // Điện thoại: nút gọn ở thanh trên (đổi sang ngôn ngữ kế); máy tính: nhóm nút chọn một ở góc phải.
  const phone = (student.viewportSize()?.width ?? 1280) < 1024;
  const mapGroup = student.getByRole('radiogroup', { name: 'Học bằng' });
  if (!phone) await expect(mapGroup.getByRole('radio', { name: 'English' })).toBeChecked();
  await expect(student.getByRole('heading', { name: /^Cambridge Movers(?! bản Việt)/ }).first()).toBeVisible();
  if (phone) await student.getByRole('button', { name: 'Đổi sang Tiếng Việt' }).click();
  else await mapGroup.getByRole('radio', { name: 'Tiếng Việt' }).click();
  if (!phone) await expect(mapGroup.getByRole('radio', { name: 'Tiếng Việt' })).toBeChecked();
  else await expect(student.getByRole('button', { name: 'Đổi sang English' })).toBeVisible();
  await expect(student.getByRole('heading', { name: 'Cambridge Movers bản Việt' }).first()).toBeVisible();
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByText('Chọn màu xanh (1)')).toBeVisible();
  await student.getByRole('radio', { name: 'Xanh dương' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
});
