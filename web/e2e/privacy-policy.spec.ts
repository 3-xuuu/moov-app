import { expect, test } from '@playwright/test';
import { latestOtp, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter, unique } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const noSideScroll = () => document.documentElement.scrollWidth <= window.innerWidth;

/** Chính sách bảo mật riêng của trung tâm (V183): ô đồng ý lúc nhập mã dẫn tới Moov App, tới văn bản hoặc tới link của trung tâm. */
test('chính sách bảo mật của trung tâm: soạn văn bản, đổi sang link, gỡ; ô đồng ý của học sinh dẫn đúng chỗ', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const center = await ownerOfNewCenter(page);
  await page.goto(adminUrl(center.slug, '/branding'));
  const origin = new URL(page.url()).origin;
  const moov = origin.replace(`${center.slug}.`, '');

  // Chưa đặt: câu đồng ý nêu chính sách của Moov App. Bấm link không đánh dấu ô.
  const email = `${unique('hs')}@example.com`;
  const context = await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? undefined });
  const student = await context.newPage();
  await student.goto(`${origin}/activate`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  const tick = student.getByRole('checkbox', { name: /Tôi đồng ý/ });
  await expect(tick).toBeVisible();
  await expect(student.getByRole('link', { name: 'Điều khoản sử dụng' })).toHaveAttribute('href', `${moov}/terms`);
  const privacy = student.getByRole('link', { name: /Chính sách bảo mật/ });
  await expect(privacy).toHaveAttribute('href', `${moov}/privacy`);
  const [opened] = await Promise.all([context.waitForEvent('page'), privacy.click()]);
  await expect(opened.getByRole('heading', { name: 'Chính sách bảo mật', exact: true })).toBeVisible();
  await opened.close();
  await expect(tick).not.toBeChecked();
  expect((await student.request.get(`${origin}/privacy-policy`)).status()).toBe(404);

  // Soạn văn bản: trang công khai hiện đúng chữ, thẻ HTML không lưu được.
  const section = page.locator('#privacy-policy');
  await section.getByLabel('Soạn văn bản').check();
  const text = section.getByLabel('Nội dung chính sách');
  await text.fill('Có <b>thẻ</b>');
  await expect(section.getByRole('button', { name: 'Lưu chính sách' })).toBeDisabled();
  await text.fill('Trung tâm chỉ giữ email và kết quả học.\n\nPhụ huynh có thể yêu cầu xoá dữ liệu bất cứ lúc nào.');
  await section.getByRole('button', { name: 'Lưu chính sách' }).click();
  await expect(section.getByRole('status')).toHaveText('Đã lưu');
  expect(await page.evaluate(noSideScroll)).toBe(true);
  await student.reload();
  await expect(privacy).toHaveText(`Chính sách bảo mật của ${center.name}`);
  const [policyPage] = await Promise.all([context.waitForEvent('page'), privacy.click()]);
  await expect(policyPage).toHaveURL(`${origin}/privacy-policy`);
  await expect(policyPage.getByText('Phụ huynh có thể yêu cầu xoá dữ liệu bất cứ lúc nào.')).toBeVisible();
  expect(await policyPage.evaluate(noSideScroll)).toBe(true);
  await policyPage.close();

  // Đổi sang link rồi gỡ.
  await section.getByLabel('Dùng link').check();
  await section.getByLabel('Link chính sách').fill('https://example.com/bao-mat');
  await section.getByRole('button', { name: 'Lưu chính sách' }).click();
  await expect(section.getByRole('status')).toHaveText('Đã lưu');
  await student.reload();
  await expect(privacy).toHaveAttribute('href', 'https://example.com/bao-mat');
  page.once('dialog', (dialog) => dialog.accept());
  await section.getByRole('button', { name: 'Gỡ chính sách' }).click();
  await expect(section.getByRole('status')).toHaveText('Đã gỡ');
  await student.reload();
  await expect(privacy).toHaveAttribute('href', `${moov}/privacy`);
  await context.close();
});
