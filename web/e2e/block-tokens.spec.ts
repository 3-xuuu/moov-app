import { expect, test } from '@playwright/test';
import { resolveBlockTokens } from '../src/features/activities/blockTokens';

// Hàm thuần: không cần trình duyệt.
const labels: Record<string, string> = { motion_glidesecstoxy: 'lướt trong () giây tới x: () y: ()', event_whenflagclicked: 'Khi bấm vào cờ xanh' };
const labelOf = (opcode: string) => labels[opcode] ?? null;

test('mã tên khối đổi thành tên khối trong dấu nháy ngược, nhiều mã trong một câu', () => {
  expect(resolveBlockTokens('Ghép {{block:event_whenflagclicked}} với {{block:motion_glidesecstoxy}}.', labelOf)).toBe(
    'Ghép `Khi bấm vào cờ xanh` với `lướt trong () giây tới x: () y: ()`.',
  );
});

test('opcode lạ hiện nguyên mã, chữ thường và ô điền chỗ trống không bị đụng tới', () => {
  expect(resolveBlockTokens('{{block:khong_co_khoi}} và {{1}} và {{block:HOA}} và {block:x}', labelOf)).toBe('`khong_co_khoi` và {{1}} và {{block:HOA}} và {block:x}');
});

test('nhãn có dấu nháy ngược không phá cú pháp mã', () => {
  expect(resolveBlockTokens('{{block:a_b}}', () => 'x`y')).toBe("`x'y`");
});
