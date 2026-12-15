import { expect, test } from '@playwright/test';
import { layoutTrail, midpoint, nodeState } from '../src/features/student/ui/map/trail/layout';

const pins: [number, number][] = [
  [500, 125],
  [600, 375],
  [400, 625],
  [550, 875],
];

test('chấm đặt theo thứ tự và ảnh lặp lại khi hết chấm', () => {
  const { tiles, nodes } = layoutTrail(6, pins);
  expect(tiles).toBe(2);
  expect(nodes.map((n) => n.tile)).toEqual([0, 0, 0, 0, 1, 1]);
  expect(nodes[0]).toMatchObject({ x: 50, y: 6.25 });
  // Bài 5 dùng lại chấm 1 ở ảnh thứ hai: y = (1 + 0.125) / 2.
  expect(nodes[4]).toMatchObject({ x: 50, y: 56.25 });
  expect(nodes[5]!.x).toBe(60);
});

test('một ảnh đủ chỗ thì không lặp; không bài hay không chấm thì rỗng', () => {
  expect(layoutTrail(3, pins).tiles).toBe(1);
  expect(layoutTrail(4, pins).tiles).toBe(1);
  expect(layoutTrail(5, pins).tiles).toBe(2);
  expect(layoutTrail(0, pins).nodes).toEqual([]);
  expect(layoutTrail(5, []).nodes).toEqual([]);
});

test('điểm giữa của hai nút', () => {
  const { nodes } = layoutTrail(2, pins);
  expect(midpoint(nodes[0]!, nodes[1]!)).toEqual({ x: 55, y: 25 });
});

test('trạng thái bài: khoá mềm', () => {
  const base = { done: false, isCurrent: false, currentNumber: 3, activitiesDone: 0 };
  expect(nodeState({ ...base, number: 3, isCurrent: true })).toBe('current');
  expect(nodeState({ ...base, number: 2, done: true })).toBe('done');
  expect(nodeState({ ...base, number: 5 })).toBe('locked');
  expect(nodeState({ ...base, number: 5, activitiesDone: 1 })).toBe('open');
  expect(nodeState({ ...base, number: 1 })).toBe('open');
  expect(nodeState({ ...base, number: 9, currentNumber: null })).toBe('open');
});

test('đi ngang: các ảnh xếp ngang, x chạy dọc theo đường, y là vị trí trên đường', () => {
  const horizontal: [number, number][] = [[125, 480], [375, 400], [625, 550], [875, 450]];
  const { tiles, nodes } = layoutTrail(6, horizontal, true);
  expect(tiles).toBe(2);
  expect(nodes[0]).toMatchObject({ x: 6.25, y: 48 });
  // Bài 5 dùng lại chấm 1 ở ảnh thứ hai: x = (1 + 0.125) / 2.
  expect(nodes[4]).toMatchObject({ x: 56.25, y: 48 });
  expect(nodes[5]!.y).toBe(40);
});
