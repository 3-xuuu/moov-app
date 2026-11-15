import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Khoá một module, một bài học loại `kind`, dựng qua API (Studio đã có e2e riêng): việc cần thử ở đây là soạn bài và đề. */
async function courseWithLesson(page: Page, kind: 'STANDARD' | 'EXAM', title: string): Promise<string> {
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Cambridge Movers' });
  const tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title, kind });
  return course.id;
}

test('giáo viên soạn hội thoại trên giao diện: lượt nhân vật, lượt chọn, lỗi theo số lượt, mở lại đúng nội dung', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const courseId = await courseWithLesson(page, 'STANDARD', 'At the bakery');
  await page.goto(adminUrl(center.slug, `/courses/${courseId}`));

  // Bài viết chỉ có trong đề thi: bài học thường không có lựa chọn này.
  const types = page.getByLabel('Loại bài tập');
  await expect(types.locator('option', { hasText: 'Bài viết' })).toHaveCount(0);
  await types.selectOption('DIALOGUE');
  await page.getByRole('button', { name: 'Thêm bài tập' }).click();
  await expect(page.getByRole('heading', { name: 'Thêm bài tập: Hội thoại' })).toBeVisible();

  await page.getByLabel('Tên bài tập').fill('Ở tiệm bánh');
  await page.getByLabel('Tên nhân vật').fill('Cô Lily');
  const turns = page.getByRole('group', { name: 'Các lượt' }).locator('ol > li');
  await expect(turns).toHaveCount(2);
  await turns.nth(0).getByLabel('Lời nhân vật').fill('Good morning! What would you like?');
  await turns.nth(1).getByLabel('Câu 1', { exact: true }).fill('Two cupcakes, please.');

  // Câu chọn còn trống: báo theo số lượt (id lượt của api là chuỗi ngẫu nhiên giáo viên không thấy).
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('alert').filter({ hasText: 'Lượt 2: còn câu chọn để trống.' })).toBeVisible();

  await turns.nth(1).getByLabel('Câu 2', { exact: true }).fill('It is two o clock.');
  // Sau lượt học sinh phải có lời nhân vật: nút thêm lượt học sinh khoá cho tới khi có.
  await expect(page.getByRole('button', { name: 'Thêm lượt học sinh' })).toBeDisabled();
  await page.getByRole('button', { name: 'Thêm lời của Cô Lily' }).click();
  await turns.nth(2).getByLabel('Lời nhân vật').fill('Chocolate or strawberry?');
  await page.getByRole('button', { name: 'Thêm lượt học sinh' }).click();
  await turns.nth(3).getByLabel('Câu 1', { exact: true }).fill('Yes, I am.');
  await turns.nth(3).getByLabel('Câu 2', { exact: true }).fill('Strawberry, please.');
  await turns.nth(3).getByLabel('Câu 2 là câu đúng').check();
  await page.getByLabel('Lời giải').fill('Trả lời đúng câu cô hỏi.');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();

  // Về Studio; mở lại thấy đúng nội dung đã lưu, câu đúng của lượt 4 là câu 2.
  await page.getByRole('link', { name: 'Ở tiệm bánh' }).click();
  await expect(page.getByRole('heading', { name: 'Sửa bài tập: Hội thoại' })).toBeVisible();
  await expect(page.getByLabel('Tên nhân vật')).toHaveValue('Cô Lily');
  await expect(turns).toHaveCount(4);
  await expect(turns.nth(2).getByLabel('Lời nhân vật')).toHaveValue('Chocolate or strawberry?');
  await expect(turns.nth(3).getByLabel('Câu 2 là câu đúng')).toBeChecked();
  await expect(turns.nth(3).getByLabel('Câu 1 là câu đúng')).not.toBeChecked();
});

