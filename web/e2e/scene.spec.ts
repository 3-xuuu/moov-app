import { existsSync, statSync } from 'node:fs';
import { expect, test } from '@playwright/test';
import { parseScene, sceneToShow } from '../src/features/student/ui/scene/choice';
import { WORLDS } from '../src/shared/worlds';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('parseScene, sceneToShow: giá trị lạ là chưa chọn; tiết kiệm dữ liệu chỉ tắt nền khi em chưa chọn gì', () => {
  for (const good of ['plain', 'course', 'ocean']) expect(parseScene(good)).toBe(good);
  for (const bad of [null, undefined, '', 'volcano', '../x']) expect(parseScene(bad)).toBeNull();
  expect(sceneToShow(null, 'ice', false)).toBe('ice');
  expect(sceneToShow(null, 'ice', true)).toBeNull();
  expect(sceneToShow('course', 'ice', true)).toBe('ice');
  expect(sceneToShow('course', null, false)).toBeNull();
  expect(sceneToShow('ocean', 'ice', true)).toBe('ocean');
  expect(sceneToShow('plain', 'ice', false)).toBeNull();
});

test('đủ ảnh nền cho 8 thế giới, nhẹ', () => {
  for (const { slug } of WORLDS) {
    for (const [file, max] of [[`${slug}.webp`, 200_000], [`${slug}-sm.webp`, 70_000]] as const) {
      const path = `public/site/scene/${file}`;
      expect(existsSync(path), path).toBe(true);
      expect(statSync(path).size, path).toBeLessThan(max);
    }
  }
});

test('nền cảnh khi làm bài: mặc định theo khoá, em đổi được, tải lại vẫn còn, nền trơn thì không có ảnh', async ({ page, browser }) => {
  const { student, home } = await studentWithCourse(page, browser, 2);
  await skipIntro(student);
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  const answer = student.getByRole('radio', { name: 'Blue' });
  await expect(answer).toBeVisible();
  const scene = student.locator('img[data-scene]');
  const world = await scene.getAttribute('data-scene');
  expect(WORLDS.map((entry) => entry.slug)).toContain(world);
  await expect.poll(() => scene.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);
  // Nền không được nhận chạm và không làm trang tràn ngang.
  await expect(scene).toHaveCSS('pointer-events', 'none');
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  const other = world === 'ocean' ? { slug: 'castle', name: 'Lâu Đài' } : { slug: 'ocean', name: 'Đại Dương' };
  const open = student.getByRole('button', { name: 'Chọn hình nền' });
  const dialog = student.getByRole('dialog', { name: 'Hình nền khi làm bài' });
  await open.click();
  await expect(dialog.getByRole('button', { name: 'Theo khoá học' })).toHaveAttribute('aria-pressed', 'true');
  await dialog.getByRole('button', { name: new RegExp(other.name, 'i') }).click();
  await expect(scene).toHaveAttribute('data-scene', other.slug);
  await student.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
  await expect(open).toBeFocused();
  await student.screenshot({ path: process.env.E2E_SHOT ? `${process.env.E2E_SHOT}-lesson-${test.info().project.name}.png` : test.info().outputPath('scene.png') });

  await student.reload();
  await expect(answer).toBeVisible();
  await expect(scene).toHaveAttribute('data-scene', other.slug);

  await open.click();
  await dialog.getByRole('button', { name: 'Nền trơn' }).click();
  await expect(scene).toHaveCount(0);
  await student.screenshot({ path: process.env.E2E_SHOT ? `${process.env.E2E_SHOT}-pick-${test.info().project.name}.png` : test.info().outputPath('pick.png') });
  await dialog.getByRole('button', { name: 'Đóng' }).click();
  await student.context().close();
});
