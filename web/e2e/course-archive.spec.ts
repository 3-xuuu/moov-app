import { expect, test } from '@playwright/test';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

/**
 * Lưu trữ, khôi phục và xoá hẳn khoá học (V85). Khoá đã xuất bản chỉ lưu trữ được; khoá nháp xoá hẳn được.
 */
test('lưu trữ khoá: biến khỏi danh sách, chỉ xem, khôi phục lại; khoá nháp xoá hẳn được, khoá đã xuất bản thì không có nút xoá', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const response = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(response.ok(), `${path}: ${response.status()} ${await response.text()}`).toBeTruthy();
    return response.json();
  };
  const course = (await post('/courses', { title: 'Khoá đã xuất bản' })).id as string;
  let tree = await post(`/courses/${course}/modules`, { title: 'Unit 1' });
  tree = await post(`/courses/${course}/modules/${tree.modules[0].id}/lessons`, { title: 'Colours', kind: 'STANDARD' });
  await post(`/courses/${course}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
    type: 'MCQ',
    title: 'Sky colour',
    content: { prompt: [{ type: 'TEXT', markdown: 'What colour is the sky?' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
  });
  await post(`/courses/${course}/publish`, {});
  const draft = (await post('/courses', { title: 'Khoá nháp bỏ đi' })).id as string;

  // Khoá đã xuất bản: có "Lưu trữ", KHÔNG có "Xoá hẳn".
  await page.goto(adminUrl(center.slug, `/courses/${course}`));
  await expect(page.getByRole('button', { name: 'Lưu trữ khoá' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Xoá hẳn khoá' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Lưu trữ khoá' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Lưu trữ khoá' }).click();
  await expect(page.getByText('Khoá đã lưu trữ', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Khôi phục khoá' })).toBeVisible();
  // Chỉ xem: không còn ô soạn cấu trúc.
  await expect(page.getByRole('button', { name: 'Thêm module' })).toHaveCount(0);

  // Danh sách mặc định không còn khoá; mục "Đã lưu trữ" có nó.
  await page.goto(adminUrl(center.slug, '/courses'));
  await expect(page.getByRole('heading', { name: 'Khoá nháp bỏ đi' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Khoá đã xuất bản' })).toHaveCount(0);
  await page.getByRole('button', { name: /^Đã lưu trữ/ }).click();
  await expect(page.getByRole('heading', { name: 'Khoá đã xuất bản' })).toBeVisible();
  await page.getByRole('button', { name: 'Khôi phục khoá Khoá đã xuất bản' }).click();
  await expect(page.getByText('Đã khôi phục khoá "Khoá đã xuất bản".')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Khoá đã xuất bản' })).toHaveCount(0);
  await page.getByRole('button', { name: /^Tất cả/ }).click();
  await expect(page.getByRole('heading', { name: 'Khoá đã xuất bản' })).toBeVisible();

  // Khoá nháp: xoá hẳn có hộp xác nhận, xong về danh sách.
  await page.goto(adminUrl(center.slug, `/courses/${draft}`));
  await page.getByRole('button', { name: 'Xoá hẳn khoá' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Xoá hẳn' }).click();
  await expect(page).toHaveURL(/\/admin\/courses$/);
  await expect(page.getByRole('heading', { name: 'Khoá nháp bỏ đi' })).toHaveCount(0);
  await expect(page.getByRole('heading', { name: 'Khoá đã xuất bản' })).toBeVisible();
});
