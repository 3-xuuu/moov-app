import { expect, test, type Page } from '@playwright/test';
import { grantAiCredit, resetRateLimits, setSetting, settingValue } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Gõ mã vào ô CodeMirror (chọn hết rồi gõ, để không dính mã khởi đầu). */
async function typeCode(page: Page, code: string) {
  const editor = page.getByRole('textbox', { name: 'Ô soạn mã' });
  await editor.click();
  await page.keyboard.press('ControlOrMeta+A');
  await page.keyboard.press('Delete');
  await page.keyboard.insertText(code);
}

async function openLesson(student: Page, home: string) {
  await student.goto(`${home}/map`);
  // Màn giới thiệu khoá (truyện mở đầu) che nút ở lần mở bản đồ đầu tiên.
  const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
  await student.addLocatorHandler(intro, () => intro.getByRole('button', { name: 'Bỏ qua' }).click());
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('textbox', { name: 'Ô soạn mã' })).toBeVisible({ timeout: 30_000 });
}

test('bài Python: chạy mã trong iframe sandbox, test ẩn không lộ đáp án, nộp được điểm theo test (B27, U19)', async ({ page, browser }, testInfo) => {
  test.setTimeout(240_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, 'PYTHON');
  const csp: string[] = [];
  student.on('console', (message) => {
    if (message.type() === 'error' && /content security policy|refused to/i.test(message.text())) csp.push(message.text());
  });
  await openLesson(student, home);
  // Chưa chạy thì chưa nộp được.
  await expect(student.getByText('Bấm Chạy để thử mã')).toBeVisible();
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeDisabled();
  // Test ẩn: thấy đầu vào, không thấy đầu ra mong đợi.
  await expect(student.getByText('Test ẩn: nộp bài để biết')).toBeVisible();
  await expect(student.getByText('1000', { exact: true })).toHaveCount(0);

  // Mã sai (luôn in 5): test 1 đúng, test 2 sai.
  await typeCode(student, 'print(5)');
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText('Đúng', { exact: true })).toBeVisible({ timeout: 120_000 });
  await expect(student.getByText('Chưa đúng', { exact: true })).toBeVisible();
  await student.screenshot({ path: `${testInfo.outputPath('code-text-python-wrong')}.png` });

  // Dòng cuối không có xuống dòng (end='' hay sys.stdout.write) vẫn tính: không mất chữ, không dính sang test sau.
  await typeCode(student, 'import sys\na, b = map(int, input().split())\nsys.stdout.write(str(a + b))');
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText('Đúng', { exact: true })).toHaveCount(2, { timeout: 60_000 });

  // Mã đúng: đọc input() rồi in tổng. Sửa mã thì kết quả cũ bị bỏ, nút nộp khoá lại cho tới khi chạy lại.
  await typeCode(student, 'a, b = map(int, input().split())\nprint(a + b)');
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeDisabled();
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText('Đúng', { exact: true })).toHaveCount(2, { timeout: 60_000 });
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeEnabled();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  // Server so đầu ra: 3 test đúng cả, kể cả test ẩn.
  await expect(student.getByText('Đúng 3 trên 3 test.')).toBeVisible();
  // Đầu ra mong đợi chỉ hiện ở hai test công khai (đầu ra của chính em thì em tự thấy).
  await expect(student.getByText('Đầu ra mong đợi')).toHaveCount(2);
  await student.screenshot({ path: `${testInfo.outputPath('code-text-python-done')}.png` });
  expect(csp, csp.join('\n')).toEqual([]);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('bài JavaScript: QuickJS chạy mã, vòng lặp vô hạn bị dừng đúng hạn, mã lỗi báo lỗi (B27, U19)', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, 'JAVASCRIPT');
  await openLesson(student, home);

  await typeCode(student, 'while (true) {}');
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText('Chạy quá 2 giây nên đã dừng.')).toHaveCount(3, { timeout: 60_000 });

  await typeCode(student, 'const [a, b] = readline().split(" ").map(Number);\nconsole.log(a + b);');
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText('Đúng', { exact: true })).toHaveCount(2, { timeout: 60_000 });

  await typeCode(student, 'throw new Error("boom")');
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText('boom').first()).toBeVisible({ timeout: 60_000 });
});

