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

test('kho Moov: MOOV đưa khoá vào kho, trung tâm xem trước, thêm vào app, phát mã khoá kho, gỡ khỏi app', async ({ page, browser }) => {
  const title = `Cambridge Starters ${unique('k')}`;
  await signInAsMoovAdmin(page);
  const courseId = await publishMoovCourse(page, title);

  // MOOV: nút "Đưa vào kho" ở Studio của khoá đã xuất bản; trung tâm MOOV không có mục Kho Moov.
  await page.goto(`http://moov.app.localhost:3000/admin/courses/${courseId}`);
  await expect(page.getByText('Khoá chưa ở kho.')).toBeVisible();
  await page.getByRole('button', { name: 'Đưa vào kho' }).click();
  await expect(page.getByRole('button', { name: 'Rút khỏi kho' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Kho Moov' })).toHaveCount(0);
  // Mở thẳng /admin/library ở trung tâm MOOV: chỉ xem, không có nút thêm vào app.
  await page.goto('http://moov.app.localhost:3000/admin/library');
  await expect(page.getByRole('listitem').filter({ hasText: title })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Thêm vào app' })).toHaveCount(0);

  // Trung tâm khác: thẻ khoá có thế giới, số bài; chưa thêm.
  const owner = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? undefined })).newPage();
  const center = await ownerOfNewCenter(owner);
  grantCredits(center.slug, 10);
  await owner.goto(adminUrl(center.slug, '/library'));
  await expect(owner.getByRole('heading', { level: 1, name: 'Kho giáo trình Moov' })).toBeVisible();
  const card = owner.getByRole('listitem').filter({ hasText: title });
  await expect(card.getByText('Rừng Phiêu Lưu')).toBeVisible();
  await expect(card.getByText('1 bài · 0 đề thi')).toBeVisible();

  // Xem trước: sườn khoá, rồi một bài như học sinh thấy, không có đáp án.
  await card.getByRole('link', { name: `Xem trước ${title}` }).click();
  await expect(owner.getByRole('heading', { level: 1, name: title })).toBeVisible();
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
  await page.goto(`http://moov.app.localhost:3000/admin/courses/${courseId}`);
  await page.getByRole('button', { name: 'Rút khỏi kho' }).click();
  await expect(page.getByRole('button', { name: 'Đưa vào kho' })).toBeVisible();
  await owner.reload();
  await expect(owner.getByText('Moov đã rút khoá này khỏi kho')).toBeVisible();
  await expect(owner.getByRole('button', { name: 'Thêm vào app' })).toHaveCount(0);
  await owner.context().close();
});
