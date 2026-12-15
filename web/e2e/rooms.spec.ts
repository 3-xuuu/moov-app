import { existsSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test } from '@playwright/test';
import { attachPublishedWorld, resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';
import { chunk, placeLessons, roomIndexFor } from '../src/features/student/ui/map/rooms/layout';
import { SCENES } from '../src/features/student/ui/map/rooms/scenes';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

// ── Thuần: xếp chặng vào phòng ───────────────────────────────────────────────

test('chặng đầu ở cổng, chặng cuối ở đích, ít chặng thì dàn đều, nhiều chặng thì lặp các phòng giữa', () => {
  // 8 phòng.
  expect([0, 1, 2].map((m) => roomIndexFor(m, 3, 8))).toEqual([0, 4, 7]);
  expect(roomIndexFor(0, 1, 8)).toBe(0);
  expect([0, 1].map((m) => roomIndexFor(m, 2, 8))).toEqual([0, 7]);
  expect(Array.from({ length: 8 }, (_, m) => roomIndexFor(m, 8, 8))).toEqual([0, 1, 2, 3, 4, 5, 6, 7]);
  // 10 chặng, 8 phòng: đầu 0, cuối 7, các chặng giữa lặp phòng 1..6.
  const many = Array.from({ length: 10 }, (_, m) => roomIndexFor(m, 10, 8));
  expect(many[0]).toBe(0);
  expect(many[9]).toBe(7);
  expect(many.slice(1, 9)).toEqual([1, 2, 3, 4, 5, 6, 1, 2]);
});

test('chặng hơn 6 bài thì nối thêm đoạn; chỉ đoạn cuối có rương, chỉ phòng cuối là đích', () => {
  expect(chunk([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13], 6).map((part) => part.length)).toEqual([6, 6, 1]);
  const lesson = (n: number, moduleIndex: number) => ({ lesson: { id: `l${n}` }, module: { id: `m${moduleIndex}` }, moduleIndex, number: n }) as never;
  const modules = [[1, 2, 3, 4, 5, 6, 7].map((n) => lesson(n, 0)), [8, 9].map((n) => lesson(n, 1))];
  const placements = placeLessons(modules, Array(8).fill(6));
  expect(placements.map((p) => [p.roomIndex, p.segment, p.lessons.length, p.endOfModule, p.finale])).toEqual([
    [0, 0, 6, false, false],
    [0, 1, 1, true, false],
    [7, 0, 2, true, true],
  ]);
});

test('gói cảnh của cả tám thế giới: tám phòng, mỗi phòng một món sưu tầm khác nhau, ảnh có thật và đủ chỗ cho sáu bài', () => {
  const worlds = Object.keys(SCENES);
  expect(worlds.sort()).toEqual(['castle', 'ice', 'jungle', 'ocean', 'pyramid', 'robot', 'sky', 'space']);
  const ids = new Set<string>();
  for (const [world, scene] of Object.entries(SCENES)) {
    const rooms = scene?.rooms ?? [];
    expect(rooms, world).toHaveLength(8);
    const items = rooms.flatMap((room) => room.objects.flatMap((object) => (object.collectible ? [object.collectible] : [])));
    expect(new Set(items).size, world).toBe(8);
    for (const room of rooms) {
      expect(ids.has(room.id), `${room.id} trùng`).toBe(false);
      ids.add(room.id);
      expect(room.slots.length).toBeGreaterThanOrEqual(6);
      expect(room.objects.filter((object) => object.collectible)).toHaveLength(1);
      // Đồ vật giấu món không đè lên nút bài (tròn, đường kính 64) hay rương, ở cả đoạn thường và đoạn lật gương.
      for (const object of room.objects.filter((candidate) => candidate.collectible)) {
        for (const flip of [false, true]) {
          const cx = (flip ? 360 - object.x - object.w : object.x) + object.w / 2;
          const cy = object.y + object.w / 2;
          for (const [sx, sy] of [...room.slots, room.chest]) {
            const x = flip ? 360 - sx : sx;
            expect(Math.hypot(cx - x, cy - sy), `${room.id}: món sưu tầm sát nút bài/rương (${flip ? 'lật' : 'thường'})`).toBeGreaterThanOrEqual(32 + object.w / 2 + 8);
          }
        }
      }
      // Mỗi phòng có ảnh nền thật ở cả hai cỡ (thiếu file là phòng trống).
      for (const file of [room.art?.src, room.art?.srcSm]) {
        expect(file, `${room.id} thiếu art`).toBeTruthy();
        expect(existsSync(join(__dirname, '../public', file!)), `${file} không có file`).toBe(true);
      }
    }
  }
});

// ── Trình duyệt, điện thoại: bản đồ phòng ───────────────────────────────────

// Bản đồ phòng của thế giới gốc đã được đường mòn thay (Nhóm 13, T5); bản đồ phòng còn ở thế giới riêng (world-editor.spec).
test.fixme('bản đồ phòng của Lâu Đài: phòng đầu mở, phòng chặng sau phủ sương, chạm đồ vật tìm món sưu tầm, album ở Hồ sơ', async ({ page, browser, isMobile }) => {
  test.skip(!isMobile, 'Bản đồ phòng chỉ có ở điện thoại và tablet dọc (máy tính dùng WorldStage)');
  const { student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'castle', 1);

  // Đo ảnh tải khi mở bản đồ: các phòng ở xa chưa tải ảnh nền, nên tổng nhẹ.
  const imageBytes: number[] = [];
  student.on('response', async (response) => {
    if (response.request().resourceType() === 'image' && response.status() === 200) {
      const length = Number(response.headers()['content-length'] ?? 0);
      if (length) imageBytes.push(length);
    }
  });
  await student.goto(`${home}/courses/${courseId}`);
  const path = student.getByRole('list', { name: 'Đường học' });
  const gate = path.getByRole('listitem', { name: 'Cổng lâu đài' });
  const throne = path.getByRole('listitem', { name: 'Phòng ngai vàng' });
  await expect(gate).toBeVisible();
  await expect(throne).toBeAttached();

  // Phòng chặng sau (chưa tới) phủ sương và khoá; phòng đầu không.
  await expect(throne.locator('.rooms-fog')).toHaveCSS('opacity', '1');
  await expect(gate.locator('.rooms-fog')).toHaveCSS('opacity', '0');
  await expect(throne.getByText('Phòng này chưa mở')).toBeAttached();
  expect(await throne.locator('[inert]').count()).toBeGreaterThan(0);
  // Bài đang học ở phòng đầu, nhân vật đứng ở đó.
  await expect(gate.getByRole('button', { name: /Bài 1: Colours.*đang học/ })).toBeVisible();
  await expect(gate.locator('img.rooms-walker, img[data-walking]')).toHaveCount(1);
  expect(imageBytes.reduce((sum, bytes) => sum + bytes, 0)).toBeLessThan(1_200_000);

  // Chạm đồ vật giấu món: tìm thấy lần đầu có thông báo; chạm lại không báo nữa.
  const object = gate.getByRole('button', { name: 'Đồ vật trong phòng, có thể giấu món sưu tầm' });
  await object.click({ force: true });
  await expect(student.getByRole('status').filter({ hasText: 'Em tìm thấy Vương miện!' })).toBeVisible();
  await expect(student.getByRole('status')).toHaveCount(0, { timeout: 8_000 });
  await object.click({ force: true });
  await student.waitForTimeout(600);
  await expect(student.getByRole('status')).toHaveCount(0);

  // Album ở Hồ sơ.
  await student.goto(`${home}/profile`);
  const album = student.getByRole('region', { name: 'Đồ sưu tầm' });
  await expect(album.getByText('Vương miện')).toBeVisible();
  await expect(album.getByText('1/8 món')).toBeVisible();
});

// Bản đồ phòng của thế giới gốc đã được đường mòn thay (Nhóm 13, T5); bản đồ phòng còn ở thế giới riêng (world-editor.spec).
test.fixme('giảm chuyển động: đồ vật đứng yên, sương không mờ dần', async ({ page, browser, isMobile }) => {
  test.skip(!isMobile, 'Bản đồ phòng chỉ có ở điện thoại');
  const { student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'castle', 0);
  await student.emulateMedia({ reducedMotion: 'reduce' });
  await student.goto(`${home}/courses/${courseId}`);
  const gate = student.getByRole('list', { name: 'Đường học' }).getByRole('listitem', { name: 'Cổng lâu đài' });
  await expect(gate).toBeVisible();
  const animation = await gate.locator('[class*="rooms-"]').first().evaluate((el) => getComputedStyle(el).animationName);
  expect(animation).toBe('none');
});

// Bản đồ phòng của thế giới gốc đã được đường mòn thay (Nhóm 13, T5); bản đồ phòng còn ở thế giới riêng (world-editor.spec).
test.fixme('thế giới khác Lâu Đài cũng dùng bản đồ phòng của chính nó', async ({ page, browser, isMobile }) => {
  test.skip(!isMobile, 'Bản đồ phòng chỉ có ở điện thoại');
  const { student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'jungle', 0);
  await student.goto(`${home}/courses/${courseId}`);
  const path = student.getByRole('list', { name: 'Đường học' });
  await expect(path.getByRole('listitem', { name: 'Bìa rừng' })).toBeVisible();
  await expect(path.getByRole('listitem', { name: 'Cổng lâu đài' })).toHaveCount(0);
});

test('thế giới riêng của trung tâm dùng bản đồ phòng ở mọi khổ màn hình, tên phòng và số chỗ theo cảnh của trung tâm', async ({ page, browser }) => {
  // 2 chặng: chặng đầu vào phòng 1 (2 chỗ, tên riêng), chặng cuối vào phòng 2 (3 chỗ, không tên nên gọi theo số).
  const { center, student, home, courseId } = await studentWithCourse(page, browser, 1, false, false, false, false, false, false, false, 'castle', 1);
  const room = (id: string, art: string, slots: number[][], name?: string) => ({
    id,
    ...(name ? { name } : {}),
    art: { moov: art },
    sky: ['#9fd8ff', '#e6f4ff', '#9bd27a'],
    objects: [{ id: 'hinh-dan', art: { moov: 'icon-star' }, x: 40, y: 120, w: 48, motion: 'none' }],
    slots,
    chest: [180, 90],
  });
  attachPublishedWorld(center.slug, courseId, 'castle', 'Lâu đài của lớp', {
    rooms: [room('p1', 'castle/gate', [[96, 462], [250, 400]], 'Phòng Sao'), room('p2', 'castle/courtyard', [[96, 462], [250, 400], [120, 330]])],
  });
  // Xuất bản lại khoá để snapshot ghi `customWorldId` (sửa tên để có thay đổi chưa xuất bản).
  const origin = new URL(page.url()).origin;
  const headers = { Origin: origin };
  expect((await page.request.patch(`${origin}/api/admin/courses/${courseId}`, { headers, data: { title: 'Cambridge Movers 2' } })).ok()).toBeTruthy();
  expect((await page.request.post(`${origin}/api/admin/courses/${courseId}/publish`, { headers, data: {} })).ok()).toBeTruthy();

  await student.goto(`${home}/courses/${courseId}`);
  const path = student.getByRole('list', { name: 'Đường học' });
  await expect(path.getByRole('listitem', { name: 'Phòng Sao' })).toBeVisible();
  await expect(path.getByRole('listitem', { name: 'Phòng 2' })).toBeAttached();
  await expect(path.getByRole('listitem', { name: 'Cổng lâu đài' })).toHaveCount(0);
  await expect(path.locator('li[id^="room-"]')).toHaveCount(2);
  // Hình dán của trung tâm hiện cả khi phòng có ảnh nền (mẫu Moov chỉ hiện đồ giấu món sưu tầm).
  await expect(path.getByRole('listitem', { name: 'Phòng Sao' }).locator('img[src="/site/icon-star.webp"]')).toHaveCount(1);
  await student.screenshot({ path: process.env.E2E_SHOT ? `${process.env.E2E_SHOT}-${test.info().project.name}.png` : test.info().outputPath('custom-world.png') });
});
