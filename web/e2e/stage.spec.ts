import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { stageProject } from './sb3';
import { showBrief } from './helpers';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const { version } = JSON.parse(readFileSync(join(__dirname, '..', 'stage.lock.json'), 'utf8')) as { version: string };

/** Ghi mọi request của trang (kể cả của iframe) và lỗi CSP trong console; trình soạn không được gọi ra ngoài origin của app. */
function watch(student: Page, home: string) {
  const offOrigin: string[] = [];
  const csp: string[] = [];
  const origin = new URL(home).origin;
  student.on('request', (request) => {
    const url = request.url();
    if (url.startsWith('data:') || url.startsWith('blob:') || url.startsWith(origin)) return;
    offOrigin.push(url);
  });
  student.on('console', (message) => {
    if (/content security policy|refused to (load|connect|execute)/i.test(message.text())) csp.push(message.text());
  });
  return { offOrigin, csp };
}

async function setup(page: Page, browser: Parameters<typeof studentWithCourse>[1], seed: boolean) {
  const made = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, false, null, 0, false, true);
  const origin = new URL(page.url()).origin;
  const course = await (await page.request.get(`${origin}/api/admin/courses/${made.courseId}`)).json();
  const activityId = course.modules[0].lessons[0].activities[0].id as string;
  if (seed) {
    // Em đã có một dự án đã lưu (đúng rubric): đưa thẳng qua api như trình duyệt làm.
    const homeOrigin = new URL(made.home).origin;
    const put = await made.student.request.put(`${homeOrigin}/api/student/courses/${made.courseId}/activities/${activityId}/stage/project`, {
      headers: { Origin: homeOrigin, 'Content-Type': 'application/octet-stream', 'X-Project-Version': '0' },
      data: stageProject(),
    });
    expect(put.ok(), `${put.status()} ${await put.text()}`).toBeTruthy();
  }
  return { ...made, activityId };
}

async function openStage(student: Page, home: string) {
  await skipIntro(student);
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await showBrief(student, 'Em cần làm được');
  await expect(student.getByText('Đang mở sân khấu…')).toBeHidden({ timeout: 90_000 });
}

