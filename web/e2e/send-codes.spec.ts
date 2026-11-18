import { expect, test, type Page } from '@playwright/test';
import { grantCredits, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter, unique } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Khoá đã xuất bản và một lô `quantity` mã, dựng qua API (Studio, tạo lô đã có e2e riêng): việc cần thử ở đây là gửi mã. */
async function batchOf(page: Page, quantity: number): Promise<string> {
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Cambridge Movers' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Colours', kind: 'STANDARD' });
  await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
    type: 'MCQ',
    title: 'Sky colour',
    content: { prompt: [{ type: 'TEXT', markdown: 'What colour is the sky?' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
  });
  await post(`/courses/${course.id}/publish`, {});
  const batch = await post('/code-batches', { courseId: course.id, quantity, durationMonths: 3, validityFrom: 'ACTIVATION', label: 'Lớp Movers 3A', requestId: crypto.randomUUID() });
  return batch.id;
}

test('gửi mã cho phụ huynh: dán danh sách, mỗi dòng một mã chưa gửi, kết quả từng dòng, gửi lại từng mã', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 100);
  const batchId = await batchOf(page, 3);
  await page.goto(adminUrl(center.slug, `/codes/${batchId}`));
  await page.getByRole('link', { name: 'Gửi email' }).click();
  await expect(page.getByRole('heading', { name: 'Gửi mã cho phụ huynh', level: 1 })).toBeVisible();
  // Điện thoại: không cuộn ngang (lưới một cột co theo nội dung dài từng làm trang rộng hơn màn hình và nút gửi bị che).
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await expect(page.getByRole('combobox', { name: 'Lấy mã từ lô' })).toContainText('Còn 3 mã chưa gửi lần nào');

  // Dòng sai định dạng bị bỏ qua; dòng thứ tư hợp lệ không còn mã (lô chỉ có 3).
  const [a, b, c, d] = ['pa', 'pb', 'pc', 'pd'].map((p) => `${unique(p)}@example.com`);
  await page.getByLabel('Email phụ huynh').fill([a, 'hoangyen@gmail', `Bố Bin <${b.toUpperCase()}>`, c, d].join('\n'));
  const rows = page.getByRole('list', { name: 'Mã dự kiến cho từng dòng' }).getByRole('listitem');
  await expect(rows).toHaveCount(5);
  await expect(rows.nth(0)).toContainText('Mã số 1');
  await expect(rows.nth(1)).toContainText('Sai định dạng');
  // "Tên <email>": lấy địa chỉ trong ngoặc, chữ thường.
  await expect(rows.nth(2)).toContainText(b);
  await expect(rows.nth(2)).toContainText('Mã số 2');
  await expect(rows.nth(4)).toContainText('Chưa có mã');
  await expect(page.getByText('1 dòng sai định dạng (hoangyen@gmail) sẽ bị bỏ qua.')).toBeVisible();
  // Xem trước dùng mã thật đầu tiên chưa gửi, tiêu đề không có tên trung tâm.
  await expect(page.getByText('Mã học của bạn trên Moov App')).toBeVisible();

  await page.getByRole('button', { name: 'Gửi 3 email' }).click();
  // Dòng sai định dạng cũng có trong kết quả (không lặng lẽ biến mất).
  await expect(page.getByText('Đã gửi 3/5 email.')).toBeVisible();
  const results = page.getByRole('list', { name: 'Kết quả gửi' }).getByRole('listitem');
  await expect(results.filter({ hasText: 'Đã gửi' })).toHaveCount(3);
  await expect(results.filter({ hasText: d })).toContainText('Chưa có mã');
  await expect(results.filter({ hasText: 'hoangyen@gmail' })).toContainText('Sai địa chỉ');

  // Gửi lại các dòng chưa gửi được (cả dòng sai để sửa): lô đã hết mã chưa gửi, nút gửi khoá.
  await page.getByRole('button', { name: 'Gửi lại 2 dòng chưa gửi được' }).click();
  await expect(page.getByLabel('Email phụ huynh')).toHaveValue(`${d}\nhoangyen@gmail`);
  await expect(page.getByRole('combobox', { name: 'Lấy mã từ lô' })).toContainText('Còn 0 mã chưa gửi lần nào');
  await expect(page.getByRole('button', { name: 'Chưa có email để gửi' })).toBeDisabled();

  // Chi tiết lô: mã đã gửi có ngày gửi (không có địa chỉ); gửi lại ngay thì bị chặn chờ một phút.
  await page.getByRole('link', { name: 'Về lô mã' }).click();
  // Trạng thái có hai bản (điện thoại: dưới mã; màn rộng: cột riêng), chỉ một bản hiện.
  await expect(page.getByText(/^Đã gửi \d{2}\/\d{2}\/\d{4}$/).filter({ visible: true })).toHaveCount(3);
  await expect(page.getByText(a)).toHaveCount(0);
  // Hết mã chưa gửi: không còn lối sang màn gửi theo danh sách.
  await expect(page.getByRole('link', { name: 'Gửi mã cho phụ huynh' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Gửi lại mã số 1' }).click();
  await expect(page.getByText('Mã này đã gửi trước đó', { exact: false })).toBeVisible();
  await page.getByLabel('Email phụ huynh nhận mã số 1').fill(a);
  await page.getByRole('button', { name: 'Gửi mã', exact: true }).click();
  await expect(page.getByRole('alert').filter({ hasText: 'Mã này vừa được gửi. Đợi một phút rồi gửi lại.' })).toBeVisible();
});

test('gửi một mã ngay trong bảng của lô', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 100);
  const batchId = await batchOf(page, 2);
  await page.goto(adminUrl(center.slug, `/codes/${batchId}`));

  await page.getByRole('button', { name: 'Gửi mã số 2' }).click();
  await page.getByLabel('Email phụ huynh nhận mã số 2').fill('khong-phai-email');
  await page.getByRole('button', { name: 'Gửi mã', exact: true }).click();
  // Trình duyệt chặn ô email sai trước khi gọi api: form vẫn mở.
  await expect(page.getByLabel('Email phụ huynh nhận mã số 2')).toBeVisible();
  await page.getByLabel('Email phụ huynh nhận mã số 2').fill(`${unique('pe')}@example.com`);
  await page.getByRole('button', { name: 'Gửi mã', exact: true }).click();
  await expect(page.getByText('Đã gửi mã số 2.', { exact: false })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Gửi lại mã số 2' })).toHaveText('Gửi lại');
  await expect(page.getByRole('button', { name: 'Gửi mã số 1' })).toHaveText('Gửi');
});

