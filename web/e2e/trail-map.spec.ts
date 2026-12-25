import { expect, test } from '@playwright/test';
import { attachPublishedWorld, resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const trailScene = {
  kind: 'trail',
  tile: { art: { moov: 'pyramid/tile' }, ratio: [1024, 1184], sky: '#fcc15e', pins: [[502, 125], [627, 375], [411, 625], [537, 875]] },
};

test('thế giới riêng kiểu đường mòn: ảnh lặp dọc, nút bài theo chấm, khoá mềm, chọn bài thì có nút vào học', async ({ page, browser }) => {
  // 6 chặng mỗi chặng một bài: 6 nút trên 2 ảnh (4 chấm mỗi ảnh).
  const { center, student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'pyramid', 5);
  await skipIntro(student);
  attachPublishedWorld(center.slug, courseId, 'pyramid', 'Bản đồ kim tự tháp', trailScene);
  const origin = new URL(page.url()).origin;
  const headers = { Origin: origin };
  expect((await page.request.patch(`${origin}/api/admin/courses/${courseId}`, { headers, data: { title: 'Cambridge Movers 2' } })).ok()).toBeTruthy();
  expect((await page.request.post(`${origin}/api/admin/courses/${courseId}/publish`, { headers, data: {} })).ok()).toBeTruthy();

  await student.goto(`${home}/courses/${courseId}`);
  const path = student.getByRole('list', { name: 'Đường học' });
  await expect(path.locator('img')).toHaveCount(2);
  const nodes = path.getByRole('button');
  await expect(nodes).toHaveCount(6);
  await expect(nodes.nth(0)).toHaveAttribute('aria-current', 'step');
  await expect(nodes.nth(1)).toHaveAttribute('data-state', 'locked');

  // Mọi nút đủ lớn để chạm (>= 44 px).
  for (const box of await nodes.evaluateAll((els) => els.map((el) => el.getBoundingClientRect().width))) expect(box).toBeGreaterThanOrEqual(44);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Bài khoá: bấm chỉ báo lời nhắc, không chọn bài.
  await nodes.nth(1).click();
  await expect(student.getByRole('status')).toContainText('Xong bài 1 là mở nhé');
  // Mặc định chỉ một nút gọn vào bài đang học; bấm một bài mới mở thẻ của bài đó, đóng thẻ thì về lại nút gọn.
  const go = student.getByRole('link', { name: 'Bắt đầu học · Bài 1' });
  const card = student.getByRole('region', { name: 'Bài đang chọn' });
  await expect(go).toHaveAttribute('href', /\/lessons\//);
  await expect(card).toHaveCount(0);
  await nodes.nth(0).click();
  await expect(card.getByRole('link')).toBeVisible();
  await expect(go).toHaveCount(0);
  await card.getByRole('button', { name: 'Đóng thẻ bài này' }).click();
  await expect(go).toBeVisible();
  await expect(nodes.nth(0)).toBeFocused();
  // Tên bài viết ngay trên nút; thanh trên ghi chặng và số bài đã xong.
  await expect(nodes.nth(0)).toContainText('Colours');
  await expect(student.getByRole('banner')).toContainText('Chặng 1 · 0/1 bài');
  // Bảng khoá học mở bằng nút "Khoá học" (thay cho panel cố định), Esc đóng.
  await student.getByRole('button', { name: 'Khoá học' }).click();
  await expect(student.getByRole('dialog', { name: 'Khoá học' })).toBeVisible();
  await student.keyboard.press('Escape');
  await expect(student.getByRole('dialog')).toHaveCount(0);
  await student.screenshot({ path: process.env.E2E_SHOT ? `${process.env.E2E_SHOT}-${test.info().project.name}.png` : test.info().outputPath('trail.png') });
});

test('đường mòn đi ngang: khung cuộn ngang, ảnh xếp ngang, nút theo chấm, không tràn trang', async ({ page, browser }) => {
  const { center, student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'pyramid', 5);
  const horizontalScene = {
    kind: 'trail',
    tile: { dir: 'h', art: { moov: 'pyramid/tile-h' }, ratio: [1184, 1024], sky: '#f8b64b', pins: [[125, 482], [375, 400], [625, 553], [875, 456]] },
  };
  await skipIntro(student);
  attachPublishedWorld(center.slug, courseId, 'pyramid', 'Kim tự tháp ngang', horizontalScene);
  const origin = new URL(page.url()).origin;
  const headers = { Origin: origin };
  expect((await page.request.patch(`${origin}/api/admin/courses/${courseId}`, { headers, data: { title: 'Cambridge Movers 3' } })).ok()).toBeTruthy();
  expect((await page.request.post(`${origin}/api/admin/courses/${courseId}/publish`, { headers, data: {} })).ok()).toBeTruthy();

  await student.goto(`${home}/courses/${courseId}`);
  const scroller = student.getByRole('region', { name: 'Đường học' });
  // Chỉ đếm ảnh trong danh sách bài: hai đầu còn một ảnh trang trí để mép bản đồ không hở.
  const tiles = scroller.getByRole('list').locator('img');
  await expect(tiles).toHaveCount(2);
  const nodes = scroller.getByRole('button');
  await expect(nodes).toHaveCount(6);
  // Hai ảnh nằm cạnh nhau (ngang), khung cuộn ngang được, trang không tràn ngang.
  const [a, b] = await tiles.evaluateAll((els) => els.map((el) => el.getBoundingClientRect()));
  expect(b!.left).toBeGreaterThan(a!.left);
  expect(Math.abs(b!.top - a!.top)).toBeLessThan(2);
  expect(await scroller.evaluate((el) => el.scrollWidth > el.clientWidth)).toBe(true);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  for (const w of await nodes.evaluateAll((els) => els.map((el) => el.getBoundingClientRect().width))) expect(w).toBeGreaterThanOrEqual(44);
  await nodes.nth(0).click();
  await expect(student.getByRole('region', { name: 'Bài đang chọn' }).getByRole('link')).toBeVisible();
  await student.screenshot({ path: process.env.E2E_SHOT ? `${process.env.E2E_SHOT}-h-${test.info().project.name}.png` : test.info().outputPath('trail-h.png') });
});

test('chấm sát nhau: cả bản đồ dùng nút tròn, tên bài chỉ ở bài đang học', async ({ page, browser }) => {
  const { center, student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'jungle', 5);
  await skipIntro(student);
  attachPublishedWorld(center.slug, courseId, 'jungle', 'Rừng dày chấm', {
    kind: 'trail',
    // Chấm đặt theo ảnh `robot/tile` cũ: mẫu nay dùng ảnh mới, nhưng thế giới trung tâm đã chép từ trước vẫn phải mở được.
    tile: { art: { moov: 'robot/tile' }, ratio: [1024, 1184], sky: '#83bbe6', pins: Array.from({ length: 10 }, (_, i) => [i % 2 ? 480 : 560, 50 + i * 100]) },
  });
  const origin = new URL(page.url()).origin;
  const headers = { Origin: origin };
  expect((await page.request.patch(`${origin}/api/admin/courses/${courseId}`, { headers, data: { title: 'Cambridge Movers 4' } })).ok()).toBeTruthy();
  expect((await page.request.post(`${origin}/api/admin/courses/${courseId}/publish`, { headers, data: {} })).ok()).toBeTruthy();

  await student.goto(`${home}/courses/${courseId}`);
  const path = student.getByRole('list', { name: 'Đường học' });
  await expect(path.locator('img')).toHaveAttribute('src', /robot\/tile/);
  await expect(student.locator('[data-nodes="round"]')).toBeVisible();
  const nodes = path.getByRole('button');
  await expect(nodes.nth(0)).toContainText('Colours');
  await expect(nodes.nth(2)).toHaveText('3');
  // Chạm được từng nút: hai nút liền nhau không đè lên tâm của nhau.
  await nodes.nth(1).click();
  await expect(student.getByRole('status')).toContainText('Xong bài 1 là mở nhé');
  if (process.env.E2E_SHOT) await student.screenshot({ path: `${process.env.E2E_SHOT}-dense-${test.info().project.name}.png` });
});
