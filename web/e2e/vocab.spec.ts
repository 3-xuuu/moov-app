import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('sổ tay: thẻ từ ghi từ vào sổ, "Ôn lại" thành từ hay sai, ôn nhanh đánh dấu đã thuộc', async ({ page, browser }) => {
  const { student, home } = await studentWithCourse(page, browser, 1, true);

  // Chưa học thẻ nào: sổ trống.
  await student.goto(`${home}/vocab`);
  await expect(student.getByRole('heading', { name: 'Sổ tay còn trống' })).toBeVisible();

  // Học thẻ: lật thẻ 1 rồi "Ôn lại", lật thẻ 2 rồi "Đã thuộc", nộp.
  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await student.getByRole('button', { name: 'Bấm để xem mặt sau' }).click();
  await student.getByRole('button', { name: 'Ôn lại' }).click();
  await student.getByRole('button', { name: 'Bấm để xem mặt sau' }).click();
  await student.getByRole('button', { name: 'Đã thuộc' }).click();
  await student.getByRole('button', { name: 'Đã xong, tiếp tục' }).click();

  // Sổ tay: hai từ; tab Hay sai chỉ có giraffe.
  await student.goto(`${home}/vocab`);
  await expect(student.getByRole('heading', { name: 'Sổ tay từ vựng' })).toBeVisible();
  await expect(student.getByText('hươu cao cổ')).toBeVisible();
  await expect(student.getByText('ngựa vằn')).toBeVisible();
  await student.getByRole('button', { name: 'Hay sai', exact: true }).click();
  await expect(student.getByText('hươu cao cổ')).toBeVisible();
  await expect(student.getByText('ngựa vằn')).toHaveCount(0);

  // Tìm theo nghĩa.
  await student.getByRole('button', { name: 'Tất cả', exact: true }).click();
  await student.getByLabel('Tìm từ').fill('vằn');
  await expect(student.getByText('ngựa vằn')).toBeVisible();
  await expect(student.getByText('hươu cao cổ')).toHaveCount(0);
  await student.getByLabel('Tìm từ').fill('');
  // Tìm kiếm có debounce: chờ danh sách đầy đủ trở lại rồi mới ôn (Ôn nhanh lấy các từ đang hiện).
  await expect(student.getByText('hươu cao cổ')).toBeVisible();

  // Ôn nhanh: nhớ cả hai từ thì cả hai thành "đã thuộc" khi đủ lần nhớ liên tiếp (setting vocab.mastery_streak); ít nhất ghi nhận kết quả.
  await student.getByRole('button', { name: 'Bắt đầu ôn' }).click();
  for (let i = 0; i < 2; i++) {
    await student.getByRole('button', { name: 'Bấm để xem nghĩa' }).click();
    await student.getByRole('button', { name: 'Đã nhớ' }).click();
  }
  await expect(student.getByText('Ôn xong rồi!')).toBeVisible();
  await expect(student.getByRole('status').filter({ hasText: /Em nhớ 2\/2 từ/ })).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
