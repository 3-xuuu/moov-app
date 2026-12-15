// Hàm thuần của màn xem lại bài làm (Nhóm 13, P6): số sao, trạng thái, đường dẫn. Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { answerFits, countStatuses, fingerprint, retryPath, scoreOf, starsOf, startIndex, statusOf } from '../src/features/student/ui/review/model.ts';

test('starsOf: mốc 0,9 và 0,6; lớn hơn 0 là 1 sao; chưa có điểm là 0', () => {
  assert.deepEqual([1, 0.9, 0.8999, 0.6, 0.5999, 0.01, 0, null, undefined].map(starsOf), [3, 3, 2, 2, 1, 1, 0, 0, 0]);
});

test('statusOf và countStatuses', () => {
  assert.equal(statusOf({ type: 'MCQ', attempted: false, fraction: null }), 'todo');
  assert.equal(statusOf({ type: 'MCQ', attempted: true, fraction: null }), 'seen');
  assert.equal(statusOf({ type: 'MCQ', attempted: true, fraction: 1 }), 'right');
  assert.equal(statusOf({ type: 'MCQ', attempted: true, fraction: 0.5 }), 'partial');
  assert.equal(statusOf({ type: 'MCQ', attempted: true, fraction: 0 }), 'wrong');
  // Api trả fraction 1 cho bài không chấm đã nộp: vẫn là "đã xem", không phải "đúng".
  for (const type of ['CONTENT', 'FLASHCARD', 'WRITING']) assert.equal(statusOf({ type, attempted: true, fraction: 1 }), 'seen');
  assert.equal(statusOf({ type: 'CONTENT', attempted: false, fraction: null }), 'todo');
  assert.deepEqual(countStatuses([{ type: 'MCQ', attempted: true, fraction: 1 }, { type: 'MCQ', attempted: false, fraction: null }]), { right: 1, partial: 0, wrong: 0, seen: 0, todo: 1 });
});

test('scoreOf, retryPath, startIndex', () => {
  assert.equal(scoreOf({ score: 0.7 }), 0.7);
  assert.equal(scoreOf({}), null);
  assert.equal(retryPath('c', 'l', 'a'), '/courses/c/lessons/l?activity=a');
  assert.equal(startIndex(['a', 'b'], 'b'), 1);
  assert.equal(startIndex(['a', 'b'], 'x'), null);
});

test('answerFits: id lưu không khớp bản xuất bản đang hiện thì false (ORDER, MATCH)', () => {
  const order = { itemIds: ['i1', 'i2', 'i3'] };
  assert.equal(answerFits('ORDER', order, { itemIds: ['i2', 'i1', 'i3'] }), true);
  assert.equal(answerFits('ORDER', order, { itemIds: ['x1', 'x2', 'x3'] }), false); // token đổi sau khi xuất bản lại
  assert.equal(answerFits('ORDER', order, { itemIds: ['i1', 'i1', 'i3'] }), false);
  assert.equal(answerFits('ORDER', order, { itemIds: ['i1', 'i2'] }), false);
  const match = { lefts: ['l1', 'l2'], rights: ['r1', 'r2'] };
  assert.equal(answerFits('MATCH', match, { pairs: { l1: 'r2', l2: 'r1' } }), true);
  assert.equal(answerFits('MATCH', match, { pairs: { l1: 'r2', zz: 'r1' } }), false);
  assert.equal(answerFits('MATCH', match, { pairs: { l1: 'zz' } }), false);
  assert.equal(answerFits('MCQ', {}, {}), true);
});

test('fingerprint: đổi khi nội dung đổi, ổn định khi giữ nguyên', () => {
  assert.equal(fingerprint({ a: 1 }), fingerprint({ a: 1 }));
  assert.notEqual(fingerprint({ a: 1 }), fingerprint({ a: 2 }));
});
