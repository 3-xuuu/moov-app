import { expect, test } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { runGrid, type ProgramNode, type RunResult } from '../src/features/activities/code-grid/gridRunner';

type Case = { name: string; rows: string[]; starBlocks: number; program: ProgramNode[]; expected: RunResult };

// Cùng file ca mẫu với `GridRunnerTest` (JUnit) của api: hai bộ chạy phải cho cùng kết quả cho từng ca.
const cases: Case[] = JSON.parse(readFileSync(join(__dirname, '../../api/src/test/resources/grid-cases/cases.json'), 'utf-8'));

test('có đủ ca mẫu dùng chung với api', () => {
  expect(cases.length).toBeGreaterThan(20);
});

for (const c of cases) {
  test(`bộ chạy lưới (TS) khớp ca mẫu: ${c.name}`, () => {
    expect(runGrid(c.rows, c.starBlocks, c.program).result).toEqual(c.expected);
  });
}

test('lưu vết hoạt hình: mỗi khối chạy xong có một khung, khung cuối là ô đích', () => {
  const { result, trace } = runGrid(['>o*'], 3, [
    { id: 'a', type: 'FORWARD' },
    { id: 'p', type: 'PICK' },
    { id: 'b', type: 'FORWARD' },
  ]);
  expect(result.stars).toBe(3);
  expect(trace.map((step) => [step.blockId, step.x, step.coins, step.picked])).toEqual([
    ['a', 1, 0, false],
    ['p', 1, 1, true],
    ['b', 2, 1, false],
  ]);
});
