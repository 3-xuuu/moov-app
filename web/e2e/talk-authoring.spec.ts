import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Trung tâm mới, khoá ngoại ngữ một chương, đứng ở Studio. */
async function newCourse(page: Page) {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Speaking club', subject: 'LANGUAGE' });
  await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  const url = adminUrl(center.slug, `/courses/${course.id}`);
  await page.goto(url);
  return { url };
}

async function fromTemplate(page: Page, skill: 'Viết' | 'Nói', system: string) {
  await page.getByRole('button', { name: 'Tạo đề từ mẫu' }).click();
  const dialog = page.getByRole('dialog', { name: 'Tạo đề từ mẫu' });
  // Nhóm kỹ năng là radio ẩn: bấm vào chữ như người dùng.
  await dialog.locator('label', { hasText: new RegExp(`^${skill}$`) }).click();
  await dialog.getByRole('radio', { name: system }).check();
  await dialog.getByRole('button', { name: 'Tạo đề', exact: true }).click();
  await page.waitForURL(/\/(lessons|exams)\//);
}

/** Điện thoại: ba cột của trình soạn là ba tab. */
async function openPanel(page: Page, name: 'Bài tập' | 'Thuộc tính') {
  const tab = page.getByRole('tab', { name });
  if (await tab.isVisible()) await tab.click();
}

const saved = (page: Page) => expect(page.getByRole('status').filter({ hasText: 'Đã lưu nháp' })).toBeVisible({ timeout: 20_000 });

test('đề Nói IELTS từ mẫu: soạn một câu TALK, sửa, thêm câu tả tranh còn thiếu hình', async ({ page }) => {
  test.setTimeout(180_000);
  await newCourse(page);
  await fromTemplate(page, 'Nói', 'IELTS');
  await expect(page.getByText(/Còn \d+ câu chưa soạn đủ/)).toBeVisible();
  await expect(page.getByLabel('Hệ thi ở trang Luyện')).toHaveValue('IELTS');
  await expect(page.getByLabel('Kỹ năng')).toHaveValue('SPEAKING');

  await openPanel(page, 'Bài tập');
  // Tay cầm kéo đổi thứ tự cũng mang tên câu: chỉ lấy nút có chữ.
  const part2 = page.getByRole('button', { name: /Part 2/ }).filter({ hasText: 'Part 2' });
  await expect(part2).toContainText('Chưa có đề');
  await part2.click();
  await openPanel(page, 'Thuộc tính');
  await expect(page.getByLabel('Dạng đề')).toHaveValue('IELTS_PART_2');
  await page.getByRole('textbox', { name: 'Nội dung chữ' }).nth(1).fill('Describe a trip you enjoyed.');
  await page.getByLabel('Ý gợi trên thẻ đề (tối đa 6)').fill('where you went\nwho you were with\nwhy you enjoyed it');
  await page.getByLabel('Giây chuẩn bị').fill('60');
  await page.getByLabel('Giây nói').fill('500');
  await expect(page.getByText('Giây nói là số nguyên từ 5 đến 180.', { exact: false })).toBeVisible();
  await page.getByLabel('Giây nói').fill('120');
  await saved(page);
  await openPanel(page, 'Bài tập');
  await expect(part2).toContainText('Đủ');

  // Mở lại trang: những gì đã soạn còn nguyên, sửa tiếp được.
  await page.reload();
  // Đợi trang dựng xong rồi mới hỏi có tab hay không (điện thoại mới có tab).
  await expect(page.getByRole('button', { name: 'Xuất bản', exact: true })).toBeVisible();
  await openPanel(page, 'Thuộc tính');
  await expect(page.getByLabel('Ý gợi trên thẻ đề (tối đa 6)')).toHaveValue('where you went\nwho you were with\nwhy you enjoyed it');
  await page.getByRole('textbox', { name: 'Nội dung chữ' }).nth(1).fill('Describe a journey you remember.');
  await saved(page);

  // Câu tả tranh mới: dạng đề theo hệ, có ô mô tả tranh; chưa có ảnh thì vẫn ghi còn thiếu.
  await openPanel(page, 'Bài tập');
  await page.getByRole('button', { name: 'Nói tự do', exact: true }).click();
  await openPanel(page, 'Thuộc tính');
  await page.getByLabel('Hệ thi', { exact: true }).selectOption('TOEIC_SW');
  await expect(page.getByLabel('Dạng đề')).toHaveValue('TOEIC_S_DESCRIBE_PICTURE');
  await expect(page.getByText('Đề tả tranh cần một khối ảnh trong đề bài.')).toBeVisible();
  await page.getByRole('textbox', { name: 'Nội dung chữ' }).fill('Describe the picture.');
  await page.getByLabel('Mô tả tranh bằng chữ').fill('A woman is watering plants.');
  await saved(page);
  await openPanel(page, 'Bài tập');
  await expect(page.getByRole('button', { name: /Nói tự do/ }).filter({ hasText: 'Thiếu hình' })).toBeVisible();
});

test('đề Viết TOEIC từ mẫu: thang điểm thô không có bảng quy đổi, câu tả tranh còn thiếu hình', async ({ page }) => {
  test.setTimeout(120_000);
  await newCourse(page);
  await fromTemplate(page, 'Viết', 'TOEIC');
  await page.waitForURL(/\/exams\//);
  await expect(page.getByLabel('Thang điểm', { exact: true })).toHaveValue('TOEIC_RAW');
  await expect(page.getByLabel(/Bảng quy đổi/)).toHaveCount(0);
  await expect(page.getByText('Thiếu hình').first()).toBeVisible();
  await page.getByRole('button', { name: 'Lưu cấu hình', exact: false }).click();
  await expect(page.getByRole('status').filter({ hasText: 'Đã lưu' })).toBeVisible();
});
