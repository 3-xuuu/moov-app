import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { jrProject } from './jr';
import { showBrief } from './helpers';
import { skipIntro, studentWithCourse } from './studentFlow';

/**
 * Sân khấu Bé trên máy tính bảng (gốc lỗi 15/12: iPad mini dọc 744 px bị coi là điện thoại, trình soạn ẩn, em chưa lưu thì
 * thấy sân khấu trống kèm chữ "Điện thoại chỉ chơi xem"; sau đo khung 4:3 rộng 528 px dùng được nên tablet dọc/ngang đều vào
 * thẳng trình soạn). Ba khổ ở `playwright.config.ts`; chạy: `npx playwright test e2e/jr-tablet.spec.ts`.
 * iPad Safari thật chưa kiểm được (không có máy): ở đây là Chromium với khổ và `screen` của iPad.
 */
test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const { version } = JSON.parse(readFileSync(join(__dirname, '..', 'jr.lock.json'), 'utf8')) as { version: string };

async function setup(page: Page, browser: Parameters<typeof studentWithCourse>[1], seed: boolean) {
  const made = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, false, null, 0, false, false, true);
  const origin = new URL(page.url()).origin;
  const course = await (await page.request.get(`${origin}/api/admin/courses/${made.courseId}`)).json();
  const activityId = course.modules[0].lessons[0].activities[0].id as string;
  if (seed) {
    const homeOrigin = new URL(made.home).origin;
    const put = await made.student.request.put(`${homeOrigin}/api/student/courses/${made.courseId}/activities/${activityId}/jr/project`, {
      headers: { Origin: homeOrigin, 'Content-Type': 'application/octet-stream', 'X-Project-Version': '0' },
      data: jrProject(),
    });
    expect(put.ok(), `${put.status()} ${await put.text()}`).toBeTruthy();
  }
  return made;
}

async function openJr(student: Page, home: string) {
  await skipIntro(student);
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: /Bắt đầu học|Học tiếp/ }).first().click();
  await showBrief(student, 'Em cần làm được');
  await expect(student.getByText('Đang mở Sân khấu Bé…')).toBeHidden({ timeout: 90_000 });
}

const noOverflow = (student: Page) => student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth);

test('tablet dọc và ngang đều vào thẳng trình soạn, không còn sân khấu trống hay lời nhắn xoay ngang', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { student, home } = await setup(page, browser, false);
  await openJr(student, home);
  await expect(student.getByText('Điện thoại chỉ chơi xem', { exact: false })).toHaveCount(0);
  await expect(student.getByText('Xoay ngang máy', { exact: false })).toHaveCount(0);
  await expect(student.getByText('chưa có dự án để chơi', { exact: false })).toHaveCount(0);
  await expect(student.getByRole('button', { name: 'Lưu', exact: true })).toBeVisible();
  expect(student.frames().some((f) => f.url().includes(`/jr/${version}/editor.html`))).toBe(true);
  expect(await noOverflow(student)).toBe(true);
});

test('tablet dọc: có dự án đã lưu thì vào trình soạn, không có thẻ rỗng', async ({ page, browser }, testInfo) => {
  test.skip(testInfo.project.name === 'tablet-landscape', 'Chỉ khổ dọc');
  test.setTimeout(150_000);
  const { student, home } = await setup(page, browser, true);
  await openJr(student, home);
  await expect(student.getByText('Xoay ngang máy', { exact: false })).toHaveCount(0);
  await expect(student.getByText('chưa có dự án để chơi', { exact: false })).toHaveCount(0);
  expect(student.frames().some((f) => f.url().includes(`/jr/${version}/editor.html`))).toBe(true);
  expect(await noOverflow(student)).toBe(true);
});
