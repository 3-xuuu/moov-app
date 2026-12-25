import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Frame, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { jrProject } from './jr';
import { showBrief } from './helpers';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const { version } = JSON.parse(readFileSync(join(__dirname, '..', 'jr.lock.json'), 'utf8')) as { version: string };

/** Ghi mọi request của trang (kể cả của iframe) và lỗi CSP trong console; Sân khấu Bé không được gọi ra ngoài origin của app. */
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
  const made = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, false, null, 0, false, false, true);
  const origin = new URL(page.url()).origin;
  const course = await (await page.request.get(`${origin}/api/admin/courses/${made.courseId}`)).json();
  const activityId = course.modules[0].lessons[0].activities[0].id as string;
  if (seed) {
    // Em đã có một dự án đã lưu (đúng rubric): đưa thẳng qua api như trình duyệt làm.
    const homeOrigin = new URL(made.home).origin;
    const put = await made.student.request.put(`${homeOrigin}/api/student/courses/${made.courseId}/activities/${activityId}/jr/project`, {
      headers: { Origin: homeOrigin, 'Content-Type': 'application/octet-stream', 'X-Project-Version': '0' },
      data: jrProject(),
    });
    expect(put.ok(), `${put.status()} ${await put.text()}`).toBeTruthy();
  }
  return { ...made, activityId };
}

async function openJr(student: Page, home: string) {
  await skipIntro(student);
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await showBrief(student, 'Em cần làm được');
  await expect(student.getByText('Đang mở Sân khấu Bé…')).toBeHidden({ timeout: 90_000 });
}

/** Khung của trình soạn (origin mờ: tìm theo đường dẫn `/jr/`). */
function jrFrame(student: Page): Frame {
  const frame = student.frames().find((f) => f.url().includes(`/jr/${version}/editor.html`));
  if (!frame) throw new Error('không thấy iframe Sân khấu Bé');
  return frame;
}

/** Đợi trình soạn dựng xong trang (nhân vật đã nạp). */
async function editorReady(student: Page) {
  await expect.poll(async () => jrFrame(student).evaluate(() => {
    const jr = (window as unknown as { ScratchJr?: { stage?: { currentPage?: { sprites?: string } } } }).ScratchJr;
    return Boolean(jr?.stage?.currentPage?.sprites);
  }).catch(() => false), { timeout: 60_000 }).toBe(true);
}

