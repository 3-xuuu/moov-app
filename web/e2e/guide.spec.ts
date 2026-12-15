import { expect, test } from '@playwright/test';
import { SAY_MAX, STEP_MAX, storyProblem } from '../src/features/activities/editor/storyRules';
import { journeyFromTree, journeyPatch, journeyProblem, introTranslationProblem } from '../src/features/center-admin/ui/studio/journey';
import { blockGroup, GUIDE_LIMITS, guideKey, guideProblem, isGuideBlank, isGuideSeen, ladderRungs, markGuideSeen, nextOpen, resetGuideSeen } from '../src/features/activities/story/guide';
import { guideOf, parseActivity, parseGuide } from '../src/features/activities/types';

// Hàm thuần của Bí kíp, thang gợi ý, luật khối dẫn chuyện và trường hành trình của khoá (Nhóm 13, P5): không cần trình duyệt hay api.

const guide = (hints: string[]) => ({ say: 'Kéo khối ra nhé', blocks: ['onflag'], hints: hints.map((text) => ({ text })) });

test('thang gợi ý: Bí kíp, hai gợi ý đầu, gợi ý thứ ba, rồi AI', () => {
  const rungs = ladderRungs(guide(['a', 'b', 'c']), true);
  expect(rungs.map((r) => r.kind)).toEqual(['guide', 'hints', 'hints', 'ai']);
  expect(rungs[1]).toMatchObject({ hints: [{ text: 'a' }, { text: 'b' }] });
  expect(rungs[2]).toMatchObject({ hints: [{ text: 'c' }] });
});

test('thang gợi ý bỏ bậc không có gì để hiện', () => {
  expect(ladderRungs(guide([]), false).map((r) => r.kind)).toEqual(['guide']);
  expect(ladderRungs(guide([]), true).map((r) => r.kind)).toEqual(['guide', 'ai']);
  expect(ladderRungs(guide(['a']), false).map((r) => r.kind)).toEqual(['guide', 'hints']);
  // Hai gợi ý: bậc hai có cả hai, không có bậc ba.
  const two = ladderRungs(guide(['a', 'b']), false);
  expect(two.map((r) => r.kind)).toEqual(['guide', 'hints']);
  expect(two[1]).toMatchObject({ hints: [{ text: 'a' }, { text: 'b' }] });
});

test('mở thêm từng bậc, không vượt tổng', () => {
  expect(nextOpen(0, 4)).toBe(2);
  expect(nextOpen(1, 4)).toBe(2);
  expect(nextOpen(3, 4)).toBe(4);
  expect(nextOpen(4, 4)).toBe(4);
  expect(nextOpen(1, 1)).toBe(1);
});

test('luật Bí kíp ở Studio: lời, khối, gợi ý', () => {
  const ok = { say: 'Lời', blocks: ['onflag', 'forward'], hints: ['một', 'hai'] };
  expect(guideProblem(ok)).toBeNull();
  expect(guideProblem({ ...ok, say: ' ' })).toBe('sayEmpty');
  expect(guideProblem({ ...ok, say: 'x'.repeat(GUIDE_LIMITS.say) })).toBeNull();
  expect(guideProblem({ ...ok, say: 'x'.repeat(GUIDE_LIMITS.say + 1) })).toBe('sayLong');
  expect(guideProblem({ ...ok, blocks: ['a', 'b', 'c', 'd', 'e', 'f'] })).toBeNull();
  expect(guideProblem({ ...ok, blocks: ['a', 'b', 'c', 'd', 'e', 'f', 'g'] })).toBe('blocksMax');
  expect(guideProblem({ ...ok, blocks: ['a', 'a'] })).toBe('blocksDuplicate');
  expect(guideProblem({ ...ok, hints: ['1', '2', '3', '4'] })).toBe('hintsMax');
  expect(guideProblem({ ...ok, hints: ['1', ''] })).toBe('hintEmpty');
  expect(guideProblem({ ...ok, hints: ['x'.repeat(161)] })).toBe('hintLong');
});

test('Bí kíp còn trống hoàn toàn là không có Bí kíp, không phải lỗi', () => {
  expect(isGuideBlank({ say: '', blocks: [], hints: [] })).toBe(true);
  expect(isGuideBlank({ say: ' ', blocks: [], hints: [''], demoMediaId: '' })).toBe(true);
  expect(guideProblem({ say: '', blocks: [], hints: [''] })).toBeNull();
  // Chỉ chọn ảnh hay chỉ một khối thì đã là đang soạn: thiếu lời là lỗi.
  expect(guideProblem({ say: '', blocks: [], hints: [], demoMediaId: 'abc' })).toBe('sayEmpty');
  expect(guideProblem({ say: '', blocks: ['onflag'], hints: [] })).toBe('sayEmpty');
});

