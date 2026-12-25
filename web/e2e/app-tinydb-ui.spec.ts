import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const isSave = (res: { request: () => { method: () => string }; url: () => string; ok: () => boolean }) =>
  res.request().method() === 'PUT' && /\/activities\/[0-9a-f-]{36}\/project$/.test(res.url()) && res.ok();

test('Xưởng App TinyDB: lưu ở máy, mở lại vẫn còn, khối đọc dựng đúng và Xem code (Nhóm 10, A3)', async ({ page, browser }, testInfo) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });

  const saved = student.waitForResponse(isSave);
  await student.getByRole('region', { name: 'Thành phần' }).getByRole('button', { name: 'Lưu dữ liệu', exact: true }).click();
  const url = (await saved).url();
  await expect(student.getByRole('button', { name: 'TinyDB1 Lưu dữ liệu' })).toBeVisible();

  // Gài khối qua api (kéo thả khối ở e2e không đáng tin): bấm nút thì lưu tên em rồi hiện lại; khi mở app thì đọc tên đã lưu.
  await student.evaluate(async (projectUrl) => {
    const current = await (await fetch(projectUrl)).json();
    const comps = current.design.components as { id: string; type: string }[];
    const label = comps.find((c) => c.type === 'Label')!.id;
    const button = comps.find((c) => c.type === 'Button')!.id;
    const text = (value: string) => ({ type: 'text', value });
    const read = { type: 'db_get', component: 'TinyDB1', tag: text('ten'), fallback: text('chưa có') };
    const blocks = [
      { type: 'event', component: 'Screen1', event: 'Initialize', body: [{ type: 'set_prop', component: label, prop: 'Text', value: read }] },
      { type: 'event', component: button, event: 'Click', body: [{ type: 'call', component: 'TinyDB1', method: 'StoreValue', args: [text('ten'), text('Mèo')] }, { type: 'set_prop', component: label, prop: 'Text', value: read }] },
    ];
    const res = await fetch(projectUrl, { method: 'PUT', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ version: current.version, design: current.design, blocks }) });
    if (!res.ok) throw new Error(`lưu lỗi ${res.status} ${await res.text()}`);
  }, url);
  await student.reload();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });

  // Tab Khối dựng lại khối đọc (ô tên khoá, giá trị mặc định, TinyDB1) và không có lỗi.
  await student.getByRole('tab', { name: 'Khối' }).click();
  await expect(student.getByRole('application', { name: 'Vùng kéo thả khối của app' })).toBeVisible({ timeout: 30_000 });
  const canvas = student.locator('svg.blocklySvg > g.blocklyWorkspace > g.blocklyBlockCanvas');
  await expect(canvas.getByText('Dữ liệu đã lưu với tên').first()).toBeVisible();
  await expect(canvas.getByText('TinyDB1').first()).toBeVisible();
  await expect(student.getByText('0 lỗi')).toBeVisible();
  await student.screenshot({ path: `${process.env.SHOT_DIR ?? testInfo.outputPath('.')}/app-tinydb-blocks-${testInfo.project.name}.png` });

  // Chạy: lần đầu chưa có; bấm nút thì lưu; tải lại trang rồi chạy lại vẫn còn (dữ liệu ở máy em).
  await student.getByRole('tab', { name: 'Chạy' }).click();
  const screen = student.getByRole('group', { name: 'Màn hình Screen1' });
  await expect(screen.getByText('chưa có')).toBeVisible();
  await screen.getByRole('button').first().click();
  await expect(screen.getByText('Mèo', { exact: true })).toBeVisible();
  await student.reload();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });
  await student.getByRole('tab', { name: 'Chạy' }).click();
  await expect(student.getByRole('group', { name: 'Màn hình Screen1' }).getByText('Mèo', { exact: true })).toBeVisible();

  // Xem code hiện GetValue và StoreValue.
  await student.getByRole('button', { name: 'Xem code' }).click();
  const js = student.getByRole('dialog', { name: 'Code của app em' }).getByLabel('JavaScript');
  await expect(js).toContainText('TinyDB1.StoreValue("ten", "Mèo");');
  await expect(js).toContainText('TinyDB1.GetValue("ten", "chưa có")');
});