test('giáo viên soạn đề thi: giờ làm bài, thêm phần, câu theo phần, bài viết, đổi chỗ phần, xuất bản', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const courseId = await courseWithLesson(page, 'EXAM', 'Đề thi thử Movers');
  await page.goto(adminUrl(center.slug, `/courses/${courseId}`));

  // Studio chỉ tóm tắt đề và dẫn sang màn soạn đề.
  await expect(page.getByText('Đề chưa có câu nào', { exact: false })).toBeVisible();
  await page.getByRole('link', { name: 'Soạn đề thi Đề thi thử Movers' }).click();
  await expect(page.getByRole('heading', { name: 'Đề thi thử Movers', level: 1 })).toBeVisible();

  // Giờ làm bài: sửa tại chỗ, ngoài khoảng 1–300 thì báo.
  await page.getByRole('button', { name: 'Đổi' }).click();
  await page.getByLabel('Thời gian làm bài').fill('0');
  await page.getByRole('button', { name: 'Lưu', exact: true }).click();
  await expect(page.getByLabel('Thời gian làm bài')).toHaveAttribute('aria-invalid', 'true');
  await page.getByLabel('Thời gian làm bài').fill('15');
  await page.getByRole('button', { name: 'Lưu', exact: true }).click();
  await expect(page.getByText('15 phút')).toBeVisible();

  // Đề trống vẫn có một phần không tên ("Phần 1", như học sinh thấy): thêm câu vào đó, lưu xong quay về đúng phần này.
  await expect(page.getByRole('heading', { name: 'Phần 1 · 0 câu' })).toBeVisible();
  await page.getByLabel('Loại bài tập').selectOption('NUMERIC');
  await page.getByRole('button', { name: 'Thêm câu' }).click();
  await expect(page.getByLabel('Phần (kỹ năng)')).toHaveValue('');
  await page.getByLabel('Tên bài tập').fill('How many apples?');
  await page.getByLabel('Nội dung chữ').fill('2 + 3 = ?');
  await page.getByLabel('Đáp số').fill('5');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('heading', { name: 'Phần 1 · 1 câu' })).toBeVisible();

  // Phần Reading: thêm câu trắc nghiệm, ô Phần điền sẵn.
  await page.getByRole('button', { name: 'Thêm phần' }).click();
  await page.getByLabel('Tên phần').fill('Reading');
  await page.getByRole('button', { name: 'Thêm phần' }).click();
  await expect(page.getByRole('heading', { name: 'Reading · 0 câu' })).toBeVisible();
  await page.getByLabel('Loại bài tập').selectOption('MCQ');
  await page.getByRole('button', { name: 'Thêm câu' }).click();
  await expect(page.getByLabel('Phần (kỹ năng)')).toHaveValue('Reading');
  await page.getByLabel('Tên bài tập').fill('Where did Vicky go?');
  await page.getByLabel('Nội dung chữ').fill('Where did Vicky go?');
  await page.getByLabel('Nội dung đáp án').nth(0).fill('the market');
  await page.getByLabel('Nội dung đáp án').nth(1).fill('the park');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('heading', { name: 'Reading · 1 câu' })).toBeVisible();

  // Phần Writing: bài viết (không chấm, không có ô điểm). Phần chưa có câu không có chỗ trong thứ tự: không đổi chỗ được với nó.
  await page.getByRole('button', { name: 'Thêm phần' }).click();
  await page.getByLabel('Tên phần').fill('Writing');
  await page.getByRole('button', { name: 'Thêm phần' }).click();
  await expect(page.getByRole('button', { name: 'Đưa phần Writing lên' })).toBeDisabled();
  await page.getByRole('navigation', { name: 'Các phần của đề' }).getByRole('button', { name: /Reading/ }).click();
  await expect(page.getByRole('button', { name: 'Đưa phần Reading xuống' })).toBeDisabled();
  await page.getByRole('navigation', { name: 'Các phần của đề' }).getByRole('button', { name: /Writing/ }).click();
  await page.getByLabel('Loại bài tập').selectOption('WRITING');
  await page.getByRole('button', { name: 'Thêm câu' }).click();
  await expect(page.getByRole('heading', { name: 'Thêm bài tập: Bài viết' })).toBeVisible();
  await expect(page.getByLabel('Điểm')).toHaveCount(0);
  await page.getByLabel('Tên bài tập').fill('Write about your weekend');
  await page.getByLabel('Nội dung chữ').fill('Write 3 sentences about your weekend.');
  await page.getByLabel('Số từ tối đa').fill('5000');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('alert').filter({ hasText: 'Số từ tối đa phải là số nguyên từ 1 đến 2.000.' })).toBeVisible();
  await page.getByLabel('Số từ tối đa').fill('50');
  await page.getByRole('button', { name: 'Lưu bài tập' }).click();
  await expect(page.getByRole('heading', { name: 'Writing · 1 câu' })).toBeVisible();
  await expect(page.getByText('Không chấm', { exact: true })).toBeVisible();

  // Đưa Writing lên trước Reading: thứ tự phần là thứ tự học sinh thấy, tải lại vẫn giữ.
  const sectionNav = page.getByRole('navigation', { name: 'Các phần của đề' }).getByRole('button');
  await expect(sectionNav).toHaveText([/Phần 1/, /Reading/, /Writing/]);
  await page.getByRole('button', { name: 'Đưa phần Writing lên' }).click();
  await expect(sectionNav).toHaveText([/Phần 1/, /Writing/, /Reading/]);
  await page.reload();
  await expect(page.getByRole('navigation', { name: 'Các phần của đề' }).getByRole('button')).toHaveText([/Phần 1/, /Writing/, /Reading/]);

  await page.getByRole('button', { name: 'Xuất bản khoá' }).click();
  await expect(page.getByText('Đã xuất bản bản 1.')).toBeVisible();

  // Về Studio: tóm tắt đúng số câu và số phần.
  await page.getByRole('link', { name: 'Về khoá học' }).click();
  await expect(page.getByText('15 phút · 3 câu · 3 phần')).toBeVisible();
});
