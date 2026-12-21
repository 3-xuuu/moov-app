import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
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
  await page.getByText('Giới thiệu khoá (trang phụ huynh').click();
  await page.getByLabel('Chủ đề của chặng').first().fill('Màu sắc {lessonsTotal}');
  await page.getByRole('button', { name: 'Thêm phần tử' }).first().click();
  await page.getByLabel('Tiêu đề 1').first().fill('Khoá học vui');
  await page.getByRole('button', { name: 'Lưu giới thiệu' }).click();
  await expect(page.getByText('Đã lưu giới thiệu khoá.')).toBeVisible();
  // Chỗ giữ chỗ lạ bị từ chối
  await page.getByLabel('Chủ đề của chặng').first().fill('Sai {nope}');
  await page.getByRole('button', { name: 'Lưu giới thiệu' }).click();
  await expect(page.getByRole('alert').filter({ hasText: /nope/ })).toBeVisible();
  // Chuyển sang bản dịch (en gốc → vi): phải cùng số phần tử
  const api = await page.request.get(`${origin}/api/admin/courses/${courseId}/overview?language=en`);
  const body = await api.json();
  expect(body.stages[0].theme).toBe('Màu sắc {lessonsTotal}');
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
  await student.goto(`${home}/courses/${courseId}/overview`);
  await expect(student.getByText(/Chủ đề: (Màu sắc|Bản Việt)/)).toBeVisible();
});
