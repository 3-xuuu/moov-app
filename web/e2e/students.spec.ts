import { expect, test, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter, unique } from './helpers';
import { skipIntro } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const ESSAY = 'I played football with my friends on Sunday.';

/** Khoá 1 chặng: bài 1 một câu trắc nghiệm, bài 2 đề thi 10 phút có phần Reading (trắc nghiệm) và Writing (bài viết). */
async function publishCourse(page: Page): Promise<string> {
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Cambridge Movers' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1 · Colours' });
  const moduleId = tree.modules[0].id;
  tree = await post(`/courses/${course.id}/modules/${moduleId}/lessons`, { title: 'Colours', kind: 'STANDARD' });
  const lesson = tree.modules[0].lessons[0].id;
  tree = await post(`/courses/${course.id}/modules/${moduleId}/lessons`, { title: 'Mock test', kind: 'EXAM', timeLimitMinutes: 10 });
  const exam = tree.modules[0].lessons[1].id;
  const mcq = (title: string) => ({
    type: 'MCQ',
    title,
    content: { prompt: [{ type: 'TEXT', markdown: 'What colour is the sky?' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
  });
  await post(`/courses/${course.id}/lessons/${lesson}/activities`, mcq('Sky colour'));
  await post(`/courses/${course.id}/lessons/${exam}/activities`, { ...mcq('Reading 1'), section: 'Reading' });
  await post(`/courses/${course.id}/lessons/${exam}/activities`, {
    type: 'WRITING',
    title: 'Your weekend',
    section: 'Writing',
    content: { prompt: [{ type: 'TEXT', markdown: 'Write about your weekend.' }], maxWords: 50 },
  });
  await post(`/courses/${course.id}/publish`, {});
  return course.id;
}

test('học sinh và báo cáo: danh sách có lọc, chi tiết tiến độ và đề thi, bài viết, xuất Excel, reset thiết bị', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const courseId = await publishCourse(page);
  const origin = new URL(page.url()).origin;
  const batch = await page.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', label: 'Lớp 5A', requestId: crypto.randomUUID() },
  });
  expect(batch.ok()).toBeTruthy();
  const [code] = availableCodes(center.slug);

  // Học sinh: kích hoạt, làm bài 1, thi đề có bài viết.
  const email = `${unique('hs')}@example.com`;
  const student = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? undefined })).newPage();
  await student.goto(`http://${center.slug}.app.localhost:3000/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await student.getByRole('link', { name: 'Vào thế giới' }).click();
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await student.getByRole('radio', { name: 'Blue' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await student.getByRole('button', { name: 'Hoàn thành bài học' }).click();
  await student.getByRole('link', { name: 'Bài tiếp theo' }).click();
  await student.getByRole('button', { name: 'Bắt đầu thi' }).click();
  await student.getByRole('radio', { name: 'Blue' }).check();
  await expect(student.getByRole('link', { name: 'Câu 1, đã lưu' })).toBeVisible();
  await student.getByRole('navigation', { name: 'Các phần của đề' }).getByRole('button', { name: 'Writing' }).click();
  await student.getByLabel('Bài viết của em').fill(ESSAY);
  await expect(student.getByRole('link', { name: 'Câu 2, đã lưu' })).toBeVisible();
  await student.getByRole('button', { name: 'Nộp bài' }).click();
  await expect(student.getByRole('heading', { name: 'Kết quả Mock test' })).toBeVisible();
  await student.context().close();

  // Trung tâm: danh sách (liên hệ dạng che, nhãn lô), lọc đã hết hạn thì trống.
  await page.goto(adminUrl(center.slug, '/students'));
  await expect(page.getByRole('heading', { level: 1, name: 'Học sinh' })).toBeVisible();
  await expect(page.getByText('1 lượt học')).toBeVisible();
  const row = page.getByRole('row').filter({ hasText: 'Cambridge Movers' });
  await expect(row.getByText('Lớp 5A')).toBeVisible();
  await expect(row.getByText(email)).toHaveCount(0);
  // Bộ lọc nằm trên URL: mở học sinh rồi quay lại vẫn giữ.
  await page.getByRole('button', { name: 'Đã hết hạn' }).click();
  await expect(page.getByText('Chưa có học sinh nào khớp bộ lọc.')).toBeVisible();
  await expect(page).toHaveURL(/status=EXPIRED/);
  await page.getByRole('button', { name: 'Đang học' }).click();
  await page.getByRole('row').filter({ hasText: 'Cambridge Movers' }).getByRole('link').click();
  await page.getByRole('link', { name: '← Học sinh' }).click();
  await expect(page.getByRole('button', { name: 'Đang học' })).toHaveAttribute('aria-pressed', 'true');

  // Xuất Excel: job nền, xong thì có nút tải (đọc lại job để có URL ký mới).
  await page.getByRole('button', { name: 'Xuất Excel' }).click();
  await expect(page.getByRole('button', { name: 'Tải file Excel (1 dòng)' })).toBeVisible({ timeout: 45_000 });
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Tải file Excel (1 dòng)' }).click();
  expect((await download).suggestedFilename()).toMatch(/\.xlsx$/);

  // Chi tiết: bài 1 xong 100%, đề thi có phần Writing không chấm tự động, xem được bài viết.
  await page.getByRole('row').filter({ hasText: 'Cambridge Movers' }).getByRole('link').click();
  await expect(page.getByRole('heading', { name: 'Tiến độ từng bài' })).toBeVisible();
  await expect(page.getByText('1/1 bài').first()).toBeVisible();
  const exam = page.getByRole('region', { name: 'Mock test' });
  await expect(exam.getByText('Lần thi đầu (tính điểm): 10/10 điểm')).toBeVisible();
  await expect(exam.getByText('Không chấm tự động')).toBeVisible();
  await exam.getByRole('button', { name: 'Xem bài viết' }).click();
  await expect(exam.getByText(ESSAY)).toBeVisible();

  // Reset thiết bị phải hỏi lại.
  await page.getByRole('button', { name: 'Reset thiết bị' }).click();
  await expect(page.getByRole('alertdialog', { name: 'Reset mọi thiết bị của em?' })).toBeVisible();
  await page.getByRole('alertdialog').getByRole('button', { name: 'Reset thiết bị' }).click();
  await expect(page.getByText('Đã reset 1 thiết bị.')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
