import { expect, test, type Page } from '@playwright/test';
import { grantCredits, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter, signInAsMoovAdmin, unique } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

// Gài trong đáp án và lời giải: bài xem trước của kho không được lộ (quy tắc bất biến 6).
const SECRET = 'DAP-AN-KHO-BI-MAT';

/** Trung tâm MOOV (slug `moov`, chủ là Moov admin của dev) soạn và xuất bản một khoá 1 chặng, 1 bài, 1 câu trắc nghiệm. */
async function publishMoovCourse(page: Page, title: string): Promise<string> {
  const origin = 'http://moov.app.localhost:3000';
  const call = async (method: 'post' | 'patch', path: string, data: unknown) => {
    const res = await page.request[method](`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await call('post', '/courses', { title });
  await call('patch', `/courses/${course.id}`, { title, description: 'Tiếng Anh cho bé 6–8 tuổi.', world: 'jungle' });
  let tree = await call('post', `/courses/${course.id}/modules`, { title: 'Unit 1 · Animals' });
  tree = await call('post', `/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Farm animals', kind: 'STANDARD' });
  await call('post', `/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
    type: 'MCQ',
    title: 'Which animal says moo?',
    content: {
      prompt: [{ type: 'TEXT', markdown: 'Which animal says moo?' }],
      options: [{ id: 'a', text: 'Cow', correct: true }, { id: 'b', text: 'Cat' }],
      explanation: SECRET,
    },
  });
  await call('post', `/courses/${course.id}/publish`, {});
  return course.id;
}

test('khoá kho cũ (C2: Kho Moov đã thay bằng Mẫu khoá học, api giữ nguyên): xem trước, thêm vào app, phát mã khoá kho, gỡ khỏi app', async ({ page, browser }) => {
  const title = `Cambridge Starters ${unique('k')}`;
  await signInAsMoovAdmin(page);
  const courseId = await publishMoovCourse(page, title);

  // C2: giao diện "Đưa vào kho" và danh sách Kho Moov đã gỡ (thay bằng Mẫu khoá học); api vẫn đưa khoá vào kho cho dữ liệu cũ.
  const moovOrigin = 'http://moov.app.localhost:3000';
  const setListed = async (listed: boolean) => {
    const res = await page.request.put(`${moovOrigin}/api/admin/courses/${courseId}/library`, { headers: { Origin: moovOrigin }, data: { listed } });
    expect(res.ok(), `library: ${res.status()} ${await res.text()}`).toBeTruthy();
  };
  await setListed(true);
  // Trung tâm MOOV không có mục Mẫu khoá học (mẫu soạn ở khu Moov admin) và Studio có "Tạo mẫu từ khoá này".
  await page.goto(`${moovOrigin}/admin/courses/${courseId}`);
  await expect(page.getByRole('link', { name: 'Mẫu khoá học' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Tạo mẫu' })).toHaveAttribute('href', new RegExp(`/moov-admin/templates/new\\?fromCourse=${courseId}$`));
  await expect(page.getByRole('button', { name: 'Đưa vào kho' })).toHaveCount(0);
  // Trung tâm MOOV không có thẻ "Bắt đầu" (không có credit, mã hay mẫu khoá học nên các bước không bao giờ xong).
  await page.goto(`${moovOrigin}/admin`);
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Bắt đầu' })).toHaveCount(0);

  // Trung tâm khác: mở thẳng trang khoá kho (danh sách Kho Moov đã chuyển sang Mẫu khoá học).
  const owner = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? undefined })).newPage();
  const center = await ownerOfNewCenter(owner);
  grantCredits(center.slug, 10);
  await owner.goto(adminUrl(center.slug, '/library'));
  await expect(owner).toHaveURL(/\/admin\/templates$/);
  await owner.goto(adminUrl(center.slug, `/library/${courseId}`));
  await expect(owner.getByRole('heading', { level: 1, name: title })).toBeVisible();

  // Xem trước: sườn khoá, rồi một bài như học sinh thấy, không có đáp án.
  await expect(owner.getByText('Unit 1 · Animals')).toBeVisible();
  const lessonResponse = owner.waitForResponse((res) => /\/api\/admin\/library\/[0-9a-f-]+\/lessons\//.test(res.url()));
  await owner.getByRole('link', { name: 'Xem trước Farm animals' }).click();
  expect(await (await lessonResponse).text()).not.toContain(SECRET);
  await expect(owner.getByRole('heading', { level: 1, name: 'Farm animals' })).toBeVisible();
  await expect(owner.getByText('Cow')).toBeVisible();
  await expect(owner.getByText(SECRET)).toHaveCount(0);

  // Thêm vào app; khoá kho chọn được trong form tạo lô mã.
  await owner.getByRole('link', { name: '← Về khoá học' }).click();
  await owner.getByRole('button', { name: 'Thêm vào app' }).click();
  await expect(owner.getByText('Đã thêm vào app')).toBeVisible();
  await owner.goto(adminUrl(center.slug, '/codes'));
  await owner.getByRole('button', { name: 'Tạo lô mã' }).click();
  // Wizard: bước 1 chọn khoá (thẻ có nhãn "Kho Moov"), bước 2 số lượng, bước 3 thời hạn, bước 4 xem lại chi phí rồi tạo.
  await owner.getByRole('radio', { name: new RegExp(title) }).check();
  await owner.getByRole('button', { name: 'Tiếp tục' }).click();
  await owner.getByLabel('Số mã', { exact: true }).fill('2');
  await owner.getByRole('button', { name: 'Tiếp tục' }).click();
  await owner.getByRole('button', { name: 'Tiếp tục' }).click();
  // Giá theo nguồn LIBRARY của `code.credit_cost` (dev: 1 credit mỗi mã).
  await expect(owner.getByText('−2 credit')).toBeVisible();
  await expect(owner.getByText('8', { exact: true })).toBeVisible();
  await owner.getByRole('button', { name: 'Tạo 2 mã' }).click();
  await expect(owner.getByText(/Đã tạo lô #\d+/)).toBeVisible();

  // Gỡ khỏi app phải hỏi lại; gỡ xong thì thêm lại được.
  await owner.goto(adminUrl(center.slug, `/library/${courseId}`));
  await owner.getByRole('button', { name: 'Gỡ khỏi app' }).click();
  await expect(owner.getByRole('alertdialog', { name: `Gỡ ${title} khỏi app?` })).toBeVisible();
  await owner.getByRole('alertdialog').getByRole('button', { name: 'Gỡ khỏi app' }).click();
  await expect(owner.getByRole('button', { name: 'Thêm vào app' })).toBeVisible();
  expect(await owner.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // MOOV rút khoá khỏi kho (cũng là dọn, để kho của DB dev không dài ra): trung tâm đã gỡ vẫn xem được nhưng không được mời
  // thêm lại (api sẽ 404).
  await setListed(false);
  await owner.reload();
  await expect(owner.getByText('Moov đã rút khoá này khỏi kho')).toBeVisible();
  await expect(owner.getByRole('button', { name: 'Thêm vào app' })).toHaveCount(0);
  await owner.context().close();
});
