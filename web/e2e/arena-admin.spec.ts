import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { signInAsMoovAdmin, unique } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('Moov admin quản lý Đấu trường: thêm, sửa, xoá mùa (không được chồng nhau)', async ({ page, isMobile }) => {
  await signInAsMoovAdmin(page);
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name: 'Đấu trường', exact: true }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Đấu trường' })).toBeVisible();

  // Mùa 1 của seed đang diễn ra.
  const list = page.getByRole('list', { name: 'Các mùa Đấu trường' });
  await expect(list.getByRole('listitem').filter({ hasText: 'Đang diễn ra' }).first()).toBeVisible();

  const name = unique('Mùa thử');
  const year = 2100 + (Date.now() % 800);
  await page.getByRole('button', { name: 'Thêm mùa' }).click();
  const create = page.getByRole('dialog', { name: 'Thêm mùa' });
  await create.getByLabel('Tên mùa').fill(name);
  await create.getByLabel('Bắt đầu').fill(`${year}-03-01T08:00`);
  await create.getByLabel('Kết thúc').fill(`${year}-03-01T07:00`);
  await create.getByRole('button', { name: 'Thêm mùa' }).click();
  await expect(create.getByText('Ngày kết thúc phải sau ngày bắt đầu.')).toBeVisible();
  await create.getByLabel('Kết thúc').fill(`${year}-04-01T08:00`);
  await create.getByRole('button', { name: 'Thêm mùa' }).click();
  const card = list.getByRole('listitem').filter({ hasText: name });
  await expect(card).toContainText('Sắp tới');

  // Mùa chồng lên mùa vừa tạo bị api từ chối, hộp thoại giữ nguyên và nói rõ lý do.
  await page.getByRole('button', { name: 'Thêm mùa' }).click();
  const overlap = page.getByRole('dialog', { name: 'Thêm mùa' });
  await overlap.getByLabel('Tên mùa').fill(`${name} trùng`);
  await overlap.getByLabel('Bắt đầu').fill(`${year}-03-15T08:00`);
  await overlap.getByLabel('Kết thúc').fill(`${year}-05-01T08:00`);
  await overlap.getByRole('button', { name: 'Thêm mùa' }).click();
  await expect(overlap.getByText(/chồng lên một mùa khác/)).toBeVisible();
  await overlap.getByRole('button', { name: 'Huỷ' }).click();

  // Sửa tên; xoá mùa chưa dùng.
  await card.getByRole('button', { name: `Sửa ${name}` }).click();
  const edit = page.getByRole('dialog', { name: new RegExp(`Sửa ${name}`) });
  await edit.getByLabel('Tên mùa').fill(`${name} sửa`);
  await edit.getByRole('button', { name: 'Lưu' }).click();
  const renamed = list.getByRole('listitem').filter({ hasText: `${name} sửa` });
  await expect(renamed).toBeVisible();
  await renamed.getByRole('button', { name: `Xoá ${name} sửa` }).click();
  await page.getByRole('dialog', { name: 'Xoá mùa này?' }).getByRole('button', { name: 'Xoá mùa' }).click();
  await expect(list.getByRole('listitem').filter({ hasText: `${name} sửa` })).toHaveCount(0);

  // Mùa đang diễn ra không đổi được ngày bắt đầu.
  await list.getByRole('listitem').filter({ hasText: 'Đang diễn ra' }).first().getByRole('button', { name: /^Sửa/ }).click();
  await expect(page.getByRole('dialog').getByLabel('Bắt đầu')).toBeDisabled();
  await page.getByRole('dialog').getByRole('button', { name: 'Huỷ' }).click();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('Moov admin thêm chủ đề, soạn câu hỏi, nhập CSV (sai thì không nhập gì), sửa, tắt và xoá câu', async ({ page, isMobile }) => {
  test.setTimeout(90_000);
  await signInAsMoovAdmin(page);
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name: 'Đấu trường', exact: true }).click();

  await page.getByRole('tab', { name: 'Chủ đề' }).click();
  const key = `e2e-${String(Date.now()).slice(-8)}`;
  const topicName = unique('Từ vựng');
  await page.getByRole('button', { name: 'Thêm chủ đề' }).click();
  const create = page.getByRole('dialog', { name: 'Thêm chủ đề' });
  await create.getByLabel('Mã chủ đề').fill(key);
  await create.getByLabel('Tên hiển thị').fill(topicName);
  await create.getByRole('button', { name: 'Thêm chủ đề' }).click();
  const topics = page.getByRole('list', { name: 'Các chủ đề Đấu trường' });
  const card = topics.getByRole('listitem').filter({ hasText: key });
  await expect(card).toContainText('Bộ câu Moov soạn');
  await expect(card.getByText('Đang hiện')).toBeVisible();
  // Toán nhanh tự sinh câu: không có nút soạn câu hỏi.
  await expect(topics.getByRole('listitem').filter({ hasText: 'quick-math' }).getByRole('button', { name: /^Câu hỏi của/ })).toHaveCount(0);

  await card.getByRole('button', { name: `Câu hỏi của ${topicName}` }).click();
  await expect(page.getByLabel('Chủ đề', { exact: true })).toHaveValue(/.+/);
  await expect(page.getByText('Chủ đề này chưa có câu nào.')).toBeVisible();

  // Thêm một câu: phải chọn đáp án đúng.
  await page.getByRole('button', { name: 'Thêm câu hỏi' }).click();
  const add = page.getByRole('dialog', { name: 'Thêm câu hỏi' });
  await add.getByLabel('Câu hỏi', { exact: true }).fill('What colour is the sky?');
  await add.getByLabel('Đáp án A').fill('Blue');
  await add.getByLabel('Đáp án B').fill('Green');
  await add.getByLabel('Đáp án C').fill('Red');
  await add.getByLabel('Đáp án D').fill('Black');
  await add.getByRole('button', { name: 'Thêm', exact: true }).click();
  await expect(add.getByText('Chọn đáp án đúng.')).toBeVisible();
  await add.getByLabel('Đúng (A)').check();
  await add.getByRole('button', { name: 'Thêm', exact: true }).click();
  const questions = page.getByRole('list', { name: 'Câu hỏi của chủ đề' });
  // Mỗi câu có danh sách bốn đáp án lồng bên trong: chỉ đếm các câu (con trực tiếp).
  const rows = questions.locator(':scope > li');
  const question = rows.filter({ hasText: 'What colour is the sky?' });
  await expect(question).toBeVisible();
  await expect(question.getByText('Đáp án đúng')).toHaveCount(1);

  // Nhập CSV: một dòng sai thì không nhập câu nào và báo đúng dòng.
  await page.getByRole('button', { name: 'Nhập CSV' }).click();
  const importDialog = page.getByRole('dialog', { name: 'Nhập câu hỏi từ CSV' });
  await importDialog.getByLabel('Hoặc dán nội dung CSV').fill('prompt,a,b,c,d,correct\n2+2?,3,4,5,6,B\nBroken row,a,b\n');
  await importDialog.getByRole('button', { name: 'Nhập', exact: true }).click();
  await expect(importDialog.getByText('Có 1 dòng sai, chưa nhập câu nào')).toBeVisible();
  await expect(importDialog.getByText('Dòng 3: cần đúng 6 cột')).toBeVisible();
  await importDialog.getByLabel('Hoặc dán nội dung CSV').fill('prompt,a,b,c,d,correct\n2+2?,3,4,5,6,B\n"Capital of France, Europe?",Paris,Rome,Madrid,Berlin,1\n');
  await importDialog.getByRole('button', { name: 'Nhập', exact: true }).click();
  await expect(importDialog.getByText('Đã nhập 2 câu hỏi.')).toBeVisible();
  await importDialog.getByRole('button', { name: 'Đóng' }).last().click();
  await expect(rows).toHaveCount(3);
  await expect(page.getByText('3 câu đang bật, tổng 3 câu')).toBeVisible();

  // Tìm; sửa và tắt một câu; xoá.
  await page.getByLabel('Tìm câu hỏi').fill('france');
  await expect(rows).toHaveCount(1);
  await rows.first().getByRole('button', { name: 'Sửa' }).click();
  const edit = page.getByRole('dialog', { name: 'Sửa câu hỏi' });
  await edit.getByLabel('Đang bật (học sinh gặp câu này)').uncheck();
  await edit.getByRole('button', { name: 'Lưu' }).click();
  await expect(rows.first().getByText('Đang tắt')).toBeVisible();
  await expect(page.getByText('2 câu đang bật, tổng 3 câu')).toBeVisible();
  await rows.first().getByRole('button', { name: 'Xoá' }).click();
  await page.getByRole('dialog', { name: 'Xoá câu hỏi này?' }).getByRole('button', { name: 'Xoá câu hỏi' }).click();
  await expect(page.getByText('Không có câu nào khớp.')).toBeVisible();
  await page.getByLabel('Tìm câu hỏi').fill('');
  await expect(rows).toHaveCount(2);

  // Ẩn chủ đề.
  await page.getByRole('tab', { name: 'Chủ đề' }).click();
  await topics.getByRole('listitem').filter({ hasText: key }).getByRole('switch', { name: 'Hiện ở sảnh' }).click();
  await expect(topics.getByRole('listitem').filter({ hasText: key }).getByText('Đang ẩn')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
