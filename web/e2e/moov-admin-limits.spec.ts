import { expect, test } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { signInAsMoovAdmin } from './helpers';

// Hạn mức chuyển từ code sang cài đặt (V165), và danh mục nhiệm vụ mỗi ngày, vật phẩm cửa hàng sửa ở màn Cài đặt.
test.use({ locale: 'vi-VN' });

test.beforeEach(() => resetRateLimits());

test('đổi hạn mức dạng số, dãy số và chữ: lưu đúng kiểu, setting dạng object gộp thành một lần lưu', async ({ page }) => {
  const before = { otp: settingValue('student.otp_minutes'), deltas: settingValue('arena.rating_deltas'), languages: settingValue('stage_ai.languages'), logo: settingValue('image.logo_max_bytes') };
  try {
    await signInAsMoovAdmin(page);
    await page.goto('/moov-admin/limits');
    const panel = (title: string) => page.locator('section').filter({ has: page.getByRole('heading', { name: title, exact: true }) });

    const access = panel('Đăng nhập, đăng ký và thiết bị');
    await access.getByLabel('Mã OTP dùng được bao lâu').fill('8');
    await access.getByRole('button', { name: 'Lưu' }).click();
    await expect.poll(() => settingValue('student.otp_minutes')).toBe('8');

    // Hai ô của cùng một setting: một lần PUT, giữ nguyên ô không đổi.
    const arena = page.locator('section').filter({ has: page.getByLabel('Điểm hạng trận 2 người', { exact: false }) });
    await arena.getByLabel('Điểm hạng trận 2 người', { exact: false }).fill('30, -10');
    await arena.getByLabel('Điểm hạng trận 3 người', { exact: false }).fill('30, 0, -10');
    const puts: string[] = [];
    page.on('request', (request) => {
      if (request.method() === 'PUT') puts.push(request.url());
    });
    await arena.getByRole('button', { name: 'Lưu' }).click();
    await expect.poll(() => JSON.parse(settingValue('arena.rating_deltas')) as unknown).toEqual({ '2': [30, -10], '3': [30, 0, -10], '4': [25, 10, -5, -15] });
    expect(puts).toHaveLength(1);
    // Thiếu một số: api từ chối, màn báo lỗi và giá trị cũ còn nguyên.
    await arena.getByLabel('Điểm hạng trận 2 người', { exact: false }).fill('30');
    await arena.getByRole('button', { name: 'Lưu' }).click();
    await expect(arena.getByRole('alert')).toBeVisible();
    expect(JSON.parse(settingValue('arena.rating_deltas'))).toMatchObject({ '2': [30, -10] });

    const ai = page.locator('section').filter({ has: page.getByLabel('Ngôn ngữ dịch và đọc', { exact: false }) });
    await ai.getByLabel('Ngôn ngữ dịch và đọc', { exact: false }).fill('vi, en');
    await ai.getByRole('button', { name: 'Lưu' }).click();
    await expect.poll(() => settingValue('stage_ai.languages')).toBe('"vi,en"');

    const media = page.locator('section').filter({ has: page.getByLabel('Dung lượng tối đa logo trung tâm') });
    await media.getByLabel('Dung lượng tối đa logo trung tâm').fill('3');
    await media.getByRole('button', { name: 'Lưu' }).click();
    await expect.poll(() => settingValue('image.logo_max_bytes')).toBe('3145728');
  } finally {
    setSetting('student.otp_minutes', before.otp);
    setSetting('arena.rating_deltas', before.deltas);
    setSetting('stage_ai.languages', before.languages);
    setSetting('image.logo_max_bytes', before.logo);
  }
});

test('sửa nhiệm vụ mỗi ngày và vật phẩm cửa hàng ở màn Cài đặt', async ({ page }) => {
  await signInAsMoovAdmin(page);
  await page.goto('/moov-admin/settings');

  const quests = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Nhiệm vụ mỗi ngày' }) });
  const lessons = quests.getByRole('listitem').filter({ hasText: 'Học xong 2 bài học' });
  await expect(lessons.getByLabel('Thưởng (năng lượng)')).toHaveValue('20');
  await expect(quests.getByRole('button', { name: 'Lưu' })).toBeDisabled();
  await lessons.getByLabel('Thưởng (năng lượng)').fill('21');
  await quests.getByRole('button', { name: 'Lưu' }).click();
  await expect(quests.getByText('Đã lưu.')).toBeVisible();
  await page.reload();
  await expect(lessons.getByLabel('Thưởng (năng lượng)')).toHaveValue('21');
  await lessons.getByLabel('Thưởng (năng lượng)').fill('');
  await expect(quests.getByRole('button', { name: 'Lưu' })).toBeDisabled();
  await lessons.getByLabel('Thưởng (năng lượng)').fill('20');
  await quests.getByRole('button', { name: 'Lưu' }).click();
  await expect(quests.getByText('Đã lưu.')).toBeVisible();

  // Sửa món ở hai loại rồi lưu một lần: cả hai đều được lưu.
  const items = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Vật phẩm cửa hàng' }) });
  const row = (name: string) => items.getByRole('listitem').filter({ hasText: name });
  async function prices(dj: string, neon: string) {
    await items.getByLabel('Loại vật phẩm').selectOption('OUTFIT');
    await row('Tai nghe DJ').getByLabel('Giá (năng lượng)').fill(dj);
    await items.getByLabel('Loại vật phẩm').selectOption('FRAME');
    await row('Neon').getByLabel('Giá (năng lượng)').fill(neon);
    await items.getByRole('button', { name: 'Lưu' }).click();
    await expect(items.getByText('Đã lưu.')).toBeVisible();
  }
  await prices('260', '310');
  await page.reload();
  await expect(row('Tai nghe DJ').getByLabel('Giá (năng lượng)')).toHaveValue('260');
  await items.getByLabel('Loại vật phẩm').selectOption('FRAME');
  await expect(row('Neon').getByLabel('Giá (năng lượng)')).toHaveValue('310');
  await prices('250', '300');
});