test('lô đã tải Excel phải xác nhận; mất phản hồi khi gửi thì gửi lại đúng danh sách, không phát mã thứ hai', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 100);
  const batchId = await batchOf(page, 4);
  await page.goto(adminUrl(center.slug, `/codes/${batchId}`));
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Tải Excel' }).click();
  await download;

  await page.getByRole('link', { name: 'Gửi email' }).click();
  await expect(page.getByText('Lô này đã tải Excel hoặc PDF thẻ in', { exact: false })).toBeVisible();
  const [a, b] = ['pf', 'pg'].map((p) => `${unique(p)}@example.com`);
  await page.getByLabel('Email phụ huynh').fill(`${a}\n${b}`);
  await expect(page.getByRole('button', { name: 'Gửi 2 email' })).toBeDisabled();
  await page.getByLabel('Tôi chắc các mã chưa gửi', { exact: false }).check();

  // Server nhận và gửi, nhưng trình duyệt không nhận được phản hồi.
  await page.route('**/api/admin/code-batches/*/send', async (route) => {
    await route.fetch();
    await route.abort('connectionreset');
  });
  await page.getByRole('button', { name: 'Gửi 2 email' }).click();
  await expect(page.getByText('Không chắc thư đã đi chưa', { exact: false })).toBeVisible();
  await expect(page.getByLabel('Email phụ huynh')).not.toBeEditable();
  await page.unroute('**/api/admin/code-batches/*/send');

  // Gửi lại đúng các cặp mã–email cũ: mã đã đi không gửi lần hai, không tốn thêm mã nào.
  await page.getByRole('button', { name: 'Gửi lại', exact: true }).click();
  await expect(page.getByText('2 dòng có mã đã gửi trước đó', { exact: false })).toBeVisible();
  await expect(page.getByRole('list', { name: 'Kết quả gửi' }).getByRole('listitem').filter({ hasText: 'Đã gửi trước đó' })).toHaveCount(2);
  await expect(page.getByRole('button', { name: /^Gửi lại \d+ dòng/ })).toHaveCount(0);
  await expect(page.getByRole('combobox', { name: 'Lấy mã từ lô' })).toContainText('Còn 2 mã chưa gửi lần nào');
});
