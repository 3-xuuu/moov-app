import { expect, test } from '@playwright/test';
import { levelBand, levelSeenKey, newlyUnlocked } from '../src/features/student/ui/hub/level';

/** Danh hiệu theo dải cấp và "món vừa mở" của hộp lên cấp (C6): thuần tính toán, không cần trình duyệt hay api. */

test('danh hiệu theo dải cấp', () => {
  expect([1, 2].map(levelBand)).toEqual(['rookie', 'rookie']);
  expect([3, 5].map(levelBand)).toEqual(['explorer', 'explorer']);
  expect([6, 9].map(levelBand)).toEqual(['knight', 'knight']);
  expect([10, 19].map(levelBand)).toEqual(['champion', 'champion']);
  expect([20, 99].map(levelBand)).toEqual(['legend', 'legend']);
});

test('món vừa mở: cấp yêu cầu nằm trong (cấp cũ, cấp mới], chưa có và không còn bị huy hiệu giữ', () => {
  const items = [
    { key: 'a', requiredLevel: 2 },
    { key: 'b', requiredLevel: 3 },
    { key: 'c', requiredLevel: 4 },
    { key: 'owned', requiredLevel: 3, owned: true },
    { key: 'badge', requiredLevel: 3, locked: true },
    { key: 'free' },
  ];
  expect(newlyUnlocked(items, 1, 3).map((item) => item.key)).toEqual(['a', 'b']);
  expect(newlyUnlocked(items, 3, 4).map((item) => item.key)).toEqual(['c']);
  expect(newlyUnlocked(items, 4, 4)).toEqual([]);
});

test('khoá nhớ cấp đã thấy tách theo trung tâm và học sinh', () => {
  expect(levelSeenKey('bee', 's1')).not.toBe(levelSeenKey('bee', 's2'));
  expect(levelSeenKey('bee', 's1')).not.toBe(levelSeenKey('fox', 's1'));
});
