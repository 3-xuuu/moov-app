import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { solidPng } from './helpers';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('Studio lưu giới thiệu khoá (gốc và bản dịch), chỉ trang giới thiệu mang overview, bản đồ thì không', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, null, 1, false);
  const addLang = await page.request.post(`${new URL(page.url()).origin}/api/admin/courses/${courseId}/languages`, { headers: { Origin: new URL(page.url()).origin }, data: { language: 'vi' } });
  expect(addLang.ok(), await addLang.text()).toBeTruthy();
  const origin = new URL(page.url()).origin;
  await page.goto(`${origin}/admin/courses/${courseId}`);
  await page.getByRole('link', { name: 'Soạn trang giới thiệu' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Trang giới thiệu khoá' })).toBeVisible();
  await expect(page.getByText('ví dụ "Thi chứng chỉ từ {passScore} điểm"')).toBeVisible();
  await page.getByLabel('Mô tả khoá').fill('Khoá mở đầu cho bé');
  await page.getByLabel('Chủ đề của chặng').first().fill('Màu sắc {lessonsTotal}');
  await page.getByRole('button', { name: 'Thêm phần tử' }).first().click();
  await page.getByLabel('Tiêu đề 1').first().fill('Khoá học vui');
  await page.getByRole('button', { name: 'Lưu giới thiệu' }).click();
  await expect(page.getByText('Đã lưu giới thiệu khoá.')).toBeVisible();
  // Mô tả bị đổi ở nơi khác khi form đang mở: Lưu mà không sửa ô thì không đè chữ mới.
  const elsewhere = await page.request.put(`${origin}/api/admin/courses/${courseId}/overview?language=en`, { headers: { Origin: origin },
    data: { ...(await (await page.request.get(`${origin}/api/admin/courses/${courseId}/overview?language=en`)).json()).lists, description: 'Sửa ở nơi khác' } });
  expect(elsewhere.ok(), await elsewhere.text()).toBeTruthy();
  for (let i = 0; i < 2; i++) {
    const done = page.waitForResponse((r) => r.request().method() === 'PUT' && r.url().includes('/overview'));
    await page.getByRole('button', { name: 'Lưu giới thiệu' }).click();
    expect((await done).ok()).toBeTruthy();
  }
  await expect(page.getByLabel('Mô tả khoá')).toHaveValue('Sửa ở nơi khác');
  // Chỗ giữ chỗ lạ bị từ chối
  await page.getByLabel('Chủ đề của chặng').first().fill('Sai {nope}');
  await page.getByRole('button', { name: 'Lưu giới thiệu' }).click();
  await expect(page.getByRole('alert').filter({ hasText: /nope/ })).toBeVisible();
  // Đổi ngôn ngữ rồi quay lại không mất chữ chưa lưu.
  await page.getByRole('radio', { name: 'Tiếng Việt' }).click();
  await page.getByRole('radio', { name: 'Tiếng Anh' }).click();
  await expect(page.getByLabel('Chủ đề của chặng').first()).toHaveValue('Sai {nope}');
  // Chuyển sang bản dịch (en gốc → vi): phải cùng số phần tử
  const api = await page.request.get(`${origin}/api/admin/courses/${courseId}/overview?language=en`);
  const body = await api.json();
  expect(body.stages[0].theme).toBe('Màu sắc {lessonsTotal}');
  expect(body.description).toBe('Sửa ở nơi khác');
  expect(body.lists.badges[0].title).toBe('Khoá học vui');
  const bad = await page.request.put(`${origin}/api/admin/courses/${courseId}/overview?language=vi`, { headers: { Origin: origin }, data: { stages: [], badges: [{ title: 'a', body: '' }, { title: 'b', body: '' }] } });
  expect(bad.status()).toBe(400);
  const good = await page.request.put(`${origin}/api/admin/courses/${courseId}/overview?language=vi`, { headers: { Origin: origin }, data: { stages: [{ id: body.stages[0].id, theme: 'Bản Việt', outcome: null }], badges: [{ title: 'Vui', body: '' }] } });
  expect(good.ok(), await good.text()).toBeTruthy();
  // Học viên: /overview có overview, bản đồ (GET course) thì không.
  const studentApi = student.context().request;
  const map = await (await studentApi.get(`${home}/api/student/courses/${courseId}`)).json();
  const ov = await (await studentApi.get(`${home}/api/student/courses/${courseId}/overview`)).json();
  expect(map.overview ?? null).toBeNull();
  expect(ov.overview.stages[0].theme).toBeTruthy();
  expect(ov.overview.badges[0].title).toBeTruthy();
  // Phần của trung tâm nằm cùng trang; địa chỉ cũ trong Cửa hàng chuyển về đây.
  await page.goto(`${origin}/admin/shop/landings/${courseId}`);
  await expect(page).toHaveURL(new RegExp(`/admin/courses/${courseId}/intro\\?from=shop$`));
  await expect(page.getByRole("link", { name: "← Các khoá" })).toHaveAttribute("href", "/admin/shop/landings");
  const intro = page.getByLabel('Lời giới thiệu ngắn của trung tâm');
  // Chữ quá ngắn: báo ngay dưới ô, không gửi lên api. Chữ có đường dẫn: api từ chối và ô đó được chỉ ra.
  await intro.fill('s');
  await page.getByRole('button', { name: 'Lưu', exact: true }).click();
  await expect(page.getByText('Cần ít nhất 10 ký tự (đang có 1), hoặc để trống.')).toBeVisible();
  await expect(page.getByText('Chưa lưu: sửa các ô được báo lỗi.')).toBeVisible();
  await intro.fill('Xem thêm tại https://example.com nhé cả nhà.');
  await page.getByRole('button', { name: 'Lưu', exact: true }).click();
  await expect(page.getByText('Không ghi số điện thoại, email hay đường dẫn ở ô này.')).toBeVisible();
  await intro.fill('Trung tâm dạy lập trình cho bé từ sáu tuổi.');
  // Tải ảnh lên không được xoá chữ đang gõ.
  await page.getByLabel('Ảnh đầu trang').setInputFiles({ name: 'anh.png', mimeType: 'image/png', buffer: solidPng(400, 300, [20, 60, 160]) });
  await expect(page.getByRole('button', { name: 'Đổi ảnh' })).toBeVisible();
  await expect(intro).toHaveValue('Trung tâm dạy lập trình cho bé từ sáu tuổi.');
  // Lưu phần của trung tâm rồi tải lại: chữ, liên hệ, cảm nhận và ảnh còn nguyên; cảm nhận để trống bị bỏ.
  await page.getByLabel('Số điện thoại').fill('0901234567');
  await page.getByLabel('Link Zalo').fill('https://zalo.me/0901234567');
  await page.getByRole('button', { name: 'Thêm cảm nhận' }).click();
  await page.getByRole('button', { name: 'Thêm cảm nhận' }).click();
  await page.getByLabel('Nội dung cảm nhận').first().fill('Con thích học và hay khoe sản phẩm với cả nhà.');
  await page.getByLabel('Tên người viết (ví dụ: Mẹ bé An)').first().fill('Mẹ bé Na');
  await page.getByRole('button', { name: 'Lưu', exact: true }).click();
  await expect(page.getByText('Đã lưu.', { exact: true })).toBeVisible();
  await expect(page.getByLabel('Nội dung cảm nhận')).toHaveCount(1);
  await page.reload();
  await expect(intro).toHaveValue('Trung tâm dạy lập trình cho bé từ sáu tuổi.');
  await expect(page.getByLabel('Số điện thoại')).toHaveValue('0901234567');
  await expect(page.getByLabel('Tên người viết (ví dụ: Mẹ bé An)')).toHaveValue('Mẹ bé Na');
  await expect(page.getByRole('button', { name: 'Đổi ảnh' })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await student.goto(`${home}/courses/${courseId}/overview`);
  await expect(student.getByText(/Chủ đề: (Màu sắc|Bản Việt)/)).toBeVisible();
});
