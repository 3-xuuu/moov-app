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

test('Xưởng App nhiều màn hình: thêm màn, thành phần ở đúng màn, chạy mở sang màn 2 (Nhóm 10, A1)', async ({ page, browser }, testInfo) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
  await openApp(student, home);

  // Dự án mẫu chỉ có Screen1: có thanh màn hình, không có nút xoá màn.
  const tabs = student.getByRole('group', { name: 'Các màn hình' });
  await expect(tabs.getByRole('button', { name: 'Screen1', exact: true })).toHaveAttribute('aria-pressed', 'true');
  await expect(student.getByRole('button', { name: 'Xoá màn hình này' })).toHaveCount(0);

  // Thêm màn hình: tab Screen2 được chọn, cây rỗng, thêm Nhãn vào màn này.
  await student.getByRole('button', { name: 'Thêm màn hình' }).click();
  await expect(tabs.getByRole('button', { name: 'Screen2', exact: true })).toHaveAttribute('aria-pressed', 'true');
  await expect(student.getByRole('group', { name: 'Màn hình Screen2' })).toBeVisible();
  const saved = student.waitForResponse(isSave);
  await student.getByRole('region', { name: 'Thành phần' }).getByRole('button', { name: 'Nhãn' }).click();
  const response = await saved;
  await expect(student.getByRole('button', { name: 'Label2 Nhãn' })).toBeVisible();

  // Về Screen1: nhãn của Screen2 không hiện ở đây; màn này không có nút xoá khi là Screen1.
  await tabs.getByRole('button', { name: 'Screen1', exact: true }).click();
  await expect(student.getByRole('button', { name: 'Label2 Nhãn' })).toHaveCount(0);
  await expect(student.getByRole('button', { name: 'Button1 Nút' })).toBeVisible();
  await student.screenshot({ path: `${process.env.SHOT_DIR ?? testInfo.outputPath('.')}/app-screens-design-${testInfo.project.name}.png` });

  // Kéo thả khối ở e2e không đáng tin, nên gài khối mở màn qua đúng api lưu dự án rồi nạp lại trang.
  const url = response.url();
  await student.evaluate(async (projectUrl) => {
    const current = await (await fetch(projectUrl)).json();
    const blocks = current.blocks as { type: string; component?: string; event?: string; body?: unknown[] }[];
    const click = blocks.find((b) => b.type === 'event' && b.component === 'Button1' && b.event === 'Click')!;
    click.body = [...(click.body ?? []), { type: 'open_screen', screen: 'Screen2' }];
    blocks.push({ type: 'event', component: 'Screen2', event: 'Initialize', body: [{ type: 'set_prop', component: 'Label2', prop: 'Text', value: { type: 'text', value: 'Xin chào màn 2' } }] });
    const res = await fetch(projectUrl, { method: 'PUT', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ version: current.version, design: current.design, blocks }) });
    if (!res.ok) throw new Error(`lưu lỗi ${res.status} ${await res.text()}`);
  }, url);
  await student.reload();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });
  // Màn Screen2 còn nguyên sau khi nạp lại.
  await expect(student.getByRole('group', { name: 'Các màn hình' }).getByRole('button', { name: 'Screen2', exact: true })).toBeVisible();

  // Chạy: bấm nút ở Screen1 thì chuyển sang Screen2 và Initialize của nó đặt chữ cho nhãn.
  await student.getByRole('tab', { name: 'Chạy' }).click();
  await expect(student.getByRole('group', { name: 'Màn hình Screen1' })).toBeVisible();
  await student.getByRole('group', { name: 'Màn hình Screen1' }).getByRole('button').first().click();
  await expect(student.getByRole('group', { name: 'Màn hình Screen2' })).toBeVisible();
  await expect(student.getByRole('group', { name: 'Màn hình Screen2' }).getByText('Xin chào màn 2')).toBeVisible();
  await student.screenshot({ path: `${process.env.SHOT_DIR ?? testInfo.outputPath('.')}/app-screens-run-${testInfo.project.name}.png` });

  // Tab Khối có khối mở màn hình (trong nhóm Điều khiển khi có nhiều hơn một màn).
  await student.getByRole('tab', { name: 'Khối' }).click();
  await expect(student.getByRole('application', { name: 'Vùng kéo thả khối của app' })).toBeVisible({ timeout: 30_000 });
  await expect(student.locator('svg.blocklySvg > g.blocklyWorkspace > g.blocklyBlockCanvas').getByText('Mở màn hình').first()).toBeVisible();
  await expect(student.getByText('0 lỗi')).toBeVisible();

  // Xoá Screen2: về Screen1, nhãn, trình xử lý và khối mở màn đều mất, không còn lỗi.
  await student.getByRole('tab', { name: 'Thiết kế' }).click();
  await student.getByRole('group', { name: 'Các màn hình' }).getByRole('button', { name: 'Screen2', exact: true }).click();
  student.once('dialog', (dialog) => void dialog.accept());
  const removed = student.waitForResponse(isSave);
  await student.getByRole('button', { name: 'Xoá màn hình này' }).click();
  await removed;
  await expect(student.getByRole('group', { name: 'Các màn hình' }).getByRole('button', { name: 'Screen2', exact: true })).toHaveCount(0);
  await student.getByRole('tab', { name: 'Khối' }).click();
  await expect(student.getByText('0 lỗi')).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
