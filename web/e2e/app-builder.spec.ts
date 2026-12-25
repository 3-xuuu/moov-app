import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { showBrief } from './helpers';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

async function openApp(student: Page, home: string) {
  await skipIntro(student);
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });
}

test('Xưởng App: thiết kế, tự lưu, chạy app, rubric hiện tiến độ, nộp bài được điểm (B28, U20)', async ({ page, browser }, testInfo) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
  await openApp(student, home);

  // Rubric công khai: chưa có Hẹn giờ.
  await showBrief(student, 'Đề bài đòi');
  const rubric = student.getByRole('region', { name: 'Đề bài đòi' });
  await expect(rubric.getByText('Có thành phần Nút')).toBeVisible();
  await expect(rubric.locator('li').filter({ hasText: 'Có thành phần Hẹn giờ' }).getByText('chưa đạt')).toBeAttached();
  await expect(student.getByText('0 lỗi · 0 cảnh báo')).toBeVisible();
  await student.screenshot({ path: `${testInfo.outputPath('app-design')}.png` });

  // Thêm Hẹn giờ ở tab Thiết kế: rubric đạt, dự án tự lưu.
  const first = student.waitForResponse((res) => res.request().method() === 'PUT' && /\/activities\/[0-9a-f-]{36}\/project$/.test(res.url()) && res.ok());
  await student.getByRole('region', { name: 'Thành phần' }).getByRole('button', { name: 'Hẹn giờ' }).click();
  await first;
  await expect(rubric.locator('li').filter({ hasText: 'Có thành phần Hẹn giờ' }).getByText('đã đạt')).toBeAttached();
  // Đổi chữ của nút ở bảng thuộc tính.
  await student.getByRole('button', { name: 'Button1 Nút' }).click();
  const saved = student.waitForResponse((res) => res.request().method() === 'PUT' && /\/activities\/[0-9a-f-]{36}\/project$/.test(res.url()) && res.ok());
  await student.getByLabel('Chữ').fill('Bấm thử');
  await expect(student.getByRole('button', { name: 'Bấm thử' })).toBeVisible();
  await saved;

  // Mở lại trang: dự án đã lưu còn nguyên (không quay về mẫu).
  await student.reload();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });
  await expect(student.getByRole('button', { name: 'Bấm thử' })).toBeVisible();
  await expect(student.getByRole('button', { name: 'Timer1 Hẹn giờ' })).toBeVisible();

  // Chạy: bấm nút thì nhãn đổi chữ theo khối.
  await student.getByRole('tab', { name: 'Chạy' }).click();
  await expect(student.getByText('Chưa bấm')).toBeVisible();
  await student.getByRole('group', { name: 'Màn hình Screen1' }).getByRole('button', { name: 'Bấm thử' }).click();
  await expect(student.getByText('Đã bấm!')).toBeVisible();
  await student.screenshot({ path: `${testInfo.outputPath('app-run')}.png` });

  // Nộp: đủ rubric nên được điểm tối đa.
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('Xưởng App: tab Khối dựng lại khối từ dự án, kéo thêm khối, đếm cảnh báo, và chỉ kéo thả khối ở máy tính (B28, U20)', async ({ page, browser, isMobile }) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
  await openApp(student, home);
  await student.getByRole('tab', { name: 'Khối' }).click();
  const workspace = student.getByRole('application', { name: 'Vùng kéo thả khối của app' });
  await expect(workspace).toBeVisible({ timeout: 30_000 });
  // Khối của dự án mẫu hiện ra trong vùng làm việc, không có lỗi.
  const canvas = student.locator('svg.blocklySvg > g.blocklyWorkspace > g.blocklyBlockCanvas');
  await expect(canvas.getByText('Label1').first()).toBeVisible();
  await expect(student.getByText('0 lỗi · 0 cảnh báo')).toBeVisible();
  // Thanh khối có các nhóm.
  for (const name of ['Điều khiển', 'Logic', 'Toán', 'Văn bản', 'Danh sách', 'Biến', 'Thành phần']) await expect(student.getByText(name, { exact: true }).first()).toBeAttached();

  // Điện thoại: khay khối nằm ngang ở đáy và cuộn, kéo thả bằng chuột giả lập khó đáng tin; kéo thả chỉ kiểm ở máy tính.
  if (isMobile) return;
  // Kéo khối "Nếu" từ nhóm Điều khiển ra vùng trống: khối rời không chạy nên tính một cảnh báo.
  await workspace.evaluate((node) => node.scrollIntoView({ block: 'center' }));
  await student.locator('.blocklyToolboxCategory, .blocklyTreeRow').filter({ hasText: 'Điều khiển' }).first().click();
  const flyoutBlock = student.locator('.blocklyFlyout').getByText('Nếu', { exact: true }).first();
  await expect(flyoutBlock).toBeVisible();
  const from = (await flyoutBlock.boundingBox())!;
  const box = (await workspace.boundingBox())!;
  await student.mouse.move(from.x + 8, from.y + from.height / 2);
  await student.mouse.down();
  await student.mouse.move(box.x + box.width * 0.6, box.y + box.height * 0.2, { steps: 14 });
  await student.mouse.up();
  await expect(student.getByText('0 lỗi · 1 cảnh báo')).toBeVisible();
});
