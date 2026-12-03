import { expect, test } from '@playwright/test';
import { availableCodes, resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * Em đã có khoá và còn hạn mà nhập thêm mã của cùng khoá: không kích hoạt luôn. Màn báo "Em đã có khoá này rồi" kèm hạn hiện tại và hạn mới; "Để sau" giữ nguyên mã,
 * "Gia hạn" mới dùng mã và cộng thêm thời hạn.
 */
test('mã cùng khoá còn hạn: hỏi xác nhận trước, để sau thì mã còn nguyên, xác nhận thì gia hạn', async ({ page, browser }) => {
  const { center, student, home, courseId } = await studentWithCourse(page, browser, 1);
  const origin = new URL(page.url()).origin;
  const batch = await page.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId, quantity: 1, durationMonths: 6, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() },
  });
  expect(batch.ok()).toBeTruthy();
  const [code] = availableCodes(center.slug);

  await student.goto(`${home}/activate?code=${code}`);
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  const ask = student.getByRole('alert').filter({ hasText: 'Em đã có khoá này rồi' });
  await expect(ask).toBeVisible();
  await expect(ask).toContainText('học thêm 6 tháng');
  // Chưa dùng mã: không có màn "Mở khoá thành công", nút Kích hoạt tạm khoá.
  await expect(student.getByRole('heading', { name: 'Mở khoá thành công!' })).toHaveCount(0);
  await expect(student.getByRole('button', { name: 'Kích hoạt', exact: true })).toBeDisabled();

  // Để sau: hộp đóng, mã còn nguyên (vẫn nằm trong danh sách mã chưa dùng).
  await ask.getByRole('button', { name: /Để sau/ }).click();
  await expect(ask).toHaveCount(0);
  expect(availableCodes(center.slug)).toContain(code);

  // Xác nhận: gia hạn, mã bị dùng.
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await student.getByRole('alert').getByRole('button', { name: 'Gia hạn thêm 6 tháng' }).click();
  await expect(student.getByText(/Đã gia hạn khoá/)).toBeVisible();
  expect(availableCodes(center.slug)).not.toContain(code);
});
