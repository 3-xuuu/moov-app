// Kiểm bảng kích thước của Sân khấu Bé (gốc lỗi "tablet thấy sân khấu trống", 15/12): phone, tablet dọc, Split View, desktop.
// Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { jrDeviceFor, jrFrameMode } from '../src/features/activities/jr/jrDevice.ts';

const cases = [
  // [tên, bề ngang cửa sổ, cạnh ngắn màn hình, kết quả]
  ['iPhone SE', 375, 375, 'look'],
  ['Pixel 7', 412, 412, 'look'],
  ['điện thoại gập mở (Fold)', 600, 360, 'look'],
  ['iPad mini dọc', 744, 744, 'rotate'],
  ['tablet Android 8" dọc', 600, 600, 'rotate'],
  ['tablet Android 10" dọc', 753, 753, 'rotate'],
  ['iPad mini ngang', 1133, 744, 'edit'],
  ['iPad Air dọc', 820, 820, 'edit'],
  ['iPad Air ngang', 1180, 820, 'edit'],
  ['iPad Pro 12.9 dọc', 1024, 1024, 'edit'],
  ['iPad Split View (1/3)', 320, 820, 'narrow'],
  ['iPad Split View (1/2 dọc)', 410, 820, 'narrow'],
  ['máy tính', 1366, 768, 'edit', false],
  ['cửa sổ máy tính kéo hẹp (laptop 1366x768)', 700, 768, 'narrow', false],
  ['cửa sổ máy tính kéo hẹp (màn 1080)', 500, 1080, 'narrow', false],
];

for (const [name, width, screenShortSide, expected, touch = true] of cases) {
  test(`${name}: ${width}px, màn ${screenShortSide}px => ${expected}`, () => {
    assert.equal(jrDeviceFor({ width, screenShortSide, touch }), expected);
  });
}

test('không biết màn hình (0) coi là điện thoại khi dưới 768 px, không bao giờ ra sân khấu trống', () => {
  assert.equal(jrDeviceFor({ width: 744, screenShortSide: 0, touch: true }), 'look');
});

test('chỉ chế độ sửa mới dựng trình soạn', () => {
  assert.equal(jrFrameMode('edit'), 'edit');
  for (const device of ['rotate', 'narrow', 'look']) assert.equal(jrFrameMode(device), 'look');
});
