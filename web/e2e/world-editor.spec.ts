import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, solidPng } from './helpers';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

type Scene = { rooms: { name?: string; art: { moov?: string; asset?: string }; slots: number[][]; objects: { art: { asset?: string; moov?: string } }[] }[] };
type Detail = { id: string; draftVersion: number; publishedVersion: number; scene: Scene };

const getWorld = async (page: Page, id: string): Promise<Detail> => {
  const origin = new URL(page.url()).origin;
  const res = await page.request.get(`${origin}/api/admin/worlds/${id}`);
  expect(res.ok()).toBeTruthy();
  return res.json();
};

const worldId = (page: Page) => /\/admin\/worlds\/([0-9a-f-]{36})/.exec(page.url())![1];

test('trung tâm tạo thế giới từ mẫu, kéo bài, đổi ảnh phòng, thêm hình dán, xuất bản, gắn vào khoá và học sinh thấy', async ({ page, browser }) => {
  const { center, student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'castle', 1);

  // Tạo từ mẫu Lâu Đài.
  await page.goto(adminUrl(center.slug, '/worlds'));
  await page.getByRole('button', { name: 'Tạo thế giới' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Tên thế giới').fill('Lâu đài của lớp');
  await dialog.getByText('Lâu Đài Cổ Tích').click();
  // Lâu Đài đã có mẫu đường mòn (mặc định): test này kiểm bản đồ kiểu phòng nên chọn lại kiểu Phòng.
  await dialog.getByText('Phòng', { exact: true }).click();
  await dialog.getByRole('button', { name: 'Tạo và mở trình soạn' }).click();
  await expect(page).toHaveURL(/\/admin\/worlds\/[0-9a-f-]{36}$/);
  const id = worldId(page);
  // Điện thoại: danh sách phòng thu gọn sau một nút.
  const roomsToggle = page.getByRole('button', { name: /^Các phòng:/ });
  if (await roomsToggle.isVisible()) await roomsToggle.click();
  await expect(page.getByRole('navigation', { name: 'Các phòng' }).getByRole('listitem')).toHaveCount(8);
  if (await roomsToggle.isVisible()) await roomsToggle.click();
  // Không tràn ngang ở điện thoại.
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  // Đặt tên phòng đầu.
  await page.getByLabel('Tên phòng').fill('Phòng Cổng');
  await expect(page.getByText('Đã lưu nháp')).toBeVisible();

  // Kéo chỗ đặt bài 1 bằng chuột; phím mũi tên dịch thêm 10 điểm.
  const canvas = page.getByTestId('room-canvas');
  const slot = canvas.getByRole('button', { name: 'Bài 1', exact: true });
  const before = (await getWorld(page, id)).scene.rooms[0].slots[0];
  // Nút bài 1 nằm gần đáy phòng: cuộn tới nó, nếu không chuột bấm ra ngoài khung nhìn.
  await slot.scrollIntoViewIfNeeded();
  const box = (await slot.boundingBox())!;
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width / 2 + 40, box.y + box.height / 2 - 30, { steps: 6 });
  await page.mouse.up();
  // Tự lưu chờ 0,9 giây sau lần sửa cuối: chờ bản lưu mới thay vì đọc ngay.
  await expect.poll(async () => {
    const [x, y] = (await getWorld(page, id)).scene.rooms[0].slots[0];
    return Math.abs(x - before[0]) + Math.abs(y - before[1]);
  }).toBeGreaterThan(20);
  await expect(page.getByText('Đã lưu nháp')).toBeVisible();
  const dragged = (await getWorld(page, id)).scene.rooms[0].slots[0];
  await slot.focus();
  await page.keyboard.press('Shift+ArrowRight');
  await expect.poll(async () => (await getWorld(page, id)).scene.rooms[0].slots[0][0]).toBe(dragged[0] + 10);

  // Ảnh phòng tải lên (ảnh 720×1080 nền đỏ) rồi chọn.
  await page.getByRole('button', { name: 'Đổi ảnh phòng' }).click();
  await page.locator('input[type=file]').setInputFiles({ name: 'phong.png', mimeType: 'image/png', buffer: solidPng(720, 1080, [200, 60, 60]) });
  await expect.poll(async () => (await getWorld(page, id)).scene.rooms[0].art.asset).toBeTruthy();

  // Hình dán tải lên thành đồ vật mới và hiện bảng thuộc tính.
  await page.getByRole('button', { name: 'Thêm đồ vật' }).click();
  await page.locator('input[type=file]').setInputFiles({ name: 'dan.png', mimeType: 'image/png', buffer: solidPng(120, 120, [60, 60, 200]) });
  await expect(page.getByRole('region', { name: /^Đồ vật \d+$/ })).toBeVisible();
  await page.getByLabel('Chuyển động').selectOption('hop');
  await expect(page.getByText('Đã lưu nháp')).toBeVisible();
  const saved = await getWorld(page, id);
  expect(saved.scene.rooms[0].objects.at(-1)?.art.asset).toBeTruthy();

  if (process.env.E2E_SHOT) await page.screenshot({ path: `${process.env.E2E_SHOT}-editor-${test.info().project.name}.png`, fullPage: true });

  // Xem trước bỏ hết tay nắm.
  await page.getByRole('button', { name: 'Xem trước' }).click();
  await expect(canvas.getByRole('button', { name: 'Bài 1', exact: true })).toBeDisabled();
  await page.getByRole('button', { name: 'Quay lại soạn' }).click();

  // Xuất bản.
  await page.getByRole('button', { name: 'Xuất bản thế giới' }).click();
  await expect(page.getByText(/Đã xuất bản\. Học sinh sẽ thấy/)).toBeVisible();
  expect((await getWorld(page, id)).publishedVersion).toBeGreaterThan(0);

  // Gắn vào khoá ở Studio (chọn là lưu), rồi xuất bản lại khoá.
  await page.goto(adminUrl(center.slug, `/courses/${courseId}`));
  const picker = page.getByRole('combobox', { name: 'Thế giới của trung tâm' });
  await expect(picker.getByRole('option', { name: 'Lâu đài của lớp' })).toBeAttached();
  await picker.selectOption({ label: 'Lâu đài của lớp' });
  await expect(picker).toHaveValue(id);
  const origin = new URL(page.url()).origin;
  expect((await page.request.post(`${origin}/api/admin/courses/${courseId}/publish`, { headers: { Origin: origin }, data: {} })).ok()).toBeTruthy();

  await student.goto(`${home}/courses/${courseId}`);
  const path = student.getByRole('list', { name: 'Đường học' });
  await expect(path.getByRole('listitem', { name: 'Phòng Cổng' })).toBeVisible();
  if (process.env.E2E_SHOT) await student.screenshot({ path: `${process.env.E2E_SHOT}-student-${test.info().project.name}.png` });

  // Đang gắn vào khoá thì không lưu trữ được.
  await page.goto(adminUrl(center.slug, '/worlds'));
  await page.getByRole('button', { name: 'Lưu trữ' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Lưu trữ' }).click();
  await expect(page.getByRole('dialog').getByRole('alert')).toContainText('Còn khoá học đang dùng');
});

test('cảnh sai không được lưu và hiện lý do; sửa ở nơi khác thì báo xung đột và tải được bản mới', async ({ page, browser }) => {
  const { center } = await studentWithCourse(page, browser, 1);
  const origin = new URL(page.url()).origin;
  const headers = { Origin: origin };
  const created = await (await page.request.post(`${origin}/api/admin/worlds`, { headers, data: { baseWorld: 'castle', name: 'Thử lỗi' } })).json();
  await page.goto(adminUrl(center.slug, `/worlds/${created.id}`));

  const roomName = page.getByLabel('Tên phòng');
  await roomName.fill('xem abc.com');
  await expect(page.getByText('Chưa lưu được vì:')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Xuất bản thế giới' })).toBeDisabled();
  expect((await getWorld(page, created.id)).scene.rooms[0].name).toBeUndefined();

  await roomName.fill('Phòng đẹp');
  await expect(page.getByText('Chưa lưu được vì:')).toHaveCount(0);
  await expect(page.getByText('Đã lưu nháp')).toBeVisible();

  // Nơi khác (tab khác) sửa trước: lần lưu kế tiếp của tab này bị từ chối, không ghi đè.
  const current = await getWorld(page, created.id);
  const other = structuredClone(current.scene);
  other.rooms[0].name = 'Tên từ nơi khác';
  expect((await page.request.put(`${origin}/api/admin/worlds/${created.id}/draft`, { headers, data: { version: current.draftVersion, scene: other } })).ok()).toBeTruthy();
  await roomName.fill('Tên của tôi');
  await expect(page.getByText(/vừa được sửa ở nơi khác/).first()).toBeVisible();
  expect((await getWorld(page, created.id)).scene.rooms[0].name).toBe('Tên từ nơi khác');
  await page.getByRole('button', { name: 'Tải bản mới' }).click();
  await expect(page.getByLabel('Tên phòng')).toHaveValue('Tên từ nơi khác');
});
