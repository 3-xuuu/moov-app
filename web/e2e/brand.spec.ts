import { expect, test } from '@playwright/test';
import { brandVars, brandWarnings, contrast, onColor, usableBackground } from '../src/shared/brand';

/** Tính màu thương hiệu trung tâm (C4): thuần tính toán, không cần trình duyệt hay api. */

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
