import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const isSave = (res: { request: () => { method: () => string }; url: () => string; ok: () => boolean }) =>
  res.request().method() === 'PUT' && /\/activities\/[0-9a-f-]{36}\/project$/.test(res.url()) && res.ok();

test('Xưởng App game: khung vẽ, bóng bật cạnh, chạm để vẽ (Nhóm 10, A4)', async ({ page, browser }, testInfo) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });

  // Nhân vật chỉ thêm được khi đã có Canvas.
  const palette = student.getByRole('region', { name: 'Thành phần' });
  await expect(palette.getByRole('button', { name: 'Quả bóng', exact: true })).toBeDisabled();
  await expect(palette.getByRole('button', { name: 'Nhân vật ảnh', exact: true })).toBeDisabled();
  let saved = student.waitForResponse(isSave);
  await palette.getByRole('button', { name: 'Khung vẽ', exact: true }).click();
  await saved;
  await expect(palette.getByRole('button', { name: 'Quả bóng', exact: true })).toBeEnabled();
  saved = student.waitForResponse(isSave);
  await palette.getByRole('button', { name: 'Quả bóng', exact: true }).click();
  const url = (await saved).url();
  const canvas = student.getByRole('group', { name: 'Khung vẽ Canvas1' });
  await expect(canvas).toBeVisible();
  await expect(canvas.locator('circle')).toHaveCount(1);

  // Gài khối qua api (kéo thả khối ở e2e không đáng tin): bóng chạy và bật lại ở cạnh, chạm khung thì vẽ. Kéo nhân vật được kiểm ở app-game.spec.ts.
  await student.evaluate(async (projectUrl) => {
    const current = await (await fetch(projectUrl)).json();
    const num = (value: number) => ({ type: 'num', value });
    const prop = (component: string, name: string) => ({ type: 'get_prop', component, prop: name });
    const blocks = [
      {
        type: 'event',
        component: 'Screen1',
        event: 'Initialize',
        body: [
          { type: 'set_prop', component: 'Ball1', prop: 'Speed', value: num(200) },
          { type: 'set_prop', component: 'Ball1', prop: 'Heading', value: num(30) },
          { type: 'call', component: 'Canvas1', method: 'DrawLine', args: [num(0), num(0), num(60), num(60)] },
        ],
      },
      { type: 'event', component: 'Ball1', event: 'EdgeReached', body: [{ type: 'call', component: 'Ball1', method: 'Bounce', args: [prop('Ball1', 'Edge')] }] },
      { type: 'event', component: 'Canvas1', event: 'Touched', body: [{ type: 'call', component: 'Canvas1', method: 'DrawCircle', args: [prop('Canvas1', 'TouchedX'), prop('Canvas1', 'TouchedY'), num(6)] }] },
    ];
    const res = await fetch(projectUrl, { method: 'PUT', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ version: current.version, design: current.design, blocks }) });
    if (!res.ok) throw new Error(`lưu lỗi ${res.status} ${await res.text()}`);
  }, url);
  await student.reload();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });

  // Tab Khối dựng lại lệnh bốn đối số và không có lỗi.
  await student.getByRole('tab', { name: 'Khối' }).click();
  await expect(student.getByRole('application', { name: 'Vùng kéo thả khối của app' })).toBeVisible({ timeout: 30_000 });
  await expect(student.locator('svg.blocklySvg > g.blocklyWorkspace > g.blocklyBlockCanvas').getByText('DrawLine').first()).toBeVisible();
  await expect(student.getByText('0 lỗi')).toBeVisible();

  // Chạy: bóng di chuyển; chạm khung thì vẽ thêm một vòng tròn; bóng luôn nằm trong khung.
  await student.getByRole('tab', { name: 'Chạy' }).click();
  const run = student.getByRole('group', { name: 'Khung vẽ Canvas1' });
  const ball = run.locator('circle[fill="#ef4444"]');
  await expect(ball).toBeVisible();
  const first = Number(await ball.getAttribute('cx'));
  await expect.poll(async () => Number(await ball.getAttribute('cx')), { timeout: 5_000 }).not.toBe(first);
  await expect(run.locator('line')).toHaveCount(1);
  const before = await run.locator('circle').count();
  await run.click({ position: { x: 140, y: 200 } });
  await expect(run.locator('circle')).toHaveCount(before + 1);
  for (let i = 0; i < 12; i++) {
    await student.waitForTimeout(250);
    const cx = Number(await ball.getAttribute('cx'));
    const cy = Number(await ball.getAttribute('cy'));
    expect(cx).toBeGreaterThanOrEqual(11);
    expect(cx).toBeLessThanOrEqual(270);
    expect(cy).toBeGreaterThanOrEqual(11);
    expect(cy).toBeLessThanOrEqual(230);
  }
  await student.screenshot({ path: `${process.env.SHOT_DIR ?? testInfo.outputPath('.')}/app-game-run-${testInfo.project.name}.png` });
});