test('nhóm khối theo loại bài', () => {
  expect(blockGroup('BLOCK_JR', 'onflag')).toBe('event');
  expect(blockGroup('BLOCK_JR', 'forward')).toBe('motion');
  expect(blockGroup('BLOCK_JR', 'lạ')).toBe('other');
  expect(blockGroup('BLOCK_STAGE', 'motion_movesteps')).toBe('motion');
  expect(blockGroup('BLOCK_STAGE', 'looks_say')).toBe('looks');
  expect(blockGroup('BLOCK_STAGE', 'zzz_x')).toBe('other');
  expect(blockGroup('CODE_GRID', 'REPEAT')).toBe('control');
  expect(blockGroup('APP_BUILDER', 'Button')).toBe('ui');
  expect(blockGroup('APP_BUILDER', 'Button.Click')).toBe('event');
});

test('nhớ đã xem Bí kíp theo bài trong phiên', () => {
  resetGuideSeen();
  const key = guideKey('c1', 'a1');
  expect(isGuideSeen(key)).toBe(false);
  markGuideSeen(key);
  expect(isGuideSeen(key)).toBe(true);
  // Bài khác chưa xem.
  expect(isGuideSeen(guideKey('c1', 'a2'))).toBe(false);
  // Em khác trên cùng thiết bị: khoá khác, chưa xem.
  expect(guideKey('c1', 'a1', 's1')).not.toBe(guideKey('c1', 'a1', 's2'));
  expect(isGuideSeen(guideKey('c1', 'a1', 's2'))).toBe(false);
});

test('đọc guide của api: sai hình dạng thì bỏ, bài vẫn chạy', () => {
  expect(parseGuide(undefined)).toBeUndefined();
  expect(parseGuide({ say: '', blocks: [] })).toBeUndefined();
  expect(parseGuide({ say: 'x', blocks: 'no' })).toBeUndefined();
  const parsed = parseGuide({ say: 'Chào', blocks: ['onflag', 3], demoUrl: 'https://x/y.gif', hints: [{ text: 'a', speak: true, lang: 'vi' }, { text: '' }, 5], speak: true, autoplay: true });
  expect(parsed).toEqual({ say: 'Chào', blocks: ['onflag'], demoUrl: 'https://x/y.gif', hints: [{ text: 'a', speak: true, lang: 'vi' }], speak: true, autoplay: true });

  const jr = { prompt: [], rubric: { minSprites: 1, minPages: 1, requiredOpcodes: [], minBlocks: 1 }, guide: { say: 'Chào', blocks: [], hints: [] } };
  const withGuide = parseActivity('BLOCK_JR', jr);
  expect(withGuide && guideOf(withGuide)?.say).toBe('Chào');
  // Không có guide: hành vi cũ, không có trường.
  const without = parseActivity('BLOCK_JR', { ...jr, guide: undefined });
  expect(without && guideOf(without)).toBeUndefined();
  expect(without && 'guide' in without).toBe(false);
  // Loại khác không nhận guide.
  const mcq = parseActivity('MCQ', { prompt: [], multiple: false, options: [], guide: { say: 'x', blocks: [], hints: [] } });
  expect(mcq && guideOf(mcq)).toBeUndefined();
});

test('khối dẫn chuyện: SAY, STEP, độ dài, thứ tự, chỉ ở CONTENT', () => {
  const say = (text: string) => ({ type: 'SAY', text });
  const step = (text: string) => ({ type: 'STEP', text });
  expect(storyProblem([say('a'), step('b')], true)).toBeNull();
  expect(storyProblem([{ type: 'TEXT' }, say('a')], true)).toBeNull();
  expect(storyProblem([say(' ')], true)).toEqual({ code: 'storySayEmpty', n: 1 });
  expect(storyProblem([say('x'.repeat(SAY_MAX))], true)).toBeNull();
  expect(storyProblem([say('x'.repeat(SAY_MAX + 1))], true)).toEqual({ code: 'storySayLong', n: 1 });
  expect(storyProblem([say('a'), step('')], true)).toEqual({ code: 'storyStepEmpty', n: 2 });
  expect(storyProblem([say('a'), step('x'.repeat(STEP_MAX))], true)).toBeNull();
  expect(storyProblem([say('a'), step('x'.repeat(STEP_MAX + 1))], true)).toEqual({ code: 'storyStepLong', n: 2 });
  // STEP trước SAY đầu tiên của trang có SAY: lỗi. Trang chỉ có STEP: được.
  expect(storyProblem([step('b'), say('a')], true)).toEqual({ code: 'storyStepFirst', n: 1 });
  expect(storyProblem([step('b'), step('c')], true)).toBeNull();
  // Ngoài CONTENT: không được có.
  expect(storyProblem([say('a')], false)).toEqual({ code: 'storyOnlyContent', n: 1 });
  expect(storyProblem([{ type: 'TEXT' }], false)).toBeNull();
});

