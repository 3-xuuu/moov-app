import { expect, test, type Locator, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Kéo một khối từ khay vào dưới khối cuối của chuỗi (Blockly nhận kéo bằng chuột thật). */
async function addBlock(page: Page, label: string, below: Locator) {
  // Điện thoại: vùng khối nằm dưới lưới, cuộn vào giữa màn hình để chuột kéo được (và không nằm dưới thanh nút ghim đáy).
  await page.getByRole('application', { name: 'Vùng kéo thả khối lệnh' }).evaluate((node) => node.scrollIntoView({ block: 'center' }));
  const flyoutBlock = page.locator('.blocklyFlyout').getByText(label, { exact: true }).first();
  await expect(flyoutBlock).toBeVisible();
  const from = (await flyoutBlock.boundingBox())!;
  const to = (await below.boundingBox())!;
  await page.mouse.move(from.x + 8, from.y + from.height / 2);
  await page.mouse.down();
  // Thả sao cho góc trên trái của khối mới trùng góc dưới trái của khối đích (chữ nằm giữa khối, cách mép trái ~16px và mép dưới ~24px).
  await page.mouse.move(to.x + 8, to.y + to.height / 2 + 48, { steps: 14 });
  await page.mouse.up();
}

// Chỉ vùng làm việc chính (khay khối cũng có `.blocklyWorkspace` riêng và cùng nhãn).
const workspaceBlock = (page: Page, label: string) => page.locator('svg.blocklySvg > g.blocklyWorkspace > g.blocklyBlockCanvas').getByText(label, { exact: true });

test('bài lập trình Robot: kéo khối, chạy thử có khối lỗi tô đỏ, nộp được 3 sao và kỷ lục của trung tâm', async ({ page, browser }, testInfo) => {
  test.setTimeout(120_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, true);
  const cspErrors: string[] = [];
  student.on('console', (message) => {
    if (message.type() === 'error' && /content security policy|unsafe-eval/i.test(message.text())) cspErrors.push(message.text());
  });

  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('application', { name: 'Vùng kéo thả khối lệnh' })).toBeVisible({ timeout: 30_000 });
  await expect(student.getByRole('img', { name: /Lưới của Robot/ })).toBeVisible();
  await expect(student.getByText('Khối: 0/6. Dùng không quá 3 khối để được 3 sao.')).toBeVisible();
  // Chưa có khối nào thì chưa chạy và chưa nộp được.
  await expect(student.getByRole('button', { name: 'Chạy', exact: true })).toBeDisabled();
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeDisabled();

  // Chỉ một khối "đi tới": Robot dừng giữa đường, báo chưa tới đích.
  const start = workspaceBlock(student, 'khi bấm Chạy');
  await addBlock(student, 'đi tới', start);
  await expect(student.getByText('Khối: 1/6. Dùng không quá 3 khối để được 3 sao.')).toBeVisible();
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText(/Robot chưa tới đích/)).toBeVisible({ timeout: 15_000 });
  await student.screenshot({ path: testInfo.outputPath('code-grid-error.png') });
  await student.getByRole('button', { name: 'Làm lại' }).click();

  // Thêm "nhặt xu" và "đi tới": về đích, nhặt đủ xu.
  await addBlock(student, 'nhặt xu', workspaceBlock(student, 'đi tới').first());
  await addBlock(student, 'đi tới', workspaceBlock(student, 'nhặt xu'));
  await expect(student.getByText('Khối: 3/6. Dùng không quá 3 khối để được 3 sao.')).toBeVisible();
  await student.getByRole('button', { name: 'Từng bước' }).click();
  await student.getByRole('button', { name: 'Từng bước' }).click();
  await student.getByRole('button', { name: 'Từng bước' }).click();
  await expect(student.getByText('Nhặt 1/1 xu')).toBeVisible();
  await student.screenshot({ path: testInfo.outputPath('code-grid-solved.png') });

  // Xem code (Nhóm 10, L1): chương trình khối hiện thành JavaScript rồi Python, chỉ để đọc.
  await student.getByRole('button', { name: 'Xem code' }).click();
  const codeDialog = student.getByRole('dialog', { name: 'Code của Robot' });
  await expect(codeDialog.getByLabel('JavaScript')).toContainText(/robot\.forward\(\);\s*robot\.pick\(\);\s*robot\.forward\(\);/);
  await codeDialog.getByRole('tab', { name: 'Python' }).click();
  await expect(codeDialog.getByLabel('Python')).toContainText('robot.pick()');
  await codeDialog.getByRole('button', { name: 'Đóng' }).click();
  await expect(codeDialog).toHaveCount(0);

  // Nộp: server chấm lại chương trình, trả sao và kỷ lục của trung tâm.
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByText('Kỷ lục của trung tâm: 3 khối')).toBeVisible({ timeout: 15_000 });
  await expect(student.getByLabel('3 sao')).toBeVisible();
  // Sau khi nộp vùng khối khoá lại: chương trình đã nộp và kết quả của server vẫn nguyên.
  await expect(student.getByText('Khối: 3/6. Dùng không quá 3 khối để được 3 sao.')).toBeVisible();
  await expect(student.getByText('Kỷ lục của trung tâm: 3 khối')).toBeVisible();
  await expect(workspaceBlock(student, 'nhặt xu')).toHaveCount(1);
  await expect(student.locator('.blocklyFlyout:visible')).toHaveCount(0);
  expect(cspErrors).toEqual([]);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
