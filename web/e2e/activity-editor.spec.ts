import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

/** Chờ lần tự lưu kế tiếp (tạo bài mới = POST, sửa bài = PUT) của trình soạn bài học. */
function nextSave(page: Page, method: 'POST' | 'PUT') {
  return page.waitForResponse((res) => res.request().method() === method && /\/api\/admin\/courses\/[^/]+\/(lessons\/[^/]+\/activities|activities\/[0-9a-f-]{36})$/.test(res.url()) && res.ok());
}

test('giáo viên thêm, sửa bài tập ở trình soạn 3 cột (tự lưu) rồi xuất bản', async ({ page, isMobile }) => {
  // Điện thoại: ba cột thành ba tab, chỉ một phần hiện mỗi lúc.
  const show = async (tab: 'Bài tập' | 'Xem trước' | 'Thuộc tính') => {
    if (isMobile) await page.getByRole('tab', { name: tab }).click();
  };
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
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  const lessonId = withLesson.modules[0].lessons[0].id;

  // Studio: bài học chưa có bài tập thì báo rõ, và có lối vào trình soạn.
  await page.goto(adminUrl(center.slug, `/courses/${course.id}`));
  await expect(page.getByText('chưa có bài tập', { exact: false }).first()).toBeVisible();
  await page.getByRole('link', { name: 'Soạn bài Bài 1' }).click();
  await expect(page).toHaveURL(new RegExp(`/lessons/${lessonId}$`));
  await show('Bài tập');
  await expect(page.getByText('Chưa có bài tập.', { exact: false })).toBeVisible();

  // ── Thêm MCQ: chưa đủ đáp án thì báo lý do và chưa lưu, đủ thì tự lưu ──
  await page.getByRole('button', { name: 'Trắc nghiệm', exact: true }).click();
  await show('Thuộc tính');
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Trắc nghiệm' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('Con mèo');
  await page.getByLabel('Nội dung chữ').fill('Con mèo tiếng Anh là gì?');
  const created = nextSave(page, 'POST');
  await page.getByLabel('Nội dung đáp án').nth(0).fill('cat');
  await page.getByLabel('Nội dung đáp án').nth(1).fill('dog');
  await created;
  await expect(page.getByText('Đã lưu nháp', { exact: false })).toBeVisible();
  // Bài mới nằm trong danh sách và đang được chọn; canvas dựng đúng như học sinh thấy.
  await show('Bài tập');
  await expect(page.getByRole('button', { name: /Trắc nghiệm Con mèo/ })).toHaveAttribute('aria-current', 'true');
  await show('Xem trước');
  await expect(page.getByText('Con mèo tiếng Anh là gì?').first()).toBeVisible();
  await expect(page.getByText('Kiểm tra đáp án')).toBeVisible();
  await show('Thuộc tính');

  // ── Sửa: đổi tên rồi tự lưu; danh sách đổi theo ──
  const edited = nextSave(page, 'PUT');
  await page.getByLabel('Tên bài tập').fill('Con mèo (đã sửa)');
  await edited;
  await show('Bài tập');
  await expect(page.getByRole('button', { name: /Trắc nghiệm Con mèo \(đã sửa\)/ })).toBeVisible();

  // ── Thêm FILL_BLANK: câu mẫu đã có {{1}}, chỉ cần nhập đáp án ──
  await page.getByRole('button', { name: 'Điền từ', exact: true }).click();
  await show('Thuộc tính');
  await page.getByLabel('Tên bài tập').fill('Điền từ');
  const filled = nextSave(page, 'POST');
  await page.getByLabel('Các đáp án chấp nhận').fill('am');
  await filled;
  await show('Bài tập');
  await expect(page.getByRole('button', { name: /Điền từ Điền từ/ })).toBeVisible();

  // ── Thêm NUMERIC: đáp số không phải số bị chặn ngay, báo lý do ở thanh trên ──
  await page.getByRole('button', { name: 'Điền đáp số', exact: true }).click();
  await show('Thuộc tính');
  await page.getByLabel('Tên bài tập').fill('Tính');
  await page.getByLabel('Nội dung chữ').fill('2 + 3 = ?');
  await page.getByLabel('Đáp số', { exact: true }).fill('0x1F');
  await expect(page.getByText('Hãy nhập một số.')).toBeVisible();
  await expect(page.getByText('Chưa lưu:', { exact: false })).toBeVisible();
  const numeric = nextSave(page, 'POST');
  await page.getByLabel('Đáp số', { exact: true }).fill('5');
  await numeric;
  await show('Bài tập');
  await expect(page.getByRole('button', { name: /Điền đáp số Tính/ })).toBeVisible();

  // ── Trang nội dung có đồ thị: khoảng không phải số bị chặn, rồi lưu và mở lại thấy đúng giá trị ──
  await page.getByRole('button', { name: 'Trang nội dung', exact: true }).click();
  await show('Thuộc tính');
  await page.getByLabel('Tên bài tập').fill('Đồ thị');
  await page.getByLabel('Nội dung chữ').fill('Đồ thị của $$x^2$$');
  await page.getByRole('button', { name: 'Thêm đồ thị' }).click();
  await page.getByLabel('x max').fill('abc');
  await expect(page.getByText('Chưa lưu:', { exact: false })).toBeVisible();
  const graph = nextSave(page, 'POST');
  await page.getByLabel('Biểu thức theo x').fill('sin(pi*x)\nln(x)');
  await page.getByLabel('x max').fill('4');
  await graph;
  await show('Bài tập');
  // Chọn bài khác rồi chọn lại: thấy đúng giá trị đã lưu.
  await page.getByRole('button', { name: /Trắc nghiệm Con mèo \(đã sửa\)/ }).click();
  await expect(page.getByLabel('Nội dung đáp án').nth(0)).toHaveValue('cat');
  await show('Bài tập');
  await page.getByRole('button', { name: /Trang nội dung Đồ thị/ }).click();
  await expect(page.getByLabel('Biểu thức theo x')).toHaveValue('sin(pi*x)\nln(x)');
  await expect(page.getByLabel('x max')).toHaveValue('4');

  // ── Xoá có xác nhận ──
  await show('Bài tập');
  await page.getByRole('button', { name: /Điền đáp số Tính/ }).click();
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Điền đáp số' })).toBeVisible();
  await page.getByRole('button', { name: 'Xoá bài tập', exact: true }).click();
  await page.getByRole('button', { name: 'Xoá hẳn bài tập này' }).click();
  await show('Bài tập');
  await expect(page.getByRole('button', { name: /Điền đáp số Tính/ })).toHaveCount(0);

  // ── Xuất bản được vì bài học đã có bài tập ──
  await page.getByRole('button', { name: 'Xuất bản' }).click();
  // Lần xuất bản đầu hỏi nước hiện và bán.
  await page.getByRole('dialog').getByRole('button', { name: 'Xuất bản' }).click();
  await expect(page.getByText('Đã xuất bản bản 1.', { exact: true })).toBeVisible();
});