test('Sân khấu Khối: mở dự án đã lưu, lưu, nộp được điểm, tải lại còn nguyên, không gọi ra ngoài và không lỗi CSP (S2)', async ({ page, browser, isMobile }, testInfo) => {
  test.skip(isMobile, 'Điện thoại chỉ chạy xem: ca dưới kiểm riêng');
  test.setTimeout(150_000);
  const { student, home, activityId } = await setup(page, browser, true);
  const seen = watch(student, home);
  await openStage(student, home);

  // Rubric công khai: chưa nộp thì chưa có kết quả từng tiêu chí.
  await showBrief(student, 'Em cần làm được');
  const rubric = student.getByRole('region', { name: 'Em cần làm được' });
  await expect(rubric.getByText('Có nhân vật “Sprite1”')).toBeVisible();
  await expect(rubric.getByText('Khi bấm vào cờ xanh')).toBeVisible();
  await expect(student.frameLocator('iframe[title="Sân khấu khối"]').locator('body')).toBeAttached();
  await student.screenshot({ path: `${testInfo.outputPath('stage-edit')}.png` });

  // Sửa vị trí x của nhân vật ở bảng thông tin trong trình soạn: dự án đổi, app báo "Chưa lưu", Lưu tay thì PUT .sb3 thành công.
  const frame = student.frameLocator('iframe[title="Sân khấu khối"]');
  await frame.getByRole('spinbutton').first().fill('25');
  await frame.getByRole('spinbutton').first().press('Enter');
  await expect(student.getByText('Chưa lưu', { exact: true })).toBeVisible({ timeout: 10_000 });
  const saved = student.waitForResponse((res) => res.request().method() === 'PUT' && /\/stage\/project$/.test(res.url()) && res.ok());
  await student.getByRole('button', { name: 'Lưu', exact: true }).click();
  await saved;
  await expect(student.getByText('Đã lưu', { exact: true })).toBeVisible();

  // Nộp: server chấm trên file đã lưu; đủ rubric nên điểm tối đa, mọi tiêu chí đạt.
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
  await expect(rubric.locator('li').filter({ hasText: 'Có nhân vật “Sprite1”' }).getByText('Đạt')).toBeAttached();

  // Giáo viên (chỉ đọc) thấy bài làm của em và tải được đúng file .sb3 (zip).
  const adminOrigin = new URL(page.url()).origin;
  const list = await page.request.get(`${adminOrigin}/api/admin/stage-projects/${activityId}`);
  expect(list.ok()).toBeTruthy();
  const entries = (await list.json()) as { studentId: string; blocks: number; sprites: number }[];
  expect(entries).toHaveLength(1);
  expect(entries[0].blocks).toBe(2);
  const file = await page.request.get(`${adminOrigin}/api/admin/stage-projects/${activityId}/students/${entries[0].studentId}/project.sb3`);
  expect(file.ok()).toBeTruthy();
  expect((await file.body()).subarray(0, 2).toString()).toBe('PK');

  // Tải lại: dự án đã lưu vẫn mở, nộp được ngay (không phải sửa gì).
  await student.reload();
  await showBrief(student, 'Em cần làm được');
  await expect(student.getByText('Đang mở sân khấu…')).toBeHidden({ timeout: 90_000 });
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeEnabled();

  // Giấy phép (GPL-3.0): hộp thu gọn có toàn văn giấy phép (file tĩnh tải được) và link tới nguồn gốc đúng commit đã ghim.
  await student.getByText('Giấy phép và mã nguồn', { exact: true }).click();
  const licenseLink = student.getByRole('link', { name: 'Toàn văn giấy phép GPL-3.0' });
  await expect(licenseLink).toBeVisible();
  const licenseText = await student.request.get(new URL((await licenseLink.getAttribute('href')) ?? '', student.url()).href);
  expect(licenseText.ok()).toBeTruthy();
  expect(await licenseText.text()).toContain('GNU GENERAL PUBLIC LICENSE');
  const lock = JSON.parse(readFileSync(join(__dirname, '..', 'stage.lock.json'), 'utf8')) as { upstream: { commit: string }; source: { url: string | null } };
  await expect(student.getByRole('link', { name: /Mã nguồn gốc của TurboWarp/ })).toHaveAttribute('href', new RegExp(`/tree/${lock.upstream.commit}$`));
  // Link gói nguồn chỉ hiện khi lock đã có `source.url` (prod); ở dev thì không có link.
  const sourceLink = student.getByRole('link', { name: /Mã nguồn tương ứng/ });
  if (lock.source.url) await expect(sourceLink).toHaveAttribute('href', lock.source.url);
  else await expect(sourceLink).toHaveCount(0);

  expect(seen.offOrigin, `request ra ngoài origin: ${seen.offOrigin.join(', ')}`).toEqual([]);
  expect(seen.csp).toEqual([]);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('Sân khấu Khối: chưa có dự án thì mở sân khấu trống và chưa nộp được (S2)', async ({ page, browser, isMobile }) => {
  test.skip(isMobile, 'Máy tính');
  test.setTimeout(150_000);
  const { student, home } = await setup(page, browser, false);
  await openStage(student, home);
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeDisabled();
});

test('Sân khấu Khối: điện thoại chỉ chạy xem, không có nút lưu (S2)', async ({ page, browser, isMobile }) => {
  test.skip(!isMobile, 'Chỉ ở khổ điện thoại');
  test.setTimeout(150_000);
  const { student, home } = await setup(page, browser, true);
  const seen = watch(student, home);
  await openStage(student, home);
  await expect(student.getByText('Điện thoại chỉ chạy xem dự án.')).toBeVisible();
  await expect(student.getByRole('button', { name: 'Lưu', exact: true })).toHaveCount(0);
  // Sân khấu rộng cố định 480px: phải thu nhỏ cho vừa khung, không cắt mất phần bên phải.
  const stage = (await student.frameLocator('iframe[title="Sân khấu khối"]').locator('canvas').first().boundingBox())!;
  expect(stage.x).toBeGreaterThanOrEqual(0);
  expect(stage.x + stage.width).toBeLessThanOrEqual(student.viewportSize()!.width);
  expect(seen.offOrigin).toEqual([]);
  expect(seen.csp).toEqual([]);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('trình soạn /stage/ có CSP cách ly riêng, CORS mở cho origin mờ và cache lâu (S2)', async ({ request }) => {
  const response = await request.get(`/stage/${version}/moov.html`);
  expect(response.status()).toBe(200);
  const headers = response.headers();
  const csp = headers['content-security-policy'] ?? '';
  expect(csp).toContain('sandbox allow-scripts');
  expect(csp).toContain("default-src 'none'");
  expect(csp).toContain("'unsafe-eval'");
  expect(csp).toContain("frame-ancestors 'self'");
  expect(csp).not.toContain('allow-same-origin');
  expect(headers['access-control-allow-origin']).toBe('*');
  expect(headers['x-frame-options']).toBe('SAMEORIGIN');
});

test('Sân khấu Khối: lưu lỗi mạng thì giữ bản nháp trên máy, mở lại vẫn còn, lưu được khi mạng về (S4)', async ({ page, browser, isMobile }) => {
  test.skip(isMobile, 'Máy tính');
  test.setTimeout(240_000);
  const { student, home } = await setup(page, browser, true);
  await openStage(student, home);
  const frame = student.frameLocator('iframe[title="Sân khấu khối"]');

  // Mất đường tới máy chủ lúc lưu (không phải 4xx): trạng thái "mất mạng" và bản nháp nằm trên máy.
  let blocked = true;
  await student.route('**/stage/project', (route) => (blocked && route.request().method() === 'PUT' ? route.abort('connectionfailed') : route.continue()));
  await frame.getByRole('spinbutton').first().fill('30');
  await frame.getByRole('spinbutton').first().press('Enter');
  await expect(student.getByText('Chưa lưu', { exact: true })).toBeVisible({ timeout: 10_000 });
  await student.getByRole('button', { name: 'Lưu', exact: true }).click();
  await expect(student.getByText('Mất mạng, chưa lưu lên máy chủ')).toBeVisible();
  await expect(student.getByText('Bản nháp được giữ trên máy này.')).toBeVisible();

  // Mở lại trang (vẫn chưa có đường lưu): bản nháp được nạp lại, hiện "Chưa lưu".
  await student.reload();
  await showBrief(student, 'Em cần làm được');
  await expect(student.getByText('Đang mở sân khấu…')).toBeHidden({ timeout: 90_000 });
  await expect(student.getByText('Chưa lưu', { exact: true })).toBeVisible();
  await expect(student.getByText('Bản nháp được giữ trên máy này.')).toBeVisible();

  // Mạng về: lưu được, bản nháp trên máy được xoá.
  blocked = false;
  const saved = student.waitForResponse((res) => res.request().method() === 'PUT' && /\/stage\/project$/.test(res.url()) && res.ok());
  await student.getByRole('button', { name: 'Lưu', exact: true }).click();
  await saved;
  await expect(student.getByText('Đã lưu', { exact: true })).toBeVisible();
  await expect(student.getByText('Bản nháp được giữ trên máy này.')).toBeHidden();
});