test('Sân khấu Bé: mở dự án đã lưu, sửa, lưu, nộp được điểm, tải lại còn nguyên, không gọi ra ngoài và không lỗi CSP (J2)', async ({ page, browser, isMobile }, testInfo) => {
  test.skip(isMobile, 'Điện thoại chỉ chơi: ca dưới kiểm riêng');
  test.setTimeout(180_000);
  const { student, home, activityId } = await setup(page, browser, true);
  const seen = watch(student, home);
  await openJr(student, home);
  await editorReady(student);

  // Rubric công khai: tên khối thân thiện. Chưa nộp đã thấy từng tiêu chí theo bản đã lưu (gợi ý tất định, H1): bản đã lưu đủ hết.
  await showBrief(student, 'Em cần làm được');
  const rubric = student.getByRole('region', { name: 'Em cần làm được' });
  await expect(rubric.getByText('Dùng khối “Khi bấm cờ xanh”')).toBeVisible();
  await expect(rubric.getByText('Dùng ít nhất 3 khối')).toBeVisible();
  await expect(rubric.getByRole('status')).toHaveText('Theo bản đã lưu, dự án đã đủ mọi tiêu chí. Em nộp bài nhé!');
  // Khung ở origin mờ (sandbox không có allow-same-origin) và mở đúng dự án đã lưu.
  expect(await jrFrame(student).evaluate(() => window.origin)).toBe('null');
  await student.screenshot({ path: `${testInfo.outputPath('jr-edit')}.png` });

  // Dời Mèo trong trình soạn: lần tự lưu của khung (8 giây) báo thay đổi, app hiện "Chưa lưu"; Lưu tay thì PUT file thành công.
  await jrFrame(student).evaluate(() => {
    const jr = (window as unknown as { ScratchJr: { getSprite: () => { xcoor: number; ycoor: number; setPos: (x: number, y: number) => void }; changed: boolean } }).ScratchJr;
    const sprite = jr.getSprite();
    sprite.setPos(sprite.xcoor + 48, sprite.ycoor);
    jr.changed = true;
  });
  await expect(student.getByText('Chưa lưu', { exact: true })).toBeVisible({ timeout: 20_000 });
  const saved = student.waitForResponse((res) => res.request().method() === 'PUT' && /\/jr\/project$/.test(res.url()) && res.ok());
  await student.getByRole('button', { name: 'Lưu', exact: true }).click();
  // Phản hồi lưu mang tiêu chí của bản vừa lưu.
  expect(((await (await saved).json()) as { checks: { ok: boolean }[] }).checks.every((check) => check.ok)).toBe(true);
  await expect(student.getByText('Đã lưu', { exact: true })).toBeVisible();

  // Nộp: server chấm trên file đã lưu; đủ rubric nên điểm tối đa, mọi tiêu chí đạt.
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
  await expect(rubric.locator('li').filter({ hasText: 'Khi bấm cờ xanh' }).getByText('Đạt')).toBeAttached();

  // Giáo viên (chỉ đọc) thấy bài làm của em và tải được đúng file "moov-jr v1".
  const adminOrigin = new URL(page.url()).origin;
  const list = await page.request.get(`${adminOrigin}/api/admin/jr-projects/${activityId}`);
  expect(list.ok()).toBeTruthy();
  const entries = (await list.json()) as { studentId: string; blocks: number; sprites: number; pages: number }[];
  expect(entries).toHaveLength(1);
  expect(entries[0].blocks).toBe(3);
  const file = await page.request.get(`${adminOrigin}/api/admin/jr-projects/${activityId}/students/${entries[0].studentId}/project.json`);
  expect(file.ok()).toBeTruthy();
  const stored = JSON.parse((await file.body()).toString('utf8')) as { v: number; project: Record<string, { 'Mèo 1'?: { xcoor: number } }> };
  expect(stored.v).toBe(1);
  expect(stored.project['page 1']['Mèo 1']?.xcoor).not.toBe(240);

  // Tải lại: dự án đã lưu vẫn mở, nộp được ngay (không phải sửa gì).
  await student.reload();
  await showBrief(student, 'Em cần làm được');
  await expect(student.getByText('Đang mở Sân khấu Bé…')).toBeHidden({ timeout: 90_000 });
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeEnabled();

  expect(seen.offOrigin, `request ra ngoài origin: ${seen.offOrigin.join(', ')}`).toEqual([]);
  expect(seen.csp).toEqual([]);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('Sân khấu Bé: chưa có dự án thì mở trang trống và chưa nộp được (J2)', async ({ page, browser, isMobile }) => {
  test.skip(isMobile, 'Máy tính');
  test.setTimeout(150_000);
  const { student, home } = await setup(page, browser, false);
  await openJr(student, home);
  await editorReady(student);
  // Trình soạn tự ghi lúc mở (thêm Mèo mặc định) và tự lưu mỗi 8 giây: em chưa chạm gì thì KHÔNG được coi là đã sửa (không "Chưa lưu", không PUT, chưa nộp được).
  let puts = 0;
  student.on('request', (request) => {
    if (request.method() === 'PUT' && /\/jr\/project$/.test(request.url())) puts += 1;
  });
  await student.waitForTimeout(12_000);
  await expect(student.getByText('Chưa có thay đổi', { exact: true })).toBeVisible();
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeDisabled();
  expect(puts).toBe(0);
});

test('Sân khấu Bé: điện thoại chỉ chơi, không có nút lưu (J2)', async ({ page, browser, isMobile }) => {
  test.skip(!isMobile, 'Chỉ ở khổ điện thoại');
  test.setTimeout(150_000);
  const { student, home } = await setup(page, browser, true);
  const seen = watch(student, home);
  await openJr(student, home);
  await expect(student.getByText('Điện thoại chỉ chơi xem dự án.', { exact: false })).toBeVisible();
  await expect(student.getByRole('button', { name: 'Lưu', exact: true })).toHaveCount(0);
  await editorReady(student);
  expect(seen.offOrigin).toEqual([]);
  expect(seen.csp).toEqual([]);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('trình soạn /jr/ có CSP cách ly riêng, không unsafe-eval, CORS mở cho origin mờ và cache lâu (J2)', async ({ request }) => {
  const response = await request.get(`/jr/${version}/editor.html`);
  expect(response.status()).toBe(200);
  const headers = response.headers();
  const csp = headers['content-security-policy'] ?? '';
  expect(csp).toContain('sandbox allow-scripts');
  expect(csp).toContain("default-src 'none'");
  expect(csp).not.toContain("'unsafe-eval'");
  expect(csp).toContain("frame-ancestors 'self'");
  expect(csp).not.toContain('allow-same-origin');
  expect(headers['access-control-allow-origin']).toBe('*');
  expect(headers['x-frame-options']).toBe('SAMEORIGIN');
  expect(headers['cache-control']).toContain('immutable');
});
