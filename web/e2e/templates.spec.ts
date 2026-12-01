import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter, signInAsMoovAdmin, unique } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('mẫu khoá học: Moov admin soạn và xuất bản, trung tâm xem khung, dùng mẫu, "Làm theo mẫu" điền sẵn tên, thẻ Bắt đầu', async ({ page, browser, isMobile }) => {
  const title = `Mẫu thử ${unique('m').replace(/[0-9]/g, (d) => 'abcdefghij'[Number(d)])}`;

  // ── Moov admin soạn mẫu ──
  await signInAsMoovAdmin(page);
  await page.goto('/moov-admin/templates/new');
  await expect(page.getByRole('heading', { level: 1, name: 'Mẫu mới' })).toBeVisible();
  await page.getByLabel('Mô tả', { exact: true }).fill('Khung thử cho e2e');
  await page.getByLabel('Cấp độ', { exact: true }).fill('Starters, A1');
  // Gõ lại tới khi React đã hydrate xong (gõ trước đó thì ô bị đặt về rỗng khi hydrate).
  await expect(async () => {
    await page.getByLabel('Tên mẫu', { exact: true }).fill(title);
    await expect(page.getByLabel('Tên mẫu', { exact: true })).toHaveValue(title, { timeout: 1_000 });
  }).toPass();
  await page.getByLabel('Tên chương 1').fill('Unit 1');
  await page.getByLabel('Tên bài học 1.1').fill('Con vật nuôi');
  await page.getByLabel('Mục tiêu bài học 1.1').fill('Biết tên các con vật');
  await page.getByRole('button', { name: 'Thêm bài tập vào bài học 1.1' }).click();
  await page.getByLabel('Dạng bài tập 1 của bài học 1.1').selectOption('MCQ');
  await page.getByLabel('Chủ đề bài tập 1 của bài học 1.1').fill('Chọn con vật kêu meo');
  await page.getByRole('button', { name: 'Lưu mẫu' }).click();
  await expect(page.getByText('Đã lưu mẫu.')).toBeVisible();
  await expect(page).toHaveURL(/\/moov-admin\/templates\/[0-9a-f-]{36}$/);

  // Danh sách: đang ẩn → xuất bản.
  await page.goto('/moov-admin/templates');
  const row = page.getByRole('listitem').filter({ hasText: title });
  await expect(row.getByText('Đang ẩn')).toBeVisible();
  await expect(row).toContainText('1 chương · 1 bài học · 1 gợi ý');
  await row.getByRole('button', { name: 'Xuất bản' }).click();
  await expect(row.getByText('Đã xuất bản')).toBeVisible();

  // ── Trung tâm: xem khung, dùng mẫu ──
  const owner = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? undefined })).newPage();
  const center = await ownerOfNewCenter(owner);
  // Địa chỉ cũ của Kho Moov chuyển sang Mẫu khoá học.
  await owner.goto(adminUrl(center.slug, '/library'));
  await expect(owner.getByRole('heading', { level: 1, name: 'Mẫu khoá học' })).toBeVisible();
  await expect(owner).toHaveURL(/\/admin\/templates$/);
  const card = owner.getByRole('listitem').filter({ hasText: title });
  await expect(card).toContainText('1 chương · 1 bài học');
  await card.getByRole('link', { name: `Xem khung ${title}` }).click();
  await expect(owner.getByRole('heading', { level: 1, name: title })).toBeVisible();
  await expect(owner.getByText('Con vật nuôi')).toBeVisible();
  await expect(owner.getByText('Chọn con vật kêu meo')).toBeVisible();

  // Trước khi dùng: thẻ "Bắt đầu" chưa có bước nào xong.
  await owner.goto(adminUrl(center.slug));
  const start = owner.getByRole('region', { name: 'Bắt đầu' });
  await expect(start).toContainText('0/6 bước');

  await owner.goto(adminUrl(center.slug, '/templates'));
  await owner.getByRole('listitem').filter({ hasText: title }).getByRole('link', { name: `Xem khung ${title}` }).click();
  await owner.getByRole('button', { name: 'Dùng mẫu này' }).click();
  await owner.waitForURL(/\/admin\/courses\/[0-9a-f-]{36}$/);
  await expect(owner.getByRole('heading', { level: 1, name: title })).toBeVisible();

  // Bài học có sẵn gợi ý "Làm theo mẫu"; bấm thì mở trình soạn đúng loại bài, tên điền sẵn bằng chủ đề.
  await owner.getByRole('link', { name: /Con vật nuôi/ }).first().click();
  // Điện thoại: ba cột là ba tab, danh sách và gợi ý nằm ở tab "Bài tập".
  if (isMobile) await owner.getByRole('tab', { name: 'Bài tập' }).click();
  await expect(owner.getByRole('region', { name: /Làm theo mẫu \(0\/1\)/ })).toBeVisible();
  await owner.getByRole('button', { name: /Soạn bài Trắc nghiệm: Chọn con vật kêu meo/ }).click();
  await expect(owner.getByLabel('Tên bài tập').first()).toHaveValue('Chọn con vật kêu meo');

  // Thẻ "Bắt đầu" tự đánh dấu bước có khoá; Ẩn thì biến mất và nhớ ở máy.
  await owner.goto(adminUrl(center.slug));
  await expect(owner.getByRole('region', { name: 'Bắt đầu' })).toContainText('1/6 bước');
  await owner.getByRole('region', { name: 'Bắt đầu' }).getByRole('button', { name: 'Ẩn' }).click();
  await expect(owner.getByRole('region', { name: 'Bắt đầu' })).toHaveCount(0);
  await owner.reload();
  await expect(owner.getByRole('region', { name: 'Bắt đầu' })).toHaveCount(0);
  await owner.context().close();

  // ── Dọn: Moov admin xoá mẫu (DB dev không dài ra); khoá đã dựng không bị ảnh hưởng. ──
  await page.goto('/moov-admin/templates');
  const again = page.getByRole('listitem').filter({ hasText: title });
  await again.getByRole('button', { name: 'Ẩn' }).click();
  await expect(again.getByText('Đang ẩn')).toBeVisible();
  await again.getByRole('button', { name: 'Xoá' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Xoá' }).click();
  await expect(page.getByRole('listitem').filter({ hasText: title })).toHaveCount(0);
});
