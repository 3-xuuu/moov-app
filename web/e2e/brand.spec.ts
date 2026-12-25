import { expect, test } from '@playwright/test';
import { AA, brandVars, brandWarnings, contrast, nodeColorClash, nodeTones, onColor, usableBackground, WHITE } from '../src/shared/brand';
import { BRAND_PRESETS, matchPreset } from '../src/shared/brandPresets';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });

// Tính màu thương hiệu trung tâm (C4): thuần tính toán. Chỉ ca cuối cần trình duyệt và api.

test('chữ trên màu chính đổi trắng hay navy theo độ tương phản', () => {
  expect(onColor('#074694')).toBe('#ffffff');
  expect(onColor('#f5d142')).toBe('#0b1f44');
  expect(contrast('#000000', '#ffffff')).toBeCloseTo(21, 0);
});

test('nền tối bị bỏ, nền sáng được giữ (chữ app phải đọc được)', () => {
  expect(usableBackground('#101820')).toBeUndefined();
  expect(usableBackground('#FFF8EE')).toBe('#fff8ee');
  expect(usableBackground('không phải màu')).toBeUndefined();
  expect(usableBackground(null)).toBeUndefined();
});

test('brandVars chỉ có biến trung tâm đã đặt; bo góc mặc định không ghi đè', () => {
  expect(brandVars({})).toEqual({});
  expect(brandVars({ cornerStyle: 'ROUNDED' })).toEqual({});
  const vars = brandVars({ primaryColor: '#C2185B', accentColor: '#1FA055', backgroundColor: '#101820', cornerStyle: 'SOFT' });
  expect(vars['--tenant-primary']).toBe('#c2185b');
  expect(vars['--tenant-on-primary']).toBe('#ffffff');
  expect(vars['--tenant-accent']).toBe('#1fa055');
  expect(vars['--tenant-bg']).toBeUndefined();
  expect(vars['--tenant-radius-card']).toBe('26px');
  expect(vars['--tenant-radius-control']).toBe('22px');
  // Giá trị lạ không thành biến CSS (tránh chèn chuỗi tuỳ ý vào style).
  expect(brandVars({ primaryColor: 'red; background:url(x)', cornerStyle: 'HUGE' })).toEqual({});
});

test('cảnh báo màu quá nhạt và nền tối', () => {
  expect(brandWarnings({ primaryColor: '#074694' })).toEqual([]);
  expect(brandWarnings({ primaryColor: '#fafafa' })).toContain('primaryLowContrast');
  expect(brandWarnings({ accentColor: '#f4f4f4' })).toContain('accentLowContrast');
  expect(brandWarnings({ backgroundColor: '#101820' })).toEqual(['backgroundDark']);
  expect(brandWarnings({})).toEqual([]);
});

test('màu nút bản đồ: tên bài và số luôn đọc được, kể cả màu rất nhạt; báo khi lẫn với cam hay xám', () => {
  for (const color of ['#1668cf', '#ffffff', '#fff59d', '#000000', '#2a9d5c', '#d6438f']) {
    for (const tone of Object.values(nodeTones(color))) {
      for (const plate of tone.plate) expect(contrast(plate, WHITE), `${color} ${plate}`).toBeGreaterThanOrEqual(AA);
      expect(contrast(tone.ink, WHITE), color).toBeGreaterThanOrEqual(AA);
    }
  }
  for (const clash of ['#f8761f', '#ffa500', '#7f8c9e', '#708090', '#8a99ad', '#647184', '#475467', '#ffffff', '#000000']) expect(nodeColorClash(clash), clash).toBe(true);
  for (const fine of ['#1668cf', '#2a9d5c', '#d6438f', '#c62f3e', '#8a4fbf']) expect(nodeColorClash(fine), fine).toBe(false);
});

test('bộ giao diện sẵn không bộ nào có cảnh báo màu; nhận ra bộ đang dùng, sửa tay thì không còn khớp', () => {
  for (const { id, theme } of BRAND_PRESETS) {
    expect(brandWarnings(theme), id).toEqual([]);
    expect(matchPreset(theme)).toBe(id);
    expect(matchPreset({ ...theme, primaryColor: '#123456' })).toBeNull();
  }
  expect(new Set(BRAND_PRESETS.map((preset) => JSON.stringify(preset.theme))).size).toBe(BRAND_PRESETS.length);
});

test('áp bộ giao diện sẵn rồi lưu thì app học sinh đổi theo; kiểu nút về mặc định được', async ({ page, browser }) => {
  resetRateLimits();
  const { center, student, home } = await studentWithCourse(page, browser, 1);
  const shot = async (target: typeof page, name: string) => {
    if (process.env.E2E_SHOT) await target.screenshot({ path: `${process.env.E2E_SHOT}-${name}-${test.info().project.name}.png` });
  };
  await page.goto(`http://${center.slug}.app.localhost:3000/admin/branding`);
  const presets = page.getByRole('group', { name: 'Bộ giao diện sẵn' });
  await expect(presets.getByRole('button', { name: 'Moov' })).toHaveAttribute('aria-pressed', 'true');
  await presets.getByRole('button', { name: 'Biển sâu' }).click();
  await expect(presets.getByRole('button', { name: 'Biển sâu' })).toHaveAttribute('aria-pressed', 'true');
  await expect(page.getByLabel('Mã màu nút')).toHaveValue('#0f8a96');
  await expect(page.getByRole('button', { name: 'Lục giác' })).toHaveAttribute('aria-pressed', 'true');
  await page.getByRole('button', { name: 'Bản đồ', exact: true }).click();
  await expect(page.getByTestId('branding-map')).toBeVisible();
  await page.getByTestId('branding-map').scrollIntoViewIfNeeded();
  await shot(page, 'brand');
  // Màu lẫn với bài đang học thì báo, nhưng vẫn cho lưu.
  await page.getByLabel('Mã màu nút').fill('#ffa500');
  await expect(page.getByText(/Màu nút này gần với cam/)).toBeVisible();
  await presets.getByRole('button', { name: 'Biển sâu' }).click();
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu thay đổi.')).toBeVisible();

  await skipIntro(student);
  await student.goto(`${home}/map`);
  await expect(student.locator('.trail-node').first()).toHaveAttribute('data-shape', 'HEX');
  await shot(student, 'brand-map');

  await page.getByRole('button', { name: 'Theo thế giới' }).click();
  await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
  await expect(page.getByText('Đã lưu thay đổi.')).toBeVisible();
  await page.reload();
  await expect(page.getByRole('button', { name: 'Theo thế giới' })).toHaveAttribute('aria-pressed', 'true');
  await expect(page.getByLabel('Mã màu nút')).toHaveValue('#0f8a96');
  await student.context().close();
});
