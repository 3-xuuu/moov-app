import { expect, test, type Page } from '@playwright/test';
import { grantAiCredit, resetRateLimits, setSetting, settingValue } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

async function wrongAnswer(student: Page, home: string, fresh = true) {
  if (fresh) {
    await student.goto(`${home}/map`);
    await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  }
  await student.getByRole('radio', { name: 'Green' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
}

test('gợi ý AI: sai câu thì hiện gợi ý, xin từng bậc', async ({ page, browser }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const { center, student, home } = await studentWithCourse(page, browser, 1, false, true);
    grantAiCredit(center.slug, 5);
    await wrongAnswer(student, home);

    const panel = student.getByRole('region', { name: 'Gợi ý từ Moov AI' });
    await expect(panel).toBeVisible();
    await panel.getByRole('button', { name: /Xin gợi ý/ }).click();
    await expect(panel.getByText('Gợi ý 1:')).toBeVisible();
    // Còn bậc kế tiếp: xin tiếp được gợi ý rõ hơn (đáp án đúng không bao giờ nằm trong gợi ý: api chặn).
    // Giữa hai lượt AI có thời gian chờ (ai.cooldown_seconds, mặc định 5 giây): hỏi liền thì báo đợi, đợi xong thì được gợi ý tiếp.
    await panel.getByRole('button', { name: /Gợi ý rõ hơn/ }).click();
    await expect(panel.getByRole('alert')).toContainText('Đợi một chút');
    await student.waitForTimeout(5500);
    await panel.getByRole('button', { name: /Gợi ý rõ hơn/ }).click();
    await expect(panel.getByText('Gợi ý 2:')).toBeVisible();
    // Làm lại bài rồi sai tiếp: gợi ý đã nhận (và đã trả credit) vẫn hiện, bước kế tiếp khớp server.
    await student.getByRole('button', { name: 'Làm lại' }).click();
    await wrongAnswer(student, home, false);
    const again = student.getByRole('region', { name: 'Gợi ý từ Moov AI' });
    await expect(again.getByText('Gợi ý 1:')).toBeVisible();
    await expect(again.getByText('Gợi ý 2:')).toBeVisible();
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('hết AI Credit: em nhờ bố mẹ, có link; phụ huynh mở link thấy gói và sang cổng thanh toán', async ({ page, browser }) => {
  const enabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
  try {
    const { student, home } = await studentWithCourse(page, browser, 1, false, true);
    await wrongAnswer(student, home);

    const panel = student.getByRole('region', { name: 'Gợi ý từ Moov AI' });
    await expect(panel.getByText('Hết AI Credit rồi')).toBeVisible();
    await panel.getByRole('button', { name: 'Nhờ bố mẹ nạp' }).click();
    const link = await panel.getByLabel('Link gửi bố mẹ').inputValue();
    expect(link).toContain('/pay/ai/');

    // Phụ huynh (không đăng nhập) mở link.
    const parent = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
    await parent.route('https://sandbox.vnpayment.vn/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>VNPAY sandbox (e2e)</h1>' }));
    await parent.goto(link.replace(/^https?:\/\/[^/]+/, 'http://app.localhost:3000'));
    await expect(parent.getByRole('heading', { name: 'Nạp AI Credit cho con' })).toBeVisible();
    await expect(parent.getByText('AI Credit', { exact: true })).toBeVisible();
    await parent.getByRole('button', { name: 'Thanh toán' }).click();
    await expect(parent.getByRole('heading', { name: 'VNPAY sandbox (e2e)' })).toBeVisible();
  } finally {
    setSetting('ai.enabled', enabled);
  }
});

test('khi AI chưa bật thì không có nút gợi ý', async ({ page, browser }) => {
  const { student, home } = await studentWithCourse(page, browser, 1, false, true);
  await wrongAnswer(student, home);
  await expect(student.getByRole('button', { name: 'Làm lại' })).toBeVisible();
  await expect(student.getByRole('region', { name: 'Gợi ý từ Moov AI' })).toHaveCount(0);
});
