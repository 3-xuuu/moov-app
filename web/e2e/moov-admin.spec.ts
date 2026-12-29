import { expect, test, type Page } from '@playwright/test';
import { blockForMinTopup, draftCourse, exemptFromMinTopup, pendingTopup, resetRateLimits, setSetting, settingValue } from './devDb';
import { openCenterAsMoovAdmin, ownerOfNewCenter, registerCenter, signInAsMoovAdmin } from './helpers';

test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

/** Mở một mục menu: trên điện thoại phải mở menu trước. */
async function openNav(page: Page, isMobile: boolean, name: string) {
  if (isMobile) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('navigation').getByRole('link', { name, exact: true }).click();
}

test('Moov admin tìm trung tâm, cộng credit, số dư và sổ đúng; trừ quá số dư bị từ chối', async ({ page, browser, isMobile }) => {
  const center = await registerCenter(await (await browser.newContext({ locale: 'vi-VN' })).newPage());
  await signInAsMoovAdmin(page);
  await openCenterAsMoovAdmin(page, center);

  const credit = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Cộng / trừ code tay' }) });
  await credit.getByLabel('Số code').fill('50');
  // Form nói rõ trung tâm thấy lý do (chủ dự án chốt 15/11).
  await expect(credit.getByText('Trung tâm thấy lý do này trong sổ code của họ', { exact: false })).toBeVisible();
  await credit.getByLabel('Lý do (bắt buộc, lưu vào sổ)').fill('Tặng trung tâm pilot');
  await credit.getByRole('button', { name: 'Cộng 50 code' }).click();
  await expect(credit.getByText('Đã ghi +50 code. Số dư mới: 50.')).toBeVisible();
  const ledgerRow = page.getByRole('row').filter({ hasText: 'Moov cộng tay · Tặng trung tâm pilot' });
  await expect(ledgerRow).toContainText('+50');
  // Moov admin thấy cả tên nhân sự Moov ở cột người thao tác (trung tâm thì chỉ thấy "Moov").
  if (!isMobile) await expect(ledgerRow.locator('td').last()).not.toHaveText('—');

  await credit.locator('label').filter({ hasText: 'Trừ' }).click();
  await expect(credit.getByRole('radio', { name: 'Trừ' })).toBeChecked();
  await credit.getByLabel('Số code').fill('80');
  await credit.getByLabel('Lý do (bắt buộc, lưu vào sổ)').fill('Trừ thử quá số dư');
  await credit.getByRole('button', { name: 'Trừ 80 code' }).click();
  await expect(credit.getByText('Số dư không đủ để trừ chừng này code.')).toBeVisible();

  await openNav(page, isMobile, 'Nhật ký thao tác');
  await expect(page.getByRole('heading', { level: 1, name: 'Nhật ký thao tác' })).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'Cộng trừ code tay' }).first()).toBeVisible();
});

test('Moov admin đổi trạng thái trung tâm, bắt buộc ghi lý do', async ({ page, browser }) => {
  const center = await registerCenter(await (await browser.newContext({ locale: 'vi-VN' })).newPage());
  await signInAsMoovAdmin(page);
  await openCenterAsMoovAdmin(page, center);

  const state = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Trạng thái trung tâm' }) });
  await expect(state.getByRole('button', { name: 'Lưu trạng thái' })).toBeDisabled();
  await state.getByRole('radio', { name: /Tạm ngưng/ }).check();
  await state.getByLabel('Lý do', { exact: true }).fill('Chậm thanh toán');
  await state.getByRole('button', { name: 'Lưu trạng thái' }).click();

  await expect(state.getByText('Đã lưu.', { exact: true })).toBeVisible();
  await expect(page.getByText('Tạm ngưng', { exact: true }).first()).toBeVisible();
  await expect(state.getByRole('radio', { name: /Tạm ngưng/ })).toBeChecked();
});

