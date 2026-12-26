// Kiểm phần thuần của "lượt AI miễn phí trước, Kim cương sau": nút có ghi giá không, vì sao hết lượt, sự đồng ý trong ngày.
// Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { agreedCost, dayOf, turnView } from '../src/features/student/ui/ai/turnRules.ts';

const status = { freeTurnsEnabled: true, freeLeft: 7, rereadFreeLeft: 7, freePoolLeft: 100 };

test('còn lượt thì không ghi giá; lượt nhiều phần (Buddy kèm ảnh) không đủ thì coi như hết', () => {
  assert.deepEqual(turnView({ what: 'hint', cost: 1 }, status), { on: true, price: null, left: 7, reason: null });
  assert.deepEqual(turnView({ what: 'buddy', cost: 6, uses: 3 }, { ...status, freeLeft: 2 }), { on: true, price: 6, left: null, reason: 'DAILY' });
});

test('hết tổng theo mã là POOL, không hứa mai có lượt; đọc lại, bài viết và bài nói đếm riêng', () => {
  const pool = { ...status, freeLeft: 0, freePoolLeft: 0 };
  assert.equal(turnView({ what: 'debug', cost: 2 }, pool).reason, 'POOL');
  assert.equal(turnView({ what: 'reread', cost: 2 }, pool).left, 7);
  assert.equal(turnView({ what: 'reread', cost: 2 }, { ...status, rereadFreeLeft: 0 }).reason, 'DAILY');
  assert.equal(turnView({ what: 'writing', cost: 10, freeLeft: 1, balance: 0 }, pool).left, 1);
  assert.equal(turnView({ what: 'writing', cost: 10, freeLeft: 0, balance: 0 }, status).reason, 'WRITING');
  assert.equal(turnView({ what: 'speaking', cost: 8, freeLeft: 1, balance: 0 }, pool).left, 1);
  assert.equal(turnView({ what: 'speaking', cost: 8, freeLeft: 0, balance: 0 }, status).reason, 'SPEAKING');
});

test('đọc lần đầu và lượt giá 0 không bao giờ ghi giá', () => {
  const empty = { ...status, freeLeft: 0, rereadFreeLeft: 0 };
  assert.deepEqual(turnView({ what: 'reread', cost: 2, first: true }, empty), { on: true, price: null, left: null, reason: null });
  assert.equal(turnView({ what: 'hint', cost: 0 }, empty).price, null);
});

test('công tắc tắt hay chưa biết trạng thái: như cũ, ghi giá, không dòng lượt', () => {
  const off = { on: false, price: 2, left: null, reason: null };
  assert.deepEqual(turnView({ what: 'reread', cost: 2, first: true }, { ...status, freeTurnsEnabled: false }), off);
  assert.deepEqual(turnView({ what: 'reread', cost: 2 }, undefined), off);
});

test('đồng ý chỉ có giá trị trong ngày; dữ liệu hỏng coi như chưa đồng ý', () => {
  const day = dayOf(new Date(2026, 0, 5, 23, 59));
  assert.equal(day, '2026-01-05');
  assert.equal(agreedCost(JSON.stringify({ day, cost: 2 }), day), 2);
  assert.equal(agreedCost(JSON.stringify({ day: '2026-01-04', cost: 2 }), day), 0);
  for (const raw of [null, '', 'x', 'null', JSON.stringify({ day, cost: '9' })]) assert.equal(agreedCost(raw, day), 0);
});
