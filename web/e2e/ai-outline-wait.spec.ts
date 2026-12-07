import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/**
 * Màn chờ khi AI lập dàn bài: có vòng quay, đồng hồ, các bước, khung xương và nút Dừng. Giả lập bằng `page.route` (cổng AI giả của dev trả ngay nên không đủ lâu để xem).
 * Ca 1: lúc gửi nguồn lên (chưa có mã job) form ẩn, màn chờ hiện, không có nút Dừng. Ca 2: job RUNNING, bấm Dừng thì gọi dừng job và quay lại form còn nguyên chữ đã nhập.
 */
const status = { available: true, maxItems: 5, sourceMaxChars: 20000, courseMaxActivities: 100 };
const job = (id: string) => ({
  id,
  kind: 'OUTLINE',
  status: 'RUNNING',
  outline: null,
  structure: null,
  total: 0,
  done: 0,
  failed: 0,
  items: [],
  sourceCourseId: null,
  targetLanguage: null,
  titles: 0,
  titlesDone: 0,
  courseId: null,
  errorCode: null,
});

async function setup(page: Page) {
  const center = await ownerOfNewCenter(page);
  const jobId = crypto.randomUUID();
  await page.route('**/api/admin/ai/status', (route) => route.fulfill({ json: status }));
  await page.route(`**/api/admin/ai/course-jobs/${jobId}`, (route) => route.fulfill({ json: job(jobId) }));
  const cancels: string[] = [];
  await page.route('**/api/admin/ai/jobs/*/cancel', (route) => {
    cancels.push(route.request().url());
    return route.fulfill({ status: 204 });
  });
  // Giữ yêu cầu lập dàn bài 3 giây để thấy bước "đang gửi nguồn lên", rồi trả job RUNNING.
  await page.route('**/api/admin/ai/course/outline', async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 3000));
    await route.fulfill({ json: job(jobId) });
  });
  await page.goto(adminUrl(center.slug, '/courses/new/ai'));
  const topic = page.getByRole('textbox', { name: 'Chủ đề của khoá' });
  await topic.fill('Colours and animals');
  await page.getByRole('button', { name: 'Lập dàn bài' }).click();
  return { topic, cancels };
}

const waitPanel = (page: Page) => page.locator('[aria-busy="true"]').filter({ hasText: 'Đã chờ' });

test('AI lập dàn bài: màn chờ có tiến trình, đồng hồ, khung xương; Dừng thì quay lại form còn nguyên', async ({ page }, testInfo) => {
  const { topic, cancels } = await setup(page);
  const wait = waitPanel(page);
  await expect(wait.getByText('Đang gửi nguồn lên…')).toBeVisible();
  await expect(wait.getByRole('button', { name: 'Dừng và quay lại' })).toHaveCount(0);
  await expect(topic).toBeHidden();

  // Đã có job: tiêu đề, bước hiện tại, dự kiến theo cỡ khoá, nút Dừng.
  await expect(wait.getByText('AI đang lập dàn bài')).toBeVisible();
  await expect(wait.locator('li[aria-current="step"]')).toHaveCount(1);
  await expect(wait.getByText(/Dàn bài dự kiến: khoảng \d+ bài học, \d+ bài tập\./)).toBeVisible();
  await expect(wait.getByText(/Đã chờ \d+:\d\d/)).toBeVisible();
  // Đồng hồ không đứt giữa giai đoạn gửi nguồn và giai đoạn có job: tới đây đã ít nhất 3 giây.
  await expect(wait.getByText(/Đã chờ 0:0[3-9]|Đã chờ 0:[1-5]\d|Đã chờ [1-9]:\d\d/)).toBeVisible();
  await page.screenshot({ path: testInfo.outputPath('outline-wait.png'), fullPage: true });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Dừng: gọi dừng job, về form với chữ đã nhập còn nguyên.
  await wait.getByRole('button', { name: 'Dừng và quay lại' }).click();
  await expect.poll(() => cancels.length).toBe(1);
  await expect(topic).toBeVisible();
  await expect(topic).toHaveValue('Colours and animals');
  await expect(page).not.toHaveURL(/job=/);
});

test('AI lập dàn bài: tải lại giữa chừng thì đồng hồ giữ mốc cũ và không nói số bài của form mặc định', async ({ page }) => {
  const { cancels } = await setup(page);
  await expect(waitPanel(page).getByText('AI đang lập dàn bài')).toBeVisible();
  await page.reload();
  const again = waitPanel(page);
  await expect(again.getByText('AI đang lập dàn bài')).toBeVisible();
  await expect(again.getByText(/Đã chờ 0:0[3-9]|Đã chờ 0:[1-5]\d|Đã chờ [1-9]:\d\d/)).toBeVisible();
  await expect(again.getByText(/Dàn bài dự kiến/)).toHaveCount(0);
  await again.getByRole('button', { name: 'Dừng và quay lại' }).click();
  await expect.poll(() => cancels.length).toBe(1);
  await expect(page.getByRole('textbox', { name: 'Chủ đề của khoá' })).toBeVisible();
});