test('Moov admin thấy trung tâm quá hạn nạp tối thiểu ở Tổng quan, mở ra và miễn mức nạp', async ({ page, browser }) => {
  const center = await registerCenter(await (await browser.newContext({ locale: 'vi-VN' })).newPage());
  const original = settingValue('min_topup');
  setSetting('min_topup', '{"period": "MONTH", "credits": 50, "grace_days": 30}');
  try {
    // Danh sách chỉ hiện 8 trung tâm, quá hạn lâu nhất trước, và DB dev giữ trung tâm của các lượt e2e cũ: đẩy ngày tạo về
    // 10 năm trước để kỳ thiếu đầu tiên của trung tâm này là cũ nhất.
    blockForMinTopup(center.slug, 3650);
    await signInAsMoovAdmin(page);
    await expect(page.getByRole('heading', { name: 'Trung tâm đang hoạt động' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Tiền trung tâm nạp theo tháng (VND)' })).toBeVisible();

    const watch = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Sắp quá hạn nạp tối thiểu' }) });
    const row = watch.getByRole('listitem').filter({ hasText: center.name });
    await expect(row).toContainText(/Quá [\d.]+ ngày/);
    await expect(row).toContainText(/Thiếu [\d.]+ code/);
    await row.getByRole('link', { name: `Mở trung tâm ${center.name}` }).click();
    await expect(page.getByRole('heading', { level: 1, name: center.name })).toBeVisible();

    const state = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Trạng thái trung tâm' }) });
    await expect(state.getByText('Nút Tạo mã đang bị khoá.', { exact: false })).toBeVisible();
    await state.getByRole('switch', { name: 'Miễn mức nạp tối thiểu' }).check();
    await state.getByLabel('Lý do', { exact: true }).fill('Trung tâm pilot theo hợp đồng');
    await state.getByRole('button', { name: 'Lưu trạng thái' }).click();
    await expect(state.getByText('Đã lưu.', { exact: true })).toBeVisible();
    await expect(state.getByText('Đang miễn: không bị khoá nút Tạo mã vì nạp thiếu.')).toBeVisible();
    await expect(page.getByText('Miễn mức nạp', { exact: true })).toBeVisible();

    // Được miễn thì rời danh sách sắp quá hạn.
    await page.goto('/moov-admin');
    await expect(page.getByRole('heading', { name: 'Sắp quá hạn nạp tối thiểu' })).toBeVisible();
    await expect(page.getByRole('listitem').filter({ hasText: center.name })).toHaveCount(0);
  } finally {
    exemptFromMinTopup(center.slug);
    setSetting('min_topup', original);
  }
});

test('Moov admin đối soát tay một đơn nạp đang chờ của trung tâm', async ({ page, browser, isMobile }) => {
  const center = await registerCenter(await (await browser.newContext({ locale: 'vi-VN' })).newPage());
  pendingTopup(center.slug, 200);
  await signInAsMoovAdmin(page);
  await openCenterAsMoovAdmin(page, center);

  await page.getByRole('link', { name: 'Đơn nạp của trung tâm' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Đơn nạp' })).toBeVisible();
  await expect(page.getByText(`Trung tâm: ${center.name}`)).toBeVisible();
  await expect(page.getByText('1–1 / 1 đơn')).toBeVisible();
  const order = isMobile ? page.getByRole('listitem').filter({ hasText: center.name }) : page.getByRole('row').filter({ hasText: center.name });
  await expect(order).toContainText('Đang chờ');
  await expect(order).toContainText('Chưa hỏi');
  // Nhật ký có lượt đối soát tay (api ghi payment.reconcile); cột "Job hỏi VNPAY lần cuối" chỉ là của job.

  await order.getByRole('button', { name: /^Đối soát đơn [0-9A-F]{8}$/ }).click();
  // Dev trỏ sandbox với merchant giả: VNPAY không trả kết quả tin được, đơn vẫn chờ. Hỏi mạng tối đa khoảng 13 giây.
  await expect(page.getByRole('status').filter({ hasText: /^Đơn [0-9A-F]{8}:/ })).toBeVisible({ timeout: 30_000 });

  await page.getByRole('button', { name: 'Bỏ lọc trung tâm' }).click();
  await expect(page.getByText(`Trung tâm: ${center.name}`)).toHaveCount(0);
});

test('Moov admin gỡ một khoá học vì khiếu nại, phải xác nhận và ghi lý do', async ({ page, browser }) => {
  const center = await registerCenter(await (await browser.newContext({ locale: 'vi-VN' })).newPage());
  const title = `Khoá bị khiếu nại ${center.slug}`;
  draftCourse(center.slug, title);
  await signInAsMoovAdmin(page);
  await openCenterAsMoovAdmin(page, center);

  const content = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Nội dung' }) });
  const row = content.getByRole('listitem').filter({ hasText: title });
  await expect(row).toContainText('Chưa xuất bản');
  await row.getByRole('button', { name: `Gỡ khoá: ${title}` }).click();
  await expect(row.getByText('học sinh không mở được khoá nữa', { exact: false })).toBeVisible();
  // Huỷ thì không gỡ gì.
  await row.getByRole('button', { name: 'Huỷ' }).click();
  await row.getByRole('button', { name: `Gỡ khoá: ${title}` }).click();
  await row.getByLabel('Lý do gỡ').fill('Vi phạm bản quyền');
  await row.getByRole('button', { name: 'Gỡ hẳn' }).click();
  await expect(row.getByText(/^Đã gỡ \d{2}\/\d{2}\/\d{4}$/)).toBeVisible();
  await expect(row.getByRole('button', { name: `Gỡ khoá: ${title}` })).toHaveCount(0);

  await content.getByRole('button', { name: 'Ảnh và audio' }).click();
  await expect(content.getByText('Trung tâm chưa tải ảnh hay audio nào.')).toBeVisible();
});

test('Moov admin sửa một cài đặt, rồi trả lại giá trị cũ', async ({ page, isMobile }) => {
  await signInAsMoovAdmin(page);
  await openNav(page, isMobile, 'Cài đặt');
  await expect(page.getByRole('heading', { level: 1, name: 'Cài đặt' })).toBeVisible();

  const field = page.getByLabel('Số thiết bị tối đa');
  const original = await field.inputValue();
  const panel = page.locator('form').filter({ has: field });
  await field.fill(original === '3' ? '4' : '3');
  await panel.getByRole('button', { name: 'Lưu' }).click();
  await expect(panel.getByText('Đã lưu.', { exact: true })).toBeVisible();

  await page.reload();
  await expect(page.getByLabel('Số thiết bị tối đa')).toHaveValue(original === '3' ? '4' : '3');
  await page.getByLabel('Số thiết bị tối đa').fill(original);
  await page.locator('form').filter({ has: page.getByLabel('Số thiết bị tối đa') }).getByRole('button', { name: 'Lưu' }).click();
  await expect(page.getByText('Đã lưu.', { exact: true })).toBeVisible();
});

test('Moov admin bật rồi tắt link công khai của Xưởng App và sửa hạn mức xuất bản', async ({ page, isMobile }) => {
  const link = settingValue('workshop.link_publish_enabled');
  const flipped = link === 'true' ? 'false' : 'true';
  const cap = settingValue('workshop.max_publications_per_student');
  const newCap = cap === '7' ? '8' : '7';
  try {
    await signInAsMoovAdmin(page);
    await openNav(page, isMobile, 'Cài đặt');

    const field = page.getByLabel('Link công khai', { exact: true });
    const linkPanel = page.locator('form').filter({ has: field });
    await field.selectOption(flipped);
    await linkPanel.getByRole('button', { name: 'Lưu' }).click();
    await expect(linkPanel.getByText('Đã lưu.', { exact: true })).toBeVisible();
    expect(settingValue('workshop.link_publish_enabled')).toBe(flipped);

    const limit = page.getByLabel('App tối đa mỗi em');
    const limitPanel = page.locator('form').filter({ has: limit });
    await limit.fill(newCap);
    await limitPanel.getByRole('button', { name: 'Lưu' }).click();
    await expect(limitPanel.getByText('Đã lưu.', { exact: true })).toBeVisible();
    expect(settingValue('workshop.max_publications_per_student')).toBe(newCap);
  } finally {
    setSetting('workshop.link_publish_enabled', link);
    setSetting('workshop.max_publications_per_student', cap);
  }
});

test('Moov admin đổi công tắc AI của từng tính năng: chỉ ghi công tắc vừa đổi, không ghi đè công tắc admin khác vừa đổi', async ({ page, isMobile }) => {
  const original = settingValue('ai.pronunciation_enabled');
  const flipped = original === 'true' ? 'false' : 'true';
  const master = settingValue('ai.enabled');
  const hint = settingValue('ai.hint_enabled');
  const codeDebug = settingValue('ai.code_debug_enabled');
  const masterByOtherAdmin = master === 'true' ? 'false' : 'true';
  try {
    await signInAsMoovAdmin(page);
    await openNav(page, isMobile, 'Cài đặt');
    const field = page.getByLabel('Chấm phát âm', { exact: true });
    const panel = page.locator('form').filter({ has: field });
    await field.selectOption(flipped);

    // Trong lúc tab này mở (ô công tắc tổng vẫn hiện giá trị cũ), admin khác đổi công tắc tổng. Lưu ở tab này không được ghi đè nó.
    setSetting('ai.enabled', masterByOtherAdmin);
    await panel.getByRole('button', { name: 'Lưu' }).click();
    await expect(panel.getByText('Đã lưu.', { exact: true })).toBeVisible();

    expect(settingValue('ai.pronunciation_enabled')).toBe(flipped);
    expect(settingValue('ai.enabled')).toBe(masterByOtherAdmin);
    expect(settingValue('ai.hint_enabled')).toBe(hint);
    expect(settingValue('ai.code_debug_enabled')).toBe(codeDebug);
    await page.reload();
    await expect(page.getByLabel('Chấm phát âm', { exact: true })).toHaveValue(flipped);
    await expect(page.getByLabel('Công tắc tổng', { exact: true })).toHaveValue(masterByOtherAdmin);
  } finally {
    setSetting('ai.pronunciation_enabled', original);
    setSetting('ai.enabled', master);
  }
});

test('chủ trung tâm không vào được Moov admin', async ({ page }) => {
  await ownerOfNewCenter(page);

  await page.goto('http://app.localhost:3000/moov-admin');

  await expect(page.getByRole('heading', { name: 'Tài khoản này không mở được trang này' })).toBeVisible();
});

test('Moov admin gỡ một trung tâm khỏi danh bạ công khai, rồi cho hiện lại', async ({ page, browser }) => {
  const ownerPage = await (await browser.newContext({ locale: 'vi-VN' })).newPage();
  const center = await ownerOfNewCenter(ownerPage);
  await ownerPage.goto(`http://${center.slug}.app.localhost:3000/admin/directory`);
  await ownerPage.getByLabel('Hiện trung tâm trên danh bạ').check();
  await ownerPage.getByLabel('Giới thiệu ngắn').fill('Toán tư duy cho học sinh tiểu học.');
  await ownerPage.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(ownerPage.getByText('Đã lưu.', { exact: true })).toBeVisible();

  await signInAsMoovAdmin(page);
  await openCenterAsMoovAdmin(page, center);
  const panel = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Danh bạ công khai' }) });
  await expect(panel.getByText('Trung tâm đang hiện trên danh bạ cho phụ huynh.')).toBeVisible();
  await panel.getByLabel('Ghi chú danh bạ').fill('Nội dung quảng cáo sai');
  await panel.getByRole('button', { name: 'Gỡ khỏi danh bạ' }).click();
  await expect(panel.getByText('Đã gỡ khỏi danh bạ.', { exact: false })).toBeVisible();

  await page.goto(`/parents/${center.slug}`);
  await expect(page.getByRole('heading', { name: 'Không tìm thấy trang này' })).toBeVisible();
  // Chủ trung tâm thấy lý do thẻ không hiện.
  await ownerPage.reload();
  await expect(ownerPage.getByText('Moov đã gỡ trung tâm khỏi danh bạ.', { exact: false })).toBeVisible();

  await page.goBack();
  await panel.getByLabel('Ghi chú danh bạ').fill('Đã sửa nội dung');
  await panel.getByRole('button', { name: 'Cho hiện lại' }).click();
  await expect(panel.getByText('Trung tâm đang hiện trên danh bạ cho phụ huynh.')).toBeVisible();
  await page.goto(`/parents/${center.slug}`);
  await expect(page.getByRole('heading', { level: 1, name: center.name })).toBeVisible();
});
