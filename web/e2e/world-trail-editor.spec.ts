import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, solidPng } from './helpers';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

type Detail = { id: string; publishedVersion: number; scene: { kind: string; tile: { art: { moov?: string; asset?: string }; ratio: number[]; pins: number[][] } } };
const worldId = (page: Page) => /\/admin\/worlds\/([0-9a-f-]{36})/.exec(page.url())![1];
const getWorld = async (page: Page, id: string): Promise<Detail> => {
  const res = await page.request.get(`${new URL(page.url()).origin}/api/admin/worlds/${id}`);
  expect(res.ok()).toBeTruthy();
  return res.json();
};

test('tạo bản đồ đường mòn từ mẫu Kim Tự Tháp, kéo chấm, thêm bớt chấm, đổi ảnh tải lên, xem chỗ nối, xuất bản', async ({ page, browser }) => {
  const { center } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'pyramid', 1);
  await page.goto(adminUrl(center.slug, '/worlds'));
  await page.getByRole('button', { name: 'Tạo thế giới' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Tên thế giới').fill('Đường mòn của lớp');
  await dialog.getByText('Kim Tự Tháp Số').click();
  // Mặc định là đường mòn khi thế giới có mẫu.
  await expect(dialog.getByRole('radio', { name: 'Đường mòn (mặc định)' })).toBeChecked();
  await dialog.getByRole('button', { name: 'Tạo và mở trình soạn' }).click();
  await expect(page).toHaveURL(/\/admin\/worlds\/[0-9a-f-]{36}$/);
  const id = worldId(page);
  expect((await getWorld(page, id)).scene.kind).toBe('trail');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  const canvas = page.getByTestId('trail-canvas');
  const pin2 = canvas.getByRole('button', { name: 'Chấm 2', exact: true });
  await expect(pin2).toBeVisible();
  const before = (await getWorld(page, id)).scene.tile.pins[1];
  // Bàn phím: mũi tên phải dịch 1% (10 đơn vị), Shift dịch 5%.
  await pin2.focus();
  await page.keyboard.press('ArrowRight');
  await page.keyboard.press('Shift+ArrowDown');
  await expect.poll(async () => (await getWorld(page, id)).scene.tile.pins[1]).toEqual([before[0] + 10, before[1] + 50]);
  // Chuột: kéo chấm 2 sang trái.
  const box = (await pin2.boundingBox())!;
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width / 2 - 40, box.y + box.height / 2, { steps: 5 });
  await page.mouse.up();
  await expect.poll(async () => (await getWorld(page, id)).scene.tile.pins[1][0]).toBeLessThan(before[0] + 10 - 20);

  // Thêm và bớt chấm.
  await page.getByRole('button', { name: 'Thêm chấm' }).click();
  await expect.poll(async () => (await getWorld(page, id)).scene.tile.pins.length).toBe(5);
  await page.getByRole('button', { name: 'Bớt chấm' }).click();
  await expect.poll(async () => (await getWorld(page, id)).scene.tile.pins.length).toBe(4);
  await page.getByRole('button', { name: 'Rải đều theo chiều dọc' }).click();
  await expect.poll(async () => (await getWorld(page, id)).scene.tile.pins.map((p) => p[1])).toEqual([125, 375, 625, 875]);

  // Xem chỗ nối: hai ảnh xếp chồng.
  await page.getByRole('button', { name: 'Xem chỗ nối' }).click();
  await expect(page.getByTestId('trail-seam').locator('img')).toHaveCount(2);
  await page.getByRole('button', { name: 'Về chế độ sửa chấm' }).click();

  // Ảnh tải lên (1024x1280): api cắt dải nối và lấy tỉ lệ thật.
  await page.getByTestId('trail-upload').setInputFiles({ name: 'tile.png', mimeType: 'image/png', buffer: solidPng(1024, 1280, [200, 160, 90]) });
  await expect.poll(async () => (await getWorld(page, id)).scene.tile.art.asset ?? '').toMatch(/^[0-9a-f-]{36}$/);
  const uploaded = await getWorld(page, id);
  expect(uploaded.scene.tile.ratio[0]).toBe(1024);
  expect(uploaded.scene.tile.ratio[1]).toBeLessThan(1280);

  // Xuất bản.
  await page.getByRole('button', { name: 'Xuất bản thế giới' }).click();
  await expect(page.getByText(/đã xuất bản/i).first()).toBeVisible();
  await expect.poll(async () => (await getWorld(page, id)).publishedVersion).toBeGreaterThan(0);

  // Danh sách hiện số chấm.
  await page.goto(adminUrl(center.slug, '/worlds'));
  await expect(page.getByText('4 chấm bài')).toBeVisible();
});

test('tạo bản đồ đi ngang từ mẫu Kim Tự Tháp: lưu hướng ngang, xem chỗ nối cạnh nhau, tải ảnh ngang lên', async ({ page, browser }) => {
  const { center } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'pyramid', 1);
  await page.goto(adminUrl(center.slug, '/worlds'));
  await page.getByRole('button', { name: 'Tạo thế giới' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Tên thế giới').fill('Đường ngang');
  await dialog.getByText('Kim Tự Tháp Số').click();
  await expect(dialog.getByRole('radio', { name: 'Dọc (từ trên xuống)' })).toBeChecked();
  await dialog.getByText('Ngang (từ trái sang phải)').click();
  await dialog.getByRole('button', { name: 'Tạo và mở trình soạn' }).click();
  await expect(page).toHaveURL(/\/admin\/worlds\/[0-9a-f-]{36}$/);
  const id = worldId(page);
  const world = (await getWorld(page, id)).scene.tile as unknown as { dir: string; art: { moov: string }; ratio: number[] };
  expect(world.dir).toBe('h');
  expect(world.art.moov).toBe('pyramid/tile-h');
  expect(world.ratio).toEqual([1184, 1024]);

  // Chỉ hiện ảnh mẫu ngang; xem chỗ nối: hai ảnh cạnh nhau.
  await page.getByRole('button', { name: /chỗ nối/i }).first().click();
  const seam = page.getByTestId('trail-seam');
  const [a, b] = await seam.locator('img').evaluateAll((els) => els.map((el) => el.getBoundingClientRect()));
  expect(b!.left).toBeGreaterThan(a!.left);
  expect(Math.abs(b!.top - a!.top)).toBeLessThan(2);

  // Tải ảnh ngang lên: api xoay, nối, cắt dải bên phải.
  await page.locator('input[type=file]').setInputFiles({ name: 'ngang.png', mimeType: 'image/png', buffer: solidPng(1280, 1024, [200, 150, 60]) });
  await expect.poll(async () => 'asset' in (await getWorld(page, id)).scene.tile.art).toBe(true);
  expect((await getWorld(page, id)).scene.tile.ratio).toEqual([1184, 1024]);
});
