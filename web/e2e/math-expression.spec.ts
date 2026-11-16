import { expect, test } from '@playwright/test';
import { compileExpression, sampleSegments } from '../src/features/activities/mathExpression';

/**
 * Bộ tính biểu thức của đồ thị (không `eval`: CSP prod chặn `new Function`, xem mathExpression.ts). Thuần tính toán, không cần
 * trình duyệt hay api. Chạy bằng `npm run e2e` cùng các spec khác.
 */

const at = (expression: string, x: number) => compileExpression(expression)(x);

test('số học, thứ tự phép tính và dấu ngoặc', () => {
  expect(at('1 + 2 * 3', 0)).toBe(7);
  expect(at('(1 + 2) * 3', 0)).toBe(9);
  expect(at('10 / 4 - 1', 0)).toBe(1.5);
  expect(at('2 * x + 1', 3)).toBe(7);
  expect(at('x', -2.5)).toBe(-2.5);
});

test('^ kết hợp phải, chặt hơn dấu âm, và nhận số mũ âm', () => {
  expect(at('2^3^2', 0)).toBe(512);
  expect(at('-x^2', 3)).toBe(-9);
  expect(at('(-x)^2', 3)).toBe(9);
  expect(at('2^-x', 2)).toBe(0.25);
  expect(at('x^2', 5)).toBe(25);
  expect(at('--x', 4)).toBe(4);
  expect(at('3 - -x', 2)).toBe(5);
});

test('hằng và hàm (api nhận pi, e, ln, log, exp, floor...)', () => {
  expect(at('pi', 0)).toBeCloseTo(Math.PI);
  expect(at('e', 0)).toBeCloseTo(Math.E);
  expect(at('sin(pi*x)', 0.5)).toBeCloseTo(1);
  expect(at('cos(0)', 0)).toBe(1);
  expect(at('ln(e)', 0)).toBeCloseTo(1);
  expect(at('log(e^2)', 0)).toBeCloseTo(2);
  expect(at('exp(x/5)', 5)).toBeCloseTo(Math.E);
  expect(at('e^(x/5)', 5)).toBeCloseTo(Math.E);
  expect(at('sqrt(16) + abs(-3)', 0)).toBe(7);
  expect(at('floor(2.7) + ceil(2.2)', 0)).toBe(5);
  expect(at('asin(1)', 0)).toBeCloseTo(Math.PI / 2);
  expect(at('atan(1) * 4', 0)).toBeCloseTo(Math.PI);
  expect(at('ln(x+6)', 0)).toBeCloseTo(Math.log(6));
});

test('nhân ngầm như api cho phép: 2x, 2(x+1), 3sin(x), x(x+1)', () => {
  expect(at('2x', 4)).toBe(8);
  expect(at('2(x+1)', 4)).toBe(10);
  expect(at('3sin(x)', Math.PI / 2)).toBeCloseTo(3);
  expect(at('x(x+1)', 3)).toBe(12);
  expect(at('2 x', 4)).toBe(8);
  expect(at('2pi', 0)).toBeCloseTo(2 * Math.PI);
});

test('biểu thức sai ngữ pháp bị từ chối, không tính bậy', () => {
  for (const bad of ['', '   ', '1 +', '* 2', '(1 + 2', '1 + 2)', 'sin x', 'sin()', 'foo(x)', 'x y z @', '1..2', '1,2', '()', '2 ^', 'sqrt(']) {
    expect(() => compileExpression(bad), JSON.stringify(bad)).toThrow();
  }
});

test('không có đường nào chạy mã: tên hàm lạ, thuộc tính, chuỗi giống mã đều là lỗi cú pháp', () => {
  for (const attack of ['constructor', 'x.constructor', '__proto__', 'this', 'window', 'alert(1)', 'x["a"]', "x;1", 'Function("return 1")()', '`${1}`']) {
    expect(() => compileExpression(attack), attack).toThrow();
  }
});

test('lồng quá sâu bị từ chối thay vì tràn ngăn xếp', () => {
  expect(() => compileExpression('('.repeat(500) + 'x' + ')'.repeat(500))).toThrow();
  expect(() => compileExpression('-'.repeat(500) + 'x')).toThrow();
  expect(() => compileExpression('x' + '^x'.repeat(500))).toThrow();
});

test('lấy mẫu: hàm trơn là một đoạn liền, điểm không xác định cắt đoạn', () => {
  const smooth = sampleSegments(compileExpression('x^2'), -5, 5, -5, 25);
  expect(smooth).toHaveLength(1);
  expect(smooth[0]).toHaveLength(601);
  expect(smooth[0][0]).toEqual([-5, 25]);
  expect(smooth[0].at(-1)).toEqual([5, 25]);

  // ln(x) không xác định với x <= 0: chỉ còn nhánh dương.
  const log = sampleSegments(compileExpression('ln(x)'), -5, 5, -5, 5);
  expect(log).toHaveLength(1);
  expect(Math.min(...log[0].map(([x]) => x))).toBeGreaterThan(0);

  // sqrt(x) và chia cho 0 cho NaN hoặc vô cực: bị bỏ, không có toạ độ không hữu hạn.
  const all = [...sampleSegments(compileExpression('sqrt(x)'), -4, 4, -5, 5), ...sampleSegments(compileExpression('1/x'), -4, 4, -5, 5)];
  for (const segment of all) for (const [x, y] of segment) expect(Number.isFinite(x) && Number.isFinite(y)).toBe(true);
});

test('lấy mẫu: tiệm cận không có nét dọc nối hai nhánh, giá trị khổng lồ được kẹp', () => {
  const tan = sampleSegments(compileExpression('tan(x)'), -5, 5, -5, 5);
  // tan có tiệm cận ở ±pi/2, ±3pi/2: nhiều hơn một đoạn, và không đoạn nào nhảy từ dưới khung lên trên khung.
  expect(tan.length).toBeGreaterThan(2);
  for (const segment of tan) {
    for (let i = 1; i < segment.length; i++) {
      const [, previous] = segment[i - 1];
      const [, current] = segment[i];
      expect((previous > 5 && current < -5) || (previous < -5 && current > 5)).toBe(false);
    }
  }
  const huge = sampleSegments(compileExpression('1/x^2'), -1, 1, -5, 5, 400);
  for (const segment of huge) for (const [, y] of segment) expect(Math.abs(y)).toBeLessThanOrEqual(5 + 10 * 10);
});
