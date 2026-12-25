import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

async function openApp(student: Page, home: string) {
  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });
}

const isSave = (res: { request: () => { method: () => string }; url: () => string; ok: () => boolean }) =>
  res.request().method() === 'PUT' && /\/activities\/[0-9a-f-]{36}\/project$/.test(res.url()) && res.ok();

test('Xưởng App thủ tục và thành phần mới: thanh trượt, ô chọn, hộp thông báo, thủ tục có tham số (Nhóm 10, A2)', async ({ page, browser }, testInfo) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
  await openApp(student, home);

  // Thêm bốn thành phần mới bằng bảng thành phần; mỗi lần thêm là một lần tự lưu.
  const palette = student.getByRole('region', { name: 'Thành phần' });
  let response = null as Awaited<ReturnType<Page['waitForResponse']>> | null;
  for (const name of ['Thanh trượt', 'Ô chọn', 'Hộp thông báo', 'Đọc to']) {
    const saved = student.waitForResponse(isSave);
    await palette.getByRole('button', { name, exact: true }).click();
    response = await saved;
  }
  await expect(student.getByRole('button', { name: 'Slider1 Thanh trượt' })).toBeVisible();
  // Hộp thông báo là thành phần ẩn: không có thuộc tính "Lựa chọn" để chỉnh lúc thiết kế.
  await student.getByRole('button', { name: 'Notifier1 Hộp thông báo' }).click();
  await expect(student.getByText('Lựa chọn')).toHaveCount(0);

  // Gài khối qua api lưu dự án (kéo thả khối ở e2e không đáng tin), rồi nạp lại trang.
  const url = response!.url();
  await student.evaluate(async (projectUrl) => {
    const current = await (await fetch(projectUrl)).json();
    const label = (current.design.components as { id: string; type: string }[]).find((c) => c.type === 'Label')!.id;
    const button = (current.design.components as { id: string; type: string }[]).find((c) => c.type === 'Button')!.id;
    const text = (value: string) => ({ type: 'text', value });
    const blocks = [
      { type: 'proc_def', name: 'hien', params: ['noidung'], body: [{ type: 'set_prop', component: label, prop: 'Text', value: { type: 'get_var', name: 'noidung' } }] },
      { type: 'event', component: 'Slider1', event: 'ValueChanged', body: [{ type: 'proc_call', name: 'hien', args: [{ type: 'join', parts: [text('Giá trị '), { type: 'get_prop', component: 'Slider1', prop: 'Value' }] }] }] },
      { type: 'event', component: button, event: 'Click', body: [{ type: 'call', component: 'Notifier1', method: 'ShowChooseDialog', args: [text('Thích con nào?'), text('Mèo'), text('Chó')] }] },
      { type: 'event', component: 'Notifier1', event: 'AfterChoosing', body: [{ type: 'proc_call', name: 'hien', args: [{ type: 'get_prop', component: 'Notifier1', prop: 'Choice' }] }] },
      { type: 'event', component: 'CheckBox1', event: 'Changed', body: [{ type: 'call', component: 'TextToSpeech1', method: 'Speak', args: [text('xin chào')] }] },
    ];
    const res = await fetch(projectUrl, { method: 'PUT', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ version: current.version, design: current.design, blocks }) });
    if (!res.ok) throw new Error(`lưu lỗi ${res.status} ${await res.text()}`);
  }, url);
  await student.reload();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });

  // Tab Khối dựng lại thủ tục (tên, tham số), lệnh gọi có ô đối số, và không có lỗi.
  await student.getByRole('tab', { name: 'Khối' }).click();
  await expect(student.getByRole('application', { name: 'Vùng kéo thả khối của app' })).toBeVisible({ timeout: 30_000 });
  const canvas = student.locator('svg.blocklySvg > g.blocklyWorkspace > g.blocklyBlockCanvas');
  await expect(canvas.getByText('Thủ tục').first()).toBeVisible();
  await expect(canvas.getByText('Chạy thủ tục').first()).toBeVisible();
  await expect(student.getByText('0 lỗi')).toBeVisible();
  await student.screenshot({ path: `${process.env.SHOT_DIR ?? testInfo.outputPath('.')}/app-procs-blocks-${testInfo.project.name}.png` });

  // Chạy: kéo thanh trượt thì nhãn đổi qua thủ tục; bấm nút mở hộp hỏi, chọn xong nhãn hiện lựa chọn.
  await student.getByRole('tab', { name: 'Chạy' }).click();
  const screen = student.getByRole('group', { name: 'Màn hình Screen1' });
  const slider = screen.getByRole('slider', { name: 'Slider1' });
  await slider.focus();
  await slider.press('ArrowRight');
  await expect(screen.getByText(/^Giá trị 5\d$/)).toBeVisible();
  await screen.getByRole('button').first().click();
  const dialog = student.getByRole('alertdialog');
  await expect(dialog.getByText('Thích con nào?')).toBeVisible();
  await student.screenshot({ path: `${process.env.SHOT_DIR ?? testInfo.outputPath('.')}/app-procs-run-${testInfo.project.name}.png` });
  await dialog.getByRole('button', { name: 'Chó' }).click();
  await expect(dialog).toHaveCount(0);
  await expect(screen.getByText('Chó', { exact: true })).toBeVisible();

  // Xem code (Nhóm 10, L1): thủ tục, lệnh gọi có đối số và trình xử lý hiện thành mã JavaScript rồi Python.
  await student.getByRole('button', { name: 'Xem code' }).click();
  const codeDialog = student.getByRole('dialog', { name: 'Code của app em' });
  const js = codeDialog.getByLabel('JavaScript');
  await expect(js).toContainText('function hien(noidung) {');
  await expect(js).toContainText('Notifier1.ShowChooseDialog("Thích con nào?", "Mèo", "Chó");');
  await expect(js).toContainText('Slider1.on("ValueChanged", () => {');
  await student.screenshot({ path: `${process.env.SHOT_DIR ?? testInfo.outputPath('.')}/code-view-js-${testInfo.project.name}.png` });
  await codeDialog.getByRole('tab', { name: 'Python' }).click();
  await expect(codeDialog.getByLabel('Python')).toContainText('def hien(noidung):');
  await expect(codeDialog.getByLabel('Python')).toContainText('@Slider1.on("ValueChanged")');
  await codeDialog.getByRole('button', { name: 'Đóng' }).click();
  await expect(codeDialog).toHaveCount(0);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
