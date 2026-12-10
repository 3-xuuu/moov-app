// Kiểm phần thuần của bộ phát đọc to (K8): hàng đợi tự đọc, bộ đếm giờ canh speechSynthesis, bộ nhớ đệm blob có trần.
// Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { BlobCache, playQueue, speechWatchdogMs } from '../src/features/activities/readAloud/playback.ts';

test('the autoplay queue reads every item in order when nothing interrupts it', async () => {
  const played = [];
  const done = await playQueue(['a', 'b', 'c'], async (item) => (played.push(item), true), () => false);
  assert.deepEqual(played, ['a', 'b', 'c']);
  assert.equal(done, 3);
});

test('the queue stops at once when the child taps another speaker mid-queue (play reports an interrupted item)', async () => {
  const played = [];
  // Mô phỏng speak(): đoạn b bị em bấm loa khác đè giữa chừng nên trả false; hàng đợi KHÔNG được đọc c.
  const done = await playQueue(['a', 'b', 'c'], async (item) => (played.push(item), item !== 'b'), () => false);
  assert.deepEqual(played, ['a', 'b']);
  assert.equal(done, 1);
});

test('the queue stops before the next item once cancelled (leaving the lesson)', async () => {
  const played = [];
  let cancelled = false;
  await playQueue(['a', 'b', 'c'], async (item) => {
    played.push(item);
    if (item === 'a') cancelled = true;
    return true;
  }, () => cancelled);
  assert.deepEqual(played, ['a']);
});

test('an empty queue does nothing', async () => {
  assert.equal(await playQueue([], async () => assert.fail('no item'), () => false), 0);
});

test('the speech watchdog scales with the text length and never drops under five seconds', () => {
  assert.equal(speechWatchdogMs(''), 5_000);
  assert.ok(speechWatchdogMs('Mèo đi.') >= 5_000);
  assert.ok(speechWatchdogMs('x'.repeat(400)) > speechWatchdogMs('x'.repeat(40)));
  assert.equal(speechWatchdogMs('x'.repeat(400)), 4_000 + 400 * 150);
});

test('the blob cache keeps at most max entries, revokes what it evicts and keeps the one in use', () => {
  const revoked = [];
  const cache = new BlobCache(3, (url) => revoked.push(url));
  for (const n of [1, 2, 3]) cache.set(`k${n}`, `blob:${n}`);
  assert.equal(cache.size, 3);
  cache.get('k1'); // k1 vừa dùng: k2 thành cũ nhất
  cache.set('k4', 'blob:4');
  assert.equal(cache.size, 3);
  assert.deepEqual(revoked, ['blob:2']);
  assert.equal(cache.get('k2'), undefined);
  // File đang phát không bị bỏ dù cũ nhất: bỏ file kế.
  cache.set('k5', 'blob:5', (url) => url === 'blob:3');
  assert.deepEqual(revoked, ['blob:2', 'blob:1']);
  assert.equal(cache.get('k3'), 'blob:3');
});

test('clear revokes every entry except the one in use', () => {
  const revoked = [];
  const cache = new BlobCache(8, (url) => revoked.push(url));
  cache.set('a', 'blob:a');
  cache.set('b', 'blob:b');
  cache.set('c', 'blob:c');
  cache.clear((url) => url === 'blob:b');
  assert.deepEqual(revoked.sort(), ['blob:a', 'blob:c']);
  assert.equal(cache.size, 1);
});
