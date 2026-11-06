import { expect, test } from '@playwright/test';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

test('giáo viên thêm, sửa bài tập trên giao diện rồi xuất bản', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  // Khoá, module, bài học dựng qua API (đã có e2e giao diện ở studio.spec.ts); việc cần thử ở đây là bài tập.
  const course = await post('/courses', { title: 'Cambridge Starters' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  await page.goto(adminUrl(center.slug, `/courses/${course.id}`));

  // Bài học chưa có bài tập: báo rõ, và chưa xuất bản được.
  await expect(page.getByText('chưa có bài tập', { exact: false }).first()).toBeVisible();

  // ── Thêm MCQ ──
  await page.getByLabel('Loại bài tập').selectOption('MCQ');
  await page.getByRole('button', { name: 'Thêm bài tập' }).click();
  await expect(page.getByRole('heading', { name: 'Thêm bài tập: Trắc nghiệm' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('Con mèo');
  await page.getByLabel('Nội dung chữ').fill('Con mèo tiếng Anh là gì?');
  // Đáp án còn trống: api từ chối bằng câu nói rõ chỗ sai, hiện nguyên văn.
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('alert')).toBeVisible();
  await page.getByLabel('Nội dung đáp án').nth(0).fill('cat');
  await page.getByLabel('Nội dung đáp án').nth(1).fill('dog');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('link', { name: 'Con mèo' })).toBeVisible();

  // ── Sửa: đổi tên, đổi đáp án đúng, thêm lời giải ──
  await page.getByRole('link', { name: 'Con mèo' }).click();
  await expect(page.getByRole('heading', { name: 'Sửa bài tập: Trắc nghiệm' })).toBeVisible();
  await expect(page.getByLabel('Nội dung đáp án').nth(0)).toHaveValue('cat');
  await page.getByLabel('Tên bài tập').fill('Con mèo (đã sửa)');
  await page.getByLabel('Lời giải (tuỳ chọn)').fill('Cat là con mèo.');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('link', { name: 'Con mèo (đã sửa)' })).toBeVisible();

  // ── Thêm FILL_BLANK: câu mẫu đã có {{1}}, chỉ cần nhập đáp án ──
  await page.getByLabel('Loại bài tập').selectOption('FILL_BLANK');
  await page.getByRole('button', { name: 'Thêm bài tập' }).click();
  await page.getByLabel('Tên bài tập').fill('Điền từ');
  await page.getByLabel('Các đáp án chấp nhận').fill('am');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('link', { name: 'Điền từ' })).toBeVisible();

  // ── Thêm NUMERIC: đáp số không phải số bị chặn ngay ở trình duyệt ──
  await page.getByLabel('Loại bài tập').selectOption('NUMERIC');
  await page.getByRole('button', { name: 'Thêm bài tập' }).click();
  await page.getByLabel('Tên bài tập').fill('Tính');
  await page.getByLabel('Nội dung chữ').fill('2 + 3 = ?');
  await page.getByLabel('Đáp số').fill('0x1F');
  await expect(page.getByText('Hãy nhập một số.')).toBeVisible();
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByText('Hãy nhập đáp số và sai số', { exact: false })).toBeVisible();
  await page.getByLabel('Đáp số').fill('5');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('link', { name: 'Tính' })).toBeVisible();

  // ── Trang nội dung có đồ thị: khoảng không phải số bị chặn ngay, rồi lưu và mở lại thấy đúng giá trị ──
  await page.getByLabel('Loại bài tập').selectOption('CONTENT');
  await page.getByRole('button', { name: 'Thêm bài tập' }).click();
  await page.getByLabel('Tên bài tập').fill('Đồ thị');
  await page.getByLabel('Nội dung chữ').fill('Đồ thị của $$x^2$$');
  await page.getByRole('button', { name: 'Thêm đồ thị' }).click();
  await page.getByLabel('x max').fill('abc');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByText('Đồ thị cần ít nhất một biểu thức', { exact: false })).toBeVisible();
  await page.getByLabel('Biểu thức theo x').fill('sin(pi*x)\nln(x)');
  await page.getByLabel('x max').fill('4');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await page.getByRole('link', { name: 'Đồ thị', exact: true }).click();
  await expect(page.getByLabel('Biểu thức theo x')).toHaveValue('sin(pi*x)\nln(x)');
  await expect(page.getByLabel('x max')).toHaveValue('4');
  await page.getByRole('link', { name: 'Huỷ' }).click();

  // ── Xoá có xác nhận ──
  await page.getByRole('button', { name: 'Xoá bài tập Tính' }).click();
  await page.getByRole('button', { name: 'Xoá bài tập?' }).click();
  await expect(page.getByRole('link', { name: 'Tính' })).toHaveCount(0);

  // ── Xuất bản được vì bài học đã có bài tập ──
  await page.getByRole('button', { name: 'Xuất bản' }).click();
  await expect(page.getByText('Đã xuất bản bản 1.', { exact: true })).toBeVisible();
});