test('hành trình của khoá: luật tuổi, tuần, khung lời', () => {
  let n = 0;
  const key = () => `k${n++}`;
  const empty = journeyFromTree({}, key);
  expect(journeyProblem(empty)).toBeNull();
  expect(journeyProblem({ ...empty, ageMin: '5' })).toEqual({ code: 'ageBoth' });
  expect(journeyProblem({ ...empty, ageMin: '2', ageMax: '8' })).toEqual({ code: 'ageRange' });
  expect(journeyProblem({ ...empty, ageMin: '5', ageMax: '19' })).toEqual({ code: 'ageRange' });
  expect(journeyProblem({ ...empty, ageMin: '9', ageMax: '8' })).toEqual({ code: 'ageOrder' });
  expect(journeyProblem({ ...empty, ageMin: '3', ageMax: '18' })).toBeNull();
  expect(journeyProblem({ ...empty, weeks: '0' })).toEqual({ code: 'weeks' });
  expect(journeyProblem({ ...empty, weeks: '105' })).toEqual({ code: 'weeks' });
  expect(journeyProblem({ ...empty, weeks: '104' })).toBeNull();
  const frame = { _k: 'x', say: 'Chào', imageMediaId: '', mood: 'HAPPY' as const };
  expect(journeyProblem({ ...empty, intro: [{ ...frame, say: '' }] })).toEqual({ code: 'introSayEmpty', n: 1 });
  expect(journeyProblem({ ...empty, intro: [frame, { ...frame, say: 'x'.repeat(161) }] })).toEqual({ code: 'introSayLong', n: 2 });
  expect(journeyProblem({ ...empty, intro: [frame, frame, frame, frame, frame] })).toEqual({ code: 'introCount' });
});

test('thân PATCH khoá chỉ có phần đã đổi, xoá bằng clearAge, clearDuration, intro rỗng', () => {
  const base = { ageMin: 5, ageMax: 8, durationWeeks: 24, intro: [{ say: 'Chào', imageMediaId: null, mood: 'WAVE' }] };
  const same = journeyFromTree(base, () => 'k');
  // Không đổi gì: không gửi gì (khoá cũ lưu như trước).
  expect(journeyPatch(same, base)).toEqual({});
  expect(journeyPatch(journeyFromTree({}, () => 'k'), {})).toEqual({});
  expect(journeyPatch({ ...same, ageMin: '6' }, base)).toEqual({ ageMin: 6, ageMax: 8 });
  expect(journeyPatch({ ...same, ageMin: '', ageMax: '' }, base)).toEqual({ clearAge: true });
  expect(journeyPatch({ ...same, weeks: '' }, base)).toEqual({ clearDuration: true });
  expect(journeyPatch({ ...same, weeks: '12' }, base)).toEqual({ durationWeeks: 12 });
  expect(journeyPatch({ ...same, intro: [] }, base)).toEqual({ intro: [] });
  expect(journeyPatch({ ...same, intro: [{ _k: 'a', say: ' Chào bạn ', imageMediaId: 'img', mood: 'HAPPY' }] }, base)).toEqual({ intro: [{ say: 'Chào bạn', imageMediaId: 'img', mood: 'HAPPY' }] });
  // Khoá chưa có độ tuổi mà ô vẫn trống: không gửi clearAge.
  expect(journeyPatch({ ...journeyFromTree({}, () => 'k'), weeks: '10' }, {})).toEqual({ durationWeeks: 10 });
});

test('bản dịch lời mở đầu: đủ mọi khung hoặc trống hết', () => {
  expect(introTranslationProblem(['', ''])).toBeNull();
  expect(introTranslationProblem(['a', 'b'])).toBeNull();
  expect(introTranslationProblem(['a', ''])).toEqual({ code: 'introPartial' });
  expect(introTranslationProblem(['a', 'x'.repeat(161)])).toEqual({ code: 'introLong', n: 2 });
});
