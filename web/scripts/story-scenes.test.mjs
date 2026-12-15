// Hàm thuần của bài dẫn chuyện (Nhóm 13, P4): chia màn, chặng, hash của truyện mở đầu. Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { introTranslationPayload } from '../src/features/center-admin/ui/studio/journey.ts';
import { hasStages, introHash, isStory, splitScenes, stageOf } from '../src/features/activities/story/scenes.ts';

const say = (text, mood = 'HAPPY') => ({ type: 'SAY', text, mood });
const step = (text) => ({ type: 'STEP', text });
const text = (markdown) => ({ type: 'TEXT', markdown });

test('SAY mở màn mới, khối sau nó thuộc màn đó, STEP mỗi bước một màn', () => {
  const scenes = splitScenes([text('mở'), say('A'), text('a1'), say('B'), step('s1'), step('s2'), text('sau'), say('C')]);
  assert.deepEqual(scenes.map((s) => s.kind), ['plain', 'say', 'say', 'step', 'step', 'plain', 'say']);
  assert.equal(scenes[1].blocks.length, 1);
  assert.deepEqual([scenes[3].n, scenes[3].of, scenes[4].n, scenes[4].of], [1, 2, 2, 2]);
});

test('trang chỉ có STEP và trang rỗng', () => {
  assert.equal(splitScenes([step('a'), step('b')]).length, 2);
  assert.deepEqual(splitScenes([]), []);
});

test('isStory, stageOf, hasStages', () => {
  assert.equal(isStory([text('x')]), false);
  assert.equal(isStory([say('x')]), true);
  assert.equal(stageOf('CONTENT', 'CLOSE'), 'CLOSE');
  assert.equal(stageOf('CONTENT', undefined), 'EXPLORE');
  assert.equal(stageOf('MCQ', undefined), 'TASK');
  assert.equal(hasStages([{ type: 'CONTENT' }, { type: 'MCQ' }]), false);
  assert.equal(hasStages([{ type: 'CONTENT', phase: 'OPEN' }]), true);
});

test('introHash ổn định và phân biệt cách chia khung', () => {
  assert.equal(introHash(['a', 'b']), introHash(['a', 'b']));
  assert.notEqual(introHash(['a', 'b']), introHash(['a', 'c']));
  assert.notEqual(introHash(['ab', 'c']), introHash(['a', 'bc']));
});

test('bản dịch lời mở đầu: đủ thì gửi, xoá trống hết khi đang có chữ thì gửi [], còn lại không gửi', () => {
  assert.deepEqual(introTranslationPayload([' a ', 'b'], null), ['a', 'b']);
  assert.deepEqual(introTranslationPayload(['', ' '], ['a', 'b']), []);
  assert.equal(introTranslationPayload(['', ''], null), undefined);
  assert.equal(introTranslationPayload(['', ''], ['', '']), undefined);
  assert.equal(introTranslationPayload([], ['a']), undefined);
});
