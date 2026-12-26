import { expect, test, type Page } from '@playwright/test';
import { grantAiCredit, resetRateLimits, setSetting, settingValue } from './devDb';
import { studentWithCourse } from './studentFlow';
import { payViaIpn } from './vnpay';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Khung gợi ý ẩn tới khi bấm nút bóng đèn (Nhóm 14, U1). */
async function openHints(student: Page) {
  const panel = student.getByRole('region', { name: 'Gợi ý từ Moov AI' });
  await expect(panel).toHaveCount(0);
  await student.getByRole('button', { name: /^(Gợi ý|Cần gợi ý\?)/ }).click();
  await expect(panel).toBeVisible();
  return panel;
}

async function wrongAnswer(student: Page, home: string, fresh = true) {
  if (fresh) {
    // Nút trên bản đồ chuyển động liên tục nên click thường không bao giờ thấy nó đứng yên.
    await student.goto(`${home}/map`);
    await student.getByRole('link', { name: 'Bắt đầu học' }).dispatchEvent('click');
  }
  await student.getByRole('radio', { name: 'Green' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
}

test('gợi ý AI: khung ẩn tới khi bấm, xin từng bậc', async ({ page, browser }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const { center, student, home } = await studentWithCourse(page, browser, 1, false, true);
    grantAiCredit(center.slug, 5);
    await wrongAnswer(student, home);

    // Sai câu: khung KHÔNG tự bung, nút chỉ nhắc.
    await expect(student.getByRole('button', { name: /^Cần gợi ý\?/ })).toBeVisible();
    const panel = await openHints(student);
    await panel.getByRole('button', { name: 'Gợi ý cho em' }).click();
    await expect(panel.getByText('Gợi ý 1', { exact: true })).toBeVisible();
    // Bậc chưa mở hiện thẻ xám có ổ khoá. Còn lượt miễn phí: chỉ báo số lượt, không nói Kim cương.
    await expect(panel.getByText('Bước 2')).toBeVisible();
    await expect(panel.getByRole('status').filter({ hasText: /^Còn \d+ lượt$/ })).toBeVisible();
    await expect(panel.getByText(/Đã dùng \d+ Kim cương/)).toHaveCount(0);
    // Giữa hai lượt AI có thời gian chờ (ai.cooldown_seconds, mặc định 5 giây): nút khoá và vòng đếm ngược báo trước (api vẫn là bên chặn).
    const next = panel.getByRole('button', { name: /Gợi ý tiếp/ });
    await expect(next).toBeDisabled();
    await expect(panel.getByRole('timer')).toBeVisible();
    // Còn bậc kế tiếp: hết thời gian chờ thì xin tiếp được gợi ý rõ hơn (đáp án đúng không bao giờ nằm trong gợi ý: api chặn).
    await expect(next).toBeEnabled({ timeout: 10_000 });
    await expect(panel.getByRole('timer')).toHaveCount(0);
    // Esc đóng được cả khi tiêu điểm đang ở TRONG khung (khung vẽ bằng portal nên phím không tự đi lên thẻ bao ngoài).
    await next.focus();
    await student.keyboard.press('Escape');
    await expect(panel).toBeHidden();
    await student.getByRole('button', { name: /đã nhận 1 gợi ý/ }).click();
    await next.click();
    await expect(panel.getByText('Gợi ý 2', { exact: true })).toBeVisible();
    // Xoay máy qua mốc 1024px khi khung đang mở: cùng một khung dời chỗ, đồng hồ chờ còn nguyên.
    const size = student.viewportSize()!;
    await expect(panel.getByRole('timer')).toBeVisible();
    await student.setViewportSize(size.width < 1024 ? { width: 1180, height: 820 } : { width: 820, height: 1180 });
    await expect(panel.getByText('Gợi ý 2', { exact: true })).toBeVisible();
    await expect(panel.getByRole('timer')).toBeVisible();
    await student.setViewportSize(size);
    // Đóng rồi mở lại: gợi ý và đồng hồ chờ còn nguyên, nút đếm số gợi ý đã nhận và giữ tiêu điểm.
    await student.getByRole('button', { name: 'Đóng gợi ý' }).click();
    await expect(panel).toBeHidden();
    const bulb = student.getByRole('button', { name: /đã nhận 2 gợi ý/ });
    await expect(bulb).toBeFocused();
    await bulb.click();
    await expect(panel.getByText('Gợi ý 2', { exact: true })).toBeVisible();
    await student.keyboard.press('Escape');
    await expect(panel).toBeHidden();
    // Làm lại bài rồi sai tiếp: gợi ý đã nhận vẫn hiện, bước kế tiếp khớp server.
    await student.getByRole('button', { name: 'Làm lại' }).click();
    await wrongAnswer(student, home, false);
    const again = await openHints(student);
    await expect(again.getByText('Gợi ý 1', { exact: true })).toBeVisible();
    await expect(again.getByText('Gợi ý 2', { exact: true })).toBeVisible();
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('gợi ý AI ở bài sắp xếp: có nút ngay, xin được khi chưa nộp', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const { center, student, home, courseId } = await studentWithCourse(page, browser, 1, false, true);
    grantAiCredit(center.slug, 5);
    const origin = new URL(page.url()).origin;
    const tree = await (await page.request.get(`${origin}/api/admin/courses/${courseId}`)).json();
    const added = await page.request.post(`${origin}/api/admin/courses/${courseId}/lessons/${tree.modules[0].lessons[0].id}/activities`, { headers: { Origin: origin },
      data: { type: 'ORDER', title: 'Rửa tay', hintEnabled: true, content: { items: [{ id: 'a', text: 'Mở vòi' }, { id: 'b', text: 'Xoa xà phòng' }, { id: 'c', text: 'Lau khô' }] } } });
    expect(added.ok(), await added.text()).toBeTruthy();
    const published = await page.request.post(`${origin}/api/admin/courses/${courseId}/publish`, { headers: { Origin: origin }, data: {} });
    expect(published.ok(), await published.text()).toBeTruthy();

    await student.goto(`${home}/map`);
    await student.getByRole('link', { name: 'Bắt đầu học' }).dispatchEvent('click');
    await student.getByRole('radio', { name: 'Blue' }).check();
    await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
    await student.getByRole('button', { name: /Tiếp tục/ }).click();

    const panel = await openHints(student);
    await panel.getByRole('button', { name: 'Gợi ý cho em' }).click();
    await expect(panel.getByText('Gợi ý 1', { exact: true })).toBeVisible();
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('hết lượt và hết Kim cương: em nhờ bố mẹ, có link; phụ huynh mở link thấy gói và sang cổng thanh toán', async ({ page, browser }) => {
  const enabled = settingValue('ai.enabled');
  const pool = settingValue('ai.free_turns_per_code');
  setSetting('ai.enabled', 'true');
  setSetting('ai.free_turns_per_code', '0');
  try {
    const { student, home } = await studentWithCourse(page, browser, 1, false, true);
    await wrongAnswer(student, home);

    const hints = await openHints(student);
    await hints.getByRole('button', { name: 'Gợi ý cho em · 1 Kim cương' }).click();
    const panel = student.getByRole('dialog', { name: 'Em đã dùng hết lượt AI miễn phí của khoá' });
    await panel.getByRole('button', { name: 'Nhờ bố mẹ' }).click();
    const link = await panel.getByLabel('Link gửi bố mẹ').inputValue();
    expect(link).toContain('/pay/ai/');
    // Hai cách nữa để chuyển cho bố mẹ: mã QR (vẽ ở máy em) và Gửi (máy không có chia sẻ thì chép link).
    await panel.getByRole('button', { name: 'Hiện mã QR' }).click();
    await expect(panel.getByRole('img', { name: 'Mã QR của link nạp Kim cương' })).toBeVisible();
    await expect(async () => {
      expect(await panel.getByRole('img', { name: 'Mã QR của link nạp Kim cương' }).getAttribute('src')).toMatch(/^data:image\/png;base64,/);
    }).toPass();
    // Điện thoại có chia sẻ của máy (Zalo...): giả `navigator.share` để kiểm nội dung gửi đi (Chromium headless không có bảng chia sẻ).
    await student.evaluate(() => {
      Object.defineProperty(navigator, 'share', { configurable: true, value: async (data: unknown) => ((window as unknown as { __shared?: unknown }).__shared = data) });
    });
    await panel.getByRole('button', { name: 'Gửi cho bố mẹ' }).click();
    const shared = (await student.evaluate(() => (window as unknown as { __shared?: { url?: string; title?: string } }).__shared)) ?? {};
    expect(shared.url).toBe(link);
    expect(shared.title).toBe('Xin bố mẹ nạp Kim cương');

    // Phụ huynh (không đăng nhập) mở link.
    const parent = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
    await parent.route('https://sandbox.vnpayment.vn/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>VNPAY sandbox (e2e)</h1>' }));
    await parent.goto(link.replace(/^https?:\/\/[^/]+/, 'http://app.localhost:3000'));
    await expect(parent.getByRole('heading', { name: 'Nạp Kim cương cho con' })).toBeVisible();
    await expect(parent.getByText('Kim cương', { exact: true })).toBeVisible();
    await parent.getByRole('button', { name: 'Thanh toán' }).click();
    await expect(parent.getByRole('heading', { name: 'VNPAY sandbox (e2e)' })).toBeVisible();

    // VNPAY báo thanh toán xong (IPN) rồi đưa phụ huynh về trang kết quả: có biên nhận (mã đơn, số Kim cương, số tiền thật, cổng và giờ thanh toán).
    const orderId = await payViaIpn(parent.request, parent.url());
    await parent.goto(`http://app.localhost:3000/payments/ai/${orderId}`);
    await expect(parent.getByText(/Đã nhận thanh toán/)).toBeVisible();
    const receipt = parent.getByRole('region', { name: 'Biên nhận' });
    await expect(receipt).toContainText(orderId.slice(0, 8).toUpperCase());
    await expect(receipt).toContainText(/\d[\d.\s]*₫/);
    await expect(receipt).toContainText('VNPAY');
    await expect(receipt.getByText('Thanh toán lúc')).toBeVisible();
  } finally {
    setSetting('ai.free_turns_per_code', pool);
    setSetting('ai.enabled', enabled);
  }
});

test('khi AI chưa bật thì không có nút gợi ý', async ({ page, browser }) => {
  // Tự tắt rồi trả lại: không dựa vào giá trị mặc định (một lần chạy bị cắt giữa ca bật AI để lại `true` trong DB dev).
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'false');
  try {
    const { student, home } = await studentWithCourse(page, browser, 1, false, true);
    await wrongAnswer(student, home);
    await expect(student.getByRole('button', { name: 'Làm lại' })).toBeVisible();
    await expect(student.getByRole('button', { name: /gợi ý/i })).toHaveCount(0);
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('nút "+" cạnh số Kim cương ở thanh trên mở hộp "Xin bố mẹ" (máy tính)', async ({ page, browser, isMobile }) => {
  test.skip(isMobile, 'Điện thoại không có chip Kim cương ở thanh trên (Figma V3-07)');
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const { center, student, home } = await studentWithCourse(page, browser, 1);
    grantAiCredit(center.slug, 3);
    await student.goto(home);
    await student.getByRole('button', { name: 'Xin bố mẹ nạp Kim cương' }).click();
    const dialog = student.getByRole('dialog', { name: 'Xin bố mẹ nạp Kim cương' });
    await dialog.getByRole('button', { name: 'Nhờ bố mẹ nạp' }).click();
    expect(await dialog.getByLabel('Link gửi bố mẹ').inputValue()).toContain('/pay/ai/');
    await dialog.getByRole('button', { name: 'Đóng' }).click();
    await expect(dialog).toHaveCount(0);
  } finally {
    setSetting('ai.enabled', enabled);
  }
});