test('Python: vòng lặp vô hạn bị dừng đúng hạn, sửa mã rồi chạy lại vẫn được (B27, U19)', async ({ page, browser }) => {
  test.setTimeout(240_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, 'PYTHON');
  await openLesson(student, home);
  await typeCode(student, 'while True:\n    print(1)');
  const started = Date.now();
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText('Chạy quá 2 giây nên đã dừng.')).toHaveCount(3, { timeout: 120_000 });
  // Khung tự dừng Python sau 2 giây mỗi test (cộng nạp lại Pyodide), không đợi tới chốt 90 giây của app.
  expect(Date.now() - started).toBeLessThan(80_000);
  await typeCode(student, 'a, b = map(int, input().split())\nprint(a + b)');
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  await expect(student.getByText('Đúng', { exact: true })).toHaveCount(2, { timeout: 120_000 });
});

test('mã Python chạy trong iframe sandbox không đọc được cookie, api Moov hay trang chính (B27, U19)', async ({ page, browser }) => {
  test.setTimeout(240_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, 'PYTHON');
  await openLesson(student, home);
  const probe = [
    'import js',
    'try:',
    '    c = js.document.cookie',
    'except Exception as e:',
    '    c = "ERR"',
    'try:',
    '    s = str(js.window.parent.document.title)',
    'except Exception as e:',
    '    s = "BLOCKED"',
    'print("cookie=[" + str(c) + "] parent=" + s)',
  ].join('\n');
  await typeCode(student, probe);
  await student.getByRole('button', { name: 'Chạy', exact: true }).click();
  // Origin mờ: đọc cookie ném SecurityError và không chạm được trang cha.
  await expect(student.getByRole('list', { name: 'Các test' })).toContainText(/Đầu ra của em/, { timeout: 120_000 });
  await expect(student.getByText('cookie=[ERR] parent=BLOCKED').first()).toBeVisible({ timeout: 5_000 });
});

test('Nhờ AI tìm lỗi: ẩn khi tắt, bật thì giải thích lỗi và chỉ dòng, dùng lượt miễn phí, không có lời giải (B27)', async ({ page, browser }) => {
  test.setTimeout(240_000);
  const enabled = settingValue('ai.enabled');
  const debugSwitch = settingValue('ai.code_debug_enabled');
  setSetting('ai.enabled', 'true');
  setSetting('ai.code_debug_enabled', 'false');
  try {
    const { center, student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, 'JAVASCRIPT');
    grantAiCredit(center.slug, 5);
    await openLesson(student, home);
    await typeCode(student, 'console.log(undefinedVariable);');
    await student.getByRole('button', { name: 'Chạy', exact: true }).click();
    await expect(student.getByText('Đầu ra của em').first()).toBeVisible({ timeout: 60_000 });
    // Tính năng đang tắt: không có nút.
    await expect(student.getByRole('region', { name: 'Nhờ AI tìm lỗi' })).toHaveCount(0);

    // Bật công tắc riêng: trang tải lại trạng thái AI.
    setSetting('ai.code_debug_enabled', 'true');
    await student.reload();
    await expect(student.getByRole('textbox', { name: 'Ô soạn mã' })).toBeVisible({ timeout: 30_000 });
    await typeCode(student, 'console.log(undefinedVariable);');
    await student.getByRole('button', { name: 'Chạy', exact: true }).click();
    const panel = student.getByRole('region', { name: 'Nhờ AI tìm lỗi' });
    await expect(panel).toBeVisible({ timeout: 60_000 });
    await expect(panel.getByRole('status').filter({ hasText: 'Còn 10 lượt' })).toBeVisible();
    await panel.getByRole('button', { name: 'Nhờ AI tìm lỗi', exact: true }).click();
    await expect(panel.getByText('Xem dòng 1')).toBeVisible();
    await expect(panel.getByText(/Giả lập: em xem lại dòng 1/)).toBeVisible();
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    // Sửa mã thì lời giải thích cũ (về mã cũ) biến mất.
    await typeCode(student, 'console.log(1);');
    await student.getByRole('button', { name: 'Chạy', exact: true }).click();
    await expect(student.getByRole('region', { name: 'Nhờ AI tìm lỗi' }).getByText(/Giả lập/)).toHaveCount(0);
    // Lượt vừa rồi trừ vào lượt miễn phí, không đụng Kim cương.
    await expect(student.getByRole('region', { name: 'Nhờ AI tìm lỗi' }).getByRole('status').filter({ hasText: 'Còn 9 lượt' })).toBeVisible();
    await expect(student.getByText(/Đã dùng \d+ Kim cương/)).toHaveCount(0);
  } finally {
    setSetting('ai.enabled', enabled);
    setSetting('ai.code_debug_enabled', debugSwitch);
  }
});
