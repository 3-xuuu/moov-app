import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

/** Mở một mục menu: trên điện thoại phải mở menu trước. */
async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name }).click();
}

/**
 * Thêm một trang CONTENT vào mọi bài học của khoá qua API: xuất bản đòi mỗi bài học có ít nhất một bài tập, mà giao diện
 * soạn bài tập chưa có (tuần 4, lát sau). Dùng cùng cookie đăng nhập của trang.
 */
async function addActivityToEveryLesson(page: Page) {
  const origin = new URL(page.url()).origin;
  const courseId = new URL(page.url()).pathname.split('/').pop();
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${courseId}`)).json();
  for (const unit of tree.modules) {
    for (const lesson of unit.lessons) {
      const res = await page.request.post(`${origin}/api/admin/courses/${courseId}/lessons/${lesson.id}/activities`, {
        headers: { Origin: origin },
        data: { type: 'CONTENT', title: 'Trang', content: { blocks: [{ type: 'TEXT', markdown: 'Xin chào' }] } },
      });
      expect(res.ok()).toBeTruthy();
    }
  }
}

/** Đổi thứ tự bằng bàn phím: nhấc bằng Space, mũi tên, thả bằng Space. Cùng đường với cảm ứng, chỉ khác đầu vào. */
async function moveDown(page: Page, handleName: string) {
  const handle = page.getByRole('button', { name: handleName });
  await handle.focus();
  // dnd-kit gắn bộ nghe phím sau khi nhấc và dịch theo từng khung hình: phải chờ giữa các phím, bấm dồn thì bị bỏ.
  await page.keyboard.press('Space');
  await page.waitForTimeout(250);
  await page.keyboard.press('ArrowDown');
  await page.waitForTimeout(250);
  await page.keyboard.press('Space');
}

test('soạn khoá: thêm module và bài, đổi thứ tự, xuất bản, sửa tiếp thì báo có thay đổi chưa xuất bản', async ({ page, isMobile }) => {
  await ownerOfNewCenter(page);
  await openNav(page, isMobile, 'Khoá học & Studio');
  await page.getByLabel('Tên khoá học').fill('Cambridge Starters');
  await page.getByRole('button', { name: 'Tạo', exact: true }).click();
  await page.getByRole('link', { name: 'Cambridge Starters' }).click();

  await expect(page.getByRole('heading', { name: 'Cambridge Starters', level: 1 })).toBeVisible();
  await expect(page.getByText('Chưa xuất bản', { exact: true })).toBeVisible();

  // Xuất bản khoá rỗng bị từ chối bằng câu dễ hiểu. Lần xuất bản đầu hỏi nước hiện và bán trước, mặc định là nước của trung tâm.
  await page.getByRole('button', { name: 'Xuất bản' }).click();
  const countries = page.getByRole('dialog');
  await expect(countries.getByRole('radio', { name: 'Chỉ các nước đã chọn' })).toBeChecked();
  await countries.getByRole('button', { name: 'Xuất bản' }).click();
  await expect(page.getByText('Khoá chưa có module nào để xuất bản.', { exact: true })).toBeVisible();

  await page.getByRole('button', { name: 'Thêm module' }).click();
  await page.getByPlaceholder('Tên module').fill('Unit 1');
  await page.getByRole('button', { name: 'Thêm module' }).click();
  await expect(page.getByRole('heading', { name: 'Unit 1' })).toBeVisible();
  await page.getByRole('button', { name: 'Thêm module' }).click();
  await page.getByPlaceholder('Tên module').fill('Unit 2');
  await page.getByRole('button', { name: 'Thêm module' }).click();
  await expect(page.getByRole('heading', { name: 'Unit 2' })).toBeVisible();

  // Module chưa có bài thì không xuất bản được.
  await page.getByRole('button', { name: 'Xuất bản' }).click();
  await expect(page.getByText('Có module chưa có bài học', { exact: false })).toBeVisible();

  const unit1 = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Unit 1' }) });
  for (const title of ['Colours', 'Animals']) {
    await unit1.getByRole('button', { name: 'Thêm bài học' }).click();
    await unit1.getByPlaceholder('Tên bài học').fill(title);
    await unit1.getByRole('button', { name: 'Thêm bài học' }).click();
    await expect(unit1.getByText(title, { exact: true })).toBeVisible();
  }
  const unit2 = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Unit 2' }) });
  await unit2.getByRole('button', { name: 'Thêm bài học' }).click();
  await unit2.getByPlaceholder('Tên bài học').fill('Mock test');
  await unit2.getByLabel('Loại').selectOption('EXAM');
  await unit2.getByRole('button', { name: 'Thêm bài học' }).click();
  await expect(unit2.getByText('Đề thi', { exact: true })).toBeVisible();

  // Đổi thứ tự bài trong Unit 1: Colours xuống dưới Animals. Tải lại trang vẫn giữ thứ tự (đã lưu ở server).
  await moveDown(page, 'Kéo để đổi thứ tự: Colours');
  const lessonOrder = unit1.locator('ul li span.truncate');
  await expect(lessonOrder).toHaveText(['Animals', 'Colours']);
  await page.reload();
  await expect(page.locator('section').filter({ has: page.getByRole('heading', { name: 'Unit 1' }) }).locator('ul li span.truncate')).toHaveText(['Animals', 'Colours']);

  // Đổi thứ tự module.
  await moveDown(page, 'Kéo để đổi thứ tự: Unit 1');
  await expect(page.locator('section h3')).toHaveText([/Unit 2$/, /Unit 1$/]);

  // Bài học chưa có bài tập thì chưa xuất bản được. Trang vừa tải lại nên khoá chưa xuất bản lần nào vẫn hỏi nước.
  await page.getByRole('button', { name: 'Xuất bản' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Xuất bản' }).click();
  await expect(page.getByText('Có bài học chưa có bài tập', { exact: false })).toBeVisible();
  await addActivityToEveryLesson(page);
  await page.reload();

  // Xuất bản. Trang vừa tải lại mà khoá chưa xuất bản lần nào nên vẫn hỏi nước.
  await page.getByRole('button', { name: 'Xuất bản' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Xuất bản' }).click();
  await expect(page.getByText('Đã xuất bản bản 1.', { exact: true })).toBeVisible();
  await expect(page.getByText('Đã xuất bản bản 1', { exact: true }).first()).toBeVisible();
  await expect(page.getByRole('button', { name: 'Xuất bản' })).toBeDisabled();

  // Sửa tiếp: có thay đổi chưa xuất bản, nút Xuất bản bật lại.
  const unit2Again = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Unit 2' }) });
  await unit2Again.getByRole('button', { name: 'Sửa tên' }).first().click();
  // Khi đang sửa tên, heading biến mất nên không tìm lại module theo tên cũ được: ô nhập đang mở là ô duy nhất.
  await page.getByPlaceholder('Tên module').fill('Unit 2 mới');
  await page.locator('form').filter({ has: page.getByPlaceholder('Tên module') }).getByRole('button', { name: 'Lưu' }).click();
  await expect(page.getByRole('heading', { name: 'Unit 2 mới' })).toBeVisible();
  await expect(page.getByText('Có thay đổi chưa xuất bản')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Xuất bản' })).toBeEnabled();

  // Chọn thế giới của khoá cho app học sinh: một cú bấm là lưu, và giữ sau khi tải lại.
  const ocean = page.getByRole('radio', { name: 'Đại Dương Xanh' });
  await expect(ocean).not.toBeChecked();
  // Bấm vào thẻ (nhãn bao quanh radio): radio chỉ ẩn bằng sr-only nên không có toạ độ bấm đáng tin.
  await page.locator('label').filter({ has: ocean }).click();
  await expect(ocean).toBeChecked();
  await page.reload();
  await expect(page.getByRole('radio', { name: 'Đại Dương Xanh' })).toBeChecked();
});

test('chuyển bài sang chặng khác bằng ô chọn: bài đổi chỗ, chặng nguồn đánh số lại', async ({ page }) => {
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Khoá chuyển bài' });
  const unit1 = (await post(`/courses/${course.id}/modules`, { title: 'Unit 1' })).modules[0].id;
  const unit2 = (await post(`/courses/${course.id}/modules`, { title: 'Unit 2' })).modules[1].id;
  await post(`/courses/${course.id}/modules/${unit1}/lessons`, { title: 'Bài A', kind: 'STANDARD' });
  await post(`/courses/${course.id}/modules/${unit1}/lessons`, { title: 'Bài B', kind: 'STANDARD' });
  await post(`/courses/${course.id}/modules/${unit2}/lessons`, { title: 'Bài C', kind: 'STANDARD' });

  await page.goto(adminUrl(center.slug, `/courses/${course.id}`));
  const moved = page.waitForResponse((res) => res.request().method() === 'PUT' && res.url().endsWith('/move') && res.ok());
  await page.getByLabel('Chuyển bài Bài A sang chặng khác').selectOption({ label: 'Chặng 2 · Unit 2' });
  await moved;

  // Bài A nằm cuối Unit 2 (sau Bài C), Unit 1 chỉ còn Bài B.
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  expect(tree.modules[0].lessons.map((l: { title: string }) => l.title)).toEqual(['Bài B']);
  expect(tree.modules[1].lessons.map((l: { title: string }) => l.title)).toEqual(['Bài C', 'Bài A']);
  expect(tree.modules[0].lessons[0].position).toBe(1);
});
