// Kiểm phần thuần của "bôi đen để tra từ": làm sạch, phân loại, ngữ cảnh, vị trí popup, bộ nhớ đệm, xử lý lỗi.
// Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { choicesFor, classify, cleanSelection, contextAround, failureOf, fallbackOf, place, ResultCache, TARGETS } from '../src/features/student/ui/lookup/model.ts';

test('one word is looked up, several words are translated, in languages with and without spaces', () => {
  assert.deepEqual(classify('  beautiful, '), { text: 'beautiful', mode: 'word', tooLong: false });
  assert.deepEqual(classify('I have been working on this project.'), { text: 'I have been working on this project.', mode: 'text', tooLong: false });
  assert.equal(classify('美しい').mode, 'word');
  assert.equal(classify('我喜欢学习中文').mode, 'text');
  assert.equal(classify('สวัสดีครับ').mode, 'text');
  assert.equal(classify('bonjour').mode, 'word');
  assert.equal(classify('well-known').text, 'well-known');
  assert.equal(classify('a'.repeat(41)).mode, 'text');
});

test('nothing to look up: digits, punctuation, emoji, empty', () => {
  for (const raw of ['123', '!!!', '😀', '', ' \n ']) assert.equal(classify(raw), null);
});

test('more than 2,000 characters is too long', () => {
  assert.equal(classify('a'.repeat(2000)).tooLong, false);
  assert.equal(classify('a'.repeat(2001)).tooLong, true);
});

test('paragraph breaks survive inside and disappear at both ends', () => {
  assert.equal(cleanSelection('\n\nĐoạn  1.\r\n\r\n\r\n\r\nĐoạn\t2.\n'), 'Đoạn 1.\n\nĐoạn 2.');
});

test('punctuation that carries meaning stays, wrapping punctuation around one word goes', () => {
  const text = (raw) => classify(raw).text;
  assert.equal(text('C++,'), 'C++');
  assert.equal(text('"C#".'), 'C#');
  assert.equal(text('(cat)!'), 'cat');
  assert.equal(text('-5 degrees'), '-5 degrees');
  assert.equal(text('You like cats?'), 'You like cats?');
});

test('the context stays around the chosen word and within 500 characters', () => {
  const block = `${'x'.repeat(600)} cat ${'y'.repeat(600)}`;
  const context = contextAround(block, 601, 3);
  assert.ok(context.length <= 500 && context.includes(' cat '));
  assert.equal(contextAround('I like\n  cats.', 9, 4), 'I like cats.');
  assert.equal(contextAround('', 0, 3), undefined);
});

test('the popup sits below, flips above when there is no room, and never leaves the screen', () => {
  const popup = { width: 360, height: 300 };
  const screen = { width: 1000, height: 800 };
  const line = (left, top) => ({ left, top, bottom: top + 20 });
  assert.deepEqual(place(line(100, 100), line(100, 100), popup, screen, false), { left: 100, top: 128 });
  assert.deepEqual(place(line(100, 700), line(100, 700), popup, screen, false), { left: 100, top: 392 });
  assert.deepEqual(place(line(100, 100), line(100, 100), popup, screen, true), { left: 100, top: 168 });
  for (const coarse of [true, false]) {
    for (const [left, top] of [[-50, -10], [990, 0], [-50, 790], [990, 790]]) {
      const at = place(line(left, top), line(left, top), popup, screen, coarse);
      assert.ok(at.left >= 8 && at.left + 360 <= 992 && at.top >= 8 && at.top + 300 <= 792, JSON.stringify({ coarse, left, top, at }));
    }
  }
});

test('the cache drops the least recently used result', () => {
  const cache = new ResultCache(2);
  cache.set('a', 1);
  cache.set('b', 2);
  cache.get('a');
  cache.set('c', 3);
  assert.deepEqual([cache.get('a'), cache.get('b'), cache.get('c')], [1, undefined, 3]);
});

test('only an unanswered request is resent with the same id; switches off close the feature', () => {
  assert.deepEqual(failureOf('NETWORK'), { kind: 'retry', sameRequest: true });
  assert.deepEqual(failureOf('HTTP_502'), { kind: 'retry', sameRequest: true });
  assert.deepEqual(failureOf('INTERNAL_ERROR'), { kind: 'retry', sameRequest: true });
  assert.deepEqual(failureOf('ENROLLMENT_EXPIRED'), { kind: 'expired' });
  assert.deepEqual(failureOf('AI_FAILED'), { kind: 'retry', sameRequest: false });
  assert.deepEqual(failureOf('AI_NOT_ALLOWED'), { kind: 'off' });
  assert.deepEqual(failureOf('AI_UNAVAILABLE'), { kind: 'off' });
  assert.deepEqual(failureOf('LOOKUP_NEEDS_PAYMENT'), { kind: 'pay' });
});

test('text already in the chosen language falls back to the language of the user, or to English when that is the chosen one', () => {
  for (const ui of ['vi', 'en']) {
    assert.equal(fallbackOf('vi', ui), 'en');
    for (const [code] of TARGETS.slice(1)) assert.equal(fallbackOf(code, ui), 'vi');
  }
  // Bốn giao diện mới: chữ đã ở đích thì về tiếng của em, không phải tiếng Việt.
  for (const ui of ['zh', 'fr', 'es', 'id']) {
    assert.equal(fallbackOf(ui, ui), 'en');
    assert.equal(fallbackOf('en', ui), ui);
    assert.equal(fallbackOf('vi', ui), ui);
  }
});

test('ô chọn ngôn ngữ: bỏ tiếng của chữ đang tra, trừ khi ô đang hiện chính tiếng đó', () => {
  const codes = (source, shown) => choicesFor(source, shown).map(([code]) => code);
  assert.equal(codes('en', 'vi').length, TARGETS.length - 1);
  assert.ok(!codes('en', 'vi').includes('en'));
  assert.ok(!codes('vi', 'en').includes('vi'));
  assert.ok(codes('en', 'en').includes('en'));
  // Chưa tra xong hoặc không nhận ra tiếng gốc thì còn đủ.
  for (const unknown of [undefined, null, 'und']) assert.equal(codes(unknown, 'vi').length, TARGETS.length);
});
