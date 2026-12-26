// Kiểm phần thuần của "tạo âm thanh nhiều bài nghe": bài nào tạo được, tổng giá có bằng tổng từng bài không.
// Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { audioState, canCreate, creditsFor } from '../src/features/activities/listening/bulk.ts';

const lines = [{ text: 'Hi Nam.' }];

test('chỉ bài chưa có hay đã cũ mới tạo được', () => {
  const state = (item) => audioState({ lines, mediaId: null, savedHash: null, hash: 'a', ...item });
  assert.equal(state({}), 'missing');
  assert.equal(state({ mediaId: 'm', savedHash: 'a' }), 'ready');
  assert.equal(state({ mediaId: 'm', savedHash: 'b' }), 'stale');
  assert.equal(state({ mediaId: 'm', savedHash: null }), 'own');
  assert.equal(state({ mediaId: 'm', savedHash: null, lines: [] }), 'own');
  assert.equal(state({ lines: [] }), 'empty');
  assert.equal(state({ lines: [{ text: 'Hi' }, { text: '  ' }] }), 'empty');
  assert.deepEqual(['missing', 'stale', 'ready', 'own', 'empty'].filter(canCreate), ['missing', 'stale']);
});

test('tạo lần lượt thì tổng code bằng đúng giá đã báo cho cả nhóm', () => {
  assert.equal(creditsFor(0, 0, 3000), 0);
  assert.equal(creditsFor(900, 900, 3000), 0);
  assert.equal(creditsFor(901, 900, 3000), 1);
  for (const [chars, start] of [[[1500, 1500, 1500], 0], [[1400, 700, 1200, 1500, 80], 250], [[1500, 1500], 2999]]) {
    let left = start;
    let paid = 0;
    for (const n of chars) {
      const need = creditsFor(n, left, 3000);
      paid += need;
      left += need * 3000 - n;
    }
    assert.equal(paid, creditsFor(chars.reduce((a, b) => a + b, 0), start, 3000));
    assert.ok(left >= 0);
  }
});
