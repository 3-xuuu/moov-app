import { expect, test, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, resetRateLimits } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

// Chuỗi gài trong lời giải: nếu nó xuất hiện trong JSON bài học trước khi nộp là đã lộ đáp án (AGENTS.md, quy tắc 6).
const SECRET = 'GIAI-THICH-BI-MAT';

/** Soạn khoá 1 module, 1 bài học, đủ 7 loại bài qua API (giao diện soạn bài tập chưa có) rồi xuất bản. Trả id khoá. */
async function publishCourseWithEveryActivity(page: Page): Promise<string> {
  const origin = new URL(page.url()).origin;
  const headers = { Origin: origin };
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };

  const course = await post('/courses', { title: 'Cambridge Starters' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  const lessonId: string = tree.modules[0].lessons[0].id;

  const activities = [
    {
      type: 'CONTENT',
      title: 'Đọc',
      content: {
        blocks: [
          { type: 'TEXT', markdown: 'Xin chào các bạn' },
          // Một dấu $ là chữ thường (giá tiền), và xuống dòng đơn được giữ.
          { type: 'TEXT', markdown: 'Giá 5$ hoặc 10$.\nDòng thứ hai.' },
          // Markdown, công thức và nội dung thù địch (HTML thô, ảnh, link javascript:, \\href của KaTeX) cùng một khối.
          { type: 'TEXT', markdown: '**Đậm** và $$x^2$$\n\n- mục một\n- mục hai\n\n<img src=x onerror="window.__xss=1"> [bấm](javascript:window.__xss=2) ![ảnh](https://example.com/a.png) [rel](//attacker.example/x) [abs](/api/student/auth/logout) $$\\href{javascript:window.__xss=3}{click}$$' },
          { type: 'GRAPH', expressions: ['x^2', 'sin(pi*x)', 'ln(x+6)', 'e^(x/5)'], xMin: -5, xMax: 5, yMin: -5, yMax: 25 },
        ],
      },
    },
    { type: 'FLASHCARD', title: 'Thẻ từ', content: { cards: [{ front: 'cat', back: 'con mèo' }, { front: 'dog', back: 'con chó' }] } },
    {
      type: 'MCQ',
      title: 'Trắc nghiệm',
      content: {
        prompt: [{ type: 'TEXT', markdown: 'Con mèo tiếng Anh là gì?' }],
        options: [
          { id: 'a', text: 'cat', correct: true },
          { id: 'b', text: 'dog', correct: false },
        ],
        multiple: false,
        explanation: SECRET,
      },
    },
    { type: 'FILL_BLANK', title: 'Điền từ', content: { text: 'I {{1}} a student.', blanks: [{ answers: ['am'], caseSensitive: false }], explanation: SECRET } },
    {
      type: 'MATCH',
      title: 'Nối cặp',
      content: {
        pairs: [
          { id: 'a', left: 'dog', right: 'chó' },
          { id: 'b', left: 'cat', right: 'mèo' },
        ],
        explanation: SECRET,
      },
    },
    {
      type: 'ORDER',
      title: 'Sắp xếp',
      content: {
        items: [
          { id: 'a', text: 'Một' },
          { id: 'b', text: 'Hai' },
          { id: 'c', text: 'Ba' },
        ],
        explanation: SECRET,
      },
    },
    { type: 'NUMERIC', title: 'Tính', content: { prompt: [{ type: 'TEXT', markdown: '2 + 3 = ?' }], answer: 5, tolerance: 0, explanation: SECRET } },
  ];
  for (const activity of activities) await post(`/courses/${course.id}/lessons/${lessonId}/activities`, activity);
  await post(`/courses/${course.id}/publish`, {});
  return course.id;
}

test('học sinh làm đủ 7 loại bài, điểm lưu đúng, đáp án không lộ trước khi nộp', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const courseId = await publishCourseWithEveryActivity(page);

  const origin = new URL(page.url()).origin;
  const batch = await page.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() },
  });
  expect(batch.ok()).toBeTruthy();
  const [code] = availableCodes(center.slug);

  // ── Học sinh: đăng nhập, kích hoạt ──
  const email = `${unique('hs')}@example.com`;
  const context = await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? { width: 390, height: 844 } });
  const student = await context.newPage();
  // CSP: không có vi phạm nào trong cả luồng (script bị chặn, ảnh/audio/iframe sai nguồn đều hiện ở console).
  const violations: string[] = [];
  student.on('console', (message) => {
    if (message.text().includes('Content Security Policy')) violations.push(message.text());
  });
  await student.goto(`http://${center.slug}.app.localhost:3000/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(student.getByRole('heading', { name: 'Mở khoá thành công!' })).toBeVisible();

  // ── Giới thiệu khoá vừa kích hoạt trước khi mở bản đồ ──
  await student.getByRole('link', { name: 'Vào thế giới' }).click();
  await expect(student.getByRole('heading', { name: 'Cambridge Starters', level: 1 })).toBeVisible();
  await expect(student.getByRole('heading', { name: /^Hành trình \d+ chặng/ })).toBeVisible();
  await expect(student.getByRole('heading', { name: 'Dự án chấm tự động' })).toBeVisible();
  await expect(student.getByRole('link', { name: 'Bắt đầu học' })).toHaveCount(0);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  const csp = (await student.request.get(student.url())).headers()['content-security-policy'];
  expect(csp).toContain("frame-ancestors 'none'");
  expect(csp).not.toContain("script-src 'self' 'unsafe-inline'");
  await expect(student.getByText(/0\/7 bài tập/).locator('visible=true').first()).toBeVisible();

  // JSON bài học gửi cho học sinh không chứa đáp án hay lời giải.
  const lessonResponse = student.waitForResponse((res) => /\/lessons\/[0-9a-f-]+$/.test(res.url()) && res.request().method() === 'GET');
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  const lessonBody = await (await lessonResponse).text();
  expect(lessonBody).not.toContain(SECRET);
  expect(lessonBody).not.toContain('"correct"');

  // 1. CONTENT
  await expect(student.getByText('Xin chào các bạn')).toBeVisible();
  // Markdown, KaTeX và đồ thị hiện ra; nội dung thù địch chỉ là chữ vô hại.
  await expect(student.getByText('Giá 5$ hoặc 10$.')).toBeVisible();
  await expect(student.locator('p', { hasText: 'Dòng thứ hai.' }).first()).toHaveCSS('white-space', 'pre-line');
  await expect(student.locator('strong', { hasText: 'Đậm' })).toBeVisible();
  await expect(student.locator('.katex').first()).toBeVisible();
  await expect(student.locator('li', { hasText: 'mục hai' })).toBeVisible();
  await expect(student.locator('svg.function-plot')).toBeVisible();
  // pi, e và ln được api nhận nên phải vẽ được (function-plot chỉ có PI, E, log): không có câu báo lỗi.
  await expect(student.getByText('Không vẽ được đồ thị này.')).toHaveCount(0);
  await expect(student.locator('img[src="x"]')).toHaveCount(0);
  await expect(student.locator('img[src^="https://example.com"]')).toHaveCount(0);
  await expect(student.locator('a[href^="javascript:"]')).toHaveCount(0);
  // Link tương đối và theo giao thức tương đối bị bỏ: chỉ http, https, mailto.
  await expect(student.locator('a[href^="//"], a[href^="/api"]')).toHaveCount(0);
  await expect(student.locator('a', { hasText: 'bấm' })).toHaveCount(0);
  await student.waitForTimeout(500);
  expect(await student.evaluate(() => (window as unknown as { __xss?: number }).__xss)).toBeUndefined();
  await student.getByRole('button', { name: 'Đã xong, tiếp tục' }).click();
  await student.getByRole('button', { name: 'Tiếp tục' }).click();

  // 2. FLASHCARD
  await expect(student.getByText('Thẻ 1/2')).toBeVisible();
  // Nhiều thẻ: chỉ xong khi đã tới thẻ cuối.
  await expect(student.getByRole('button', { name: 'Đã xong, tiếp tục' })).toBeDisabled();
  await student.getByRole('button', { name: 'Bấm để xem mặt sau' }).first().click();
  await expect(student.getByText('con mèo')).toBeVisible();
  await student.getByRole('button', { name: 'Thẻ sau' }).click();
  await expect(student.getByText('Thẻ 2/2')).toBeVisible();
  await student.getByRole('button', { name: 'Đã xong, tiếp tục' }).click();

  // Thoát giữa chừng rồi vào lại: tiếp tục ở bài tập chưa làm (cờ đã làm trong cache bài học được cập nhật sau mỗi lần nộp).
  await student.getByRole('link', { name: 'Bản đồ', exact: true }).click();
  await expect(student.getByText(/2\/7 bài tập/).locator('visible=true').first()).toBeVisible();
  await student.getByRole('link', { name: 'Học tiếp' }).click();
  await expect(student.getByText('Câu 3/7').locator('visible=true').first()).toBeVisible();

  // 3. MCQ: chọn sai trước, thấy đáp án đúng và lời giải; làm lại chọn đúng, không tính thêm điểm.
  await expect(student.getByText('Con mèo tiếng Anh là gì?')).toBeVisible();
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeDisabled();
  await student.getByRole('radio', { name: 'dog' }).click();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chưa đúng' })).toBeVisible();
  await expect(student.getByText(SECRET)).toBeVisible();
  await student.getByRole('button', { name: 'Làm lại' }).click();
  await student.getByRole('radio', { name: 'cat' }).click();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
  await expect(student.getByText('Lần làm lại không tính thêm điểm')).toBeVisible();
  await student.getByRole('button', { name: 'Tiếp tục' }).click();

  // 4. FILL_BLANK
  await student.getByLabel('Chỗ trống 1').fill('am');
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
  await student.getByRole('button', { name: 'Tiếp tục' }).click();

  // 5. MATCH: nối bằng chạm, không kéo.
  const lefts = student.getByRole('group', { name: 'Cột bên trái' });
  const rights = student.getByRole('group', { name: 'Cột bên phải' });
  await lefts.getByRole('button', { name: /^dog/ }).click();
  await rights.getByRole('button', { name: 'chó' }).click();
  await expect(student.getByRole('button', { name: 'Kiểm tra đáp án' })).toBeDisabled();
  await lefts.getByRole('button', { name: /^cat/ }).click();
  await rights.getByRole('button', { name: 'mèo' }).click();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
  await student.getByRole('button', { name: 'Tiếp tục' }).click();

  // 6. ORDER: thứ tự phát ra là ngẫu nhiên, nên chỉ kiểm tra nút đổi chỗ hoạt động và nộp được.
  await student.getByRole('button', { name: /^Đưa xuống: / }).first().click();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: /Chính xác|Gần đúng rồi|Chưa đúng/ })).toBeVisible();
  await student.getByRole('button', { name: 'Tiếp tục' }).click();

  // 7. NUMERIC
  await student.getByLabel('Đáp số').fill('5');
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
  await student.getByRole('button', { name: 'Hoàn thành bài học' }).click();

  // ── Kết quả ──
  await expect(student.getByRole('heading', { name: 'Hoàn thành bài học!' })).toBeVisible();
  await student.getByRole('link', { name: 'Về bản đồ' }).click();
  await expect(student.getByText(/7\/7 bài tập/).locator('visible=true').first()).toBeVisible();
  // Bản đồ khoá: bài duy nhất đã xong, tiến độ khoá 1/1 bài (thanh ở bảng bên phải hoặc thẻ trên của điện thoại).
  // Máy tính: thanh tiến độ nằm trong bảng "Khoá học" của đường mòn (mở bằng nút); điện thoại: ở thẻ trên.
  const wide = (student.viewportSize()?.width ?? 0) >= 1024;
  if (wide) await student.getByRole('button', { name: 'Khoá học' }).click();
  await expect(student.getByRole('progressbar', { name: 'Tiến độ khoá học' })).toHaveAttribute('aria-valuenow', '1');
  if (wide) await student.keyboard.press('Escape');
  await expect(student.getByRole('button', { name: /Bài 1: .*đã xong/ })).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  expect(violations).toEqual([]);
  await context.close();
});
