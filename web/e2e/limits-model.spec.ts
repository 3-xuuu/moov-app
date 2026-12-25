import { expect, test } from '@playwright/test';
import en from '../messages/en.json';
import vi from '../messages/vi.json';
import { LIMITS, LIMIT_GROUPS, limitId } from '../src/features/moov-admin/limits';

// Danh sách LIMITS và chữ trên màn "Giới hạn và hạn mức" phải khớp nhau: thiếu nhãn thì màn hiện khoá thô hay lỗi dịch.
type Tree = { [key: string]: string | Tree };
function lookup(tree: Tree, path: string): unknown {
  return path.split('.').reduce<unknown>((node, part) => (node !== null && typeof node === 'object' ? (node as Tree)[part] : undefined), tree);
}

for (const [locale, messages] of [['vi', vi], ['en', en]] as const) {
  test(`mọi giới hạn có nhãn, nhóm và đơn vị (${locale})`, () => {
    const limits = (messages as unknown as { moovAdmin: { limits: Tree } }).moovAdmin.limits;
    for (const item of LIMITS) {
      expect(typeof lookup(limits, `items.${limitId(item)}`), `thiếu nhãn ${limitId(item)}`).toBe('string');
      if (item.unit) expect(typeof lookup(limits, `units.${item.unit}`), `thiếu đơn vị ${item.unit}`).toBe('string');
    }
    for (const group of LIMIT_GROUPS) {
      expect(typeof lookup(limits, `groups.${group}.title`)).toBe('string');
      expect(typeof lookup(limits, `groups.${group}.hint`)).toBe('string');
    }
  });
}

test('khoá không trùng, mọi khoá thuộc một nhóm có thật, hệ số hợp lệ', () => {
  const keys = LIMITS.map(limitId);
  expect(new Set(keys).size).toBe(keys.length);
  for (const item of LIMITS) {
    expect(LIMIT_GROUPS).toContain(item.group);
    expect(item.factor === undefined || (Number.isInteger(item.factor) && item.factor > 1)).toBe(true);
    if (item.kind === 'bool') expect(item.unit).toBeUndefined();
  }
});

test('các khoá byte hiện bằng MB hay KB, các khoá mili giây hiện bằng phút', () => {
  for (const item of LIMITS) {
    if (item.key.endsWith('_bytes')) expect(['mb', 'kb']).toContain(item.unit);
    if (item.key.endsWith('_ms') || item.key.endsWith('_ms_per_day')) expect(item.unit).toBe('minutes');
  }
});
