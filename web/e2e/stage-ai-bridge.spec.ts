import { expect, test } from '@playwright/test';
import { MAX_IN_FLIGHT, MAX_REQUEST_CHARS, createAiBridge, parseAiRequest, type AiCalls, type AiReply } from '../src/features/activities/stage/stageAiBridge';

// Nhóm 11, K9: phía cửa sổ cha của cầu nối AI cho Sân khấu Khối. Thuần TypeScript (không iframe, không api): kiểm giao thức, trần và việc không rò rỉ.

type Sent = { message: AiReply; transfer: Transferable[] };

function setup(calls?: Partial<AiCalls>) {
  const sent: Sent[] = [];
  const asked: Array<[string, string, string]> = [];
  const full: AiCalls = {
    translate: async (text, language) => {
      asked.push(['translate', text, language]);
      return `[${language}] ${text}`;
    },
    speech: async (text, language) => {
      asked.push(['speech', text, language]);
      return { data: new ArrayBuffer(8), contentType: 'audio/wav' };
    },
    ...calls,
  };
  const bridge = createAiBridge({ calls: calls === null ? undefined : full, reply: (message, transfer) => sent.push({ message, transfer }), errorCode: (e) => (e instanceof Error ? e.message : 'UNKNOWN') });
  return { bridge, sent, asked };
}

const request = (over: Record<string, unknown> = {}) => ({ type: 'moov:ai', id: 'r1', kind: 'translate', text: 'Hello', language: 'vi', ...over });
const flush = () => new Promise((resolve) => setTimeout(resolve, 0));

test('chỉ nhận tin moov:ai đúng hình dạng; tin hỏng không được trả lời nhưng vẫn là của cầu nối', () => {
  expect(parseAiRequest(request())).toEqual({ id: 'r1', kind: 'translate', text: 'Hello', language: 'vi' });
  for (const bad of [null, 'x', 5, {}, { type: 'moov:changed' }, request({ id: 7 }), request({ id: '' }), request({ id: 'a b' }), request({ id: 'x'.repeat(41) }), request({ kind: 'video' }), request({ text: 5 }), request({ language: null })]) {
    expect(parseAiRequest(bad)).toBeNull();
  }
  const { bridge, sent } = setup();
  expect(bridge.handle(request({ kind: 'video' }))).toBe(true);
  expect(bridge.handle({ type: 'moov:changed' })).toBe(false);
  expect(bridge.handle('moov:ai')).toBe(false);
  expect(sent).toEqual([]);
});

test('dịch: gọi api đúng một lần với chữ và ngôn ngữ, trả kết quả cùng id; đọc: trả ArrayBuffer chuyển quyền sở hữu', async () => {
  const { bridge, sent, asked } = setup();
  expect(bridge.handle(request())).toBe(true);
  expect(bridge.handle(request({ id: 'r2', kind: 'speech', text: 'Xin chào', language: 'en-US' }))).toBe(true);
  await flush();
  expect(asked).toEqual([['translate', 'Hello', 'vi'], ['speech', 'Xin chào', 'en-US']]);
  const translate = sent.find((s) => s.message.id === 'r1')!;
  expect(translate.message).toEqual({ type: 'moov:ai-result', id: 'r1', ok: true, kind: 'translate', text: '[vi] Hello' });
  expect(translate.transfer).toEqual([]);
  const speech = sent.find((s) => s.message.id === 'r2')!;
  expect(speech.message).toMatchObject({ ok: true, kind: 'speech', contentType: 'audio/wav' });
  expect(speech.transfer).toHaveLength(1);
});

test('lỗi của api thành mã lỗi, không kèm câu chữ hay chi tiết nào khác', async () => {
  const { bridge, sent } = setup({ translate: async () => Promise.reject(new Error('STAGE_AI_RATE_LIMITED')) });
  bridge.handle(request());
  await flush();
  expect(sent).toEqual([{ message: { type: 'moov:ai-result', id: 'r1', ok: false, code: 'STAGE_AI_RATE_LIMITED' }, transfer: [] }]);
});

test('chữ quá dài, ngôn ngữ lạ và quá số lượt đang chờ bị từ chối ngay, không gọi api', async () => {
  let release: () => void = () => undefined;
  const gate = new Promise<void>((resolve) => {
    release = resolve;
  });
  const { bridge, sent, asked } = setup({ translate: async (text, language) => { asked.push(['translate', text, language]); await gate; return 'ok'; } } as Partial<AiCalls>);
  bridge.handle(request({ id: 'long', text: 'a'.repeat(MAX_REQUEST_CHARS + 1) }));
  bridge.handle(request({ id: 'lang', language: 'tiếng việt' }));
  bridge.handle(request({ id: 'lang2', language: '../..' }));
  for (let i = 0; i < MAX_IN_FLIGHT + 2; i += 1) bridge.handle(request({ id: `n${i}` }));
  await flush();
  expect(sent.filter((s) => !s.message.ok).map((s) => [s.message.id, (s.message as { code: string }).code])).toEqual([
    ['long', 'STAGE_TEXT_TOO_LONG'],
    ['lang', 'STAGE_LANGUAGE_INVALID'],
    ['lang2', 'STAGE_LANGUAGE_INVALID'],
    [`n${MAX_IN_FLIGHT}`, 'STAGE_AI_BUSY'],
    [`n${MAX_IN_FLIGHT + 1}`, 'STAGE_AI_BUSY'],
  ]);
  expect(asked).toHaveLength(MAX_IN_FLIGHT);
  // Lượt xong thì còn chỗ cho lượt mới.
  release();
  await flush();
  bridge.handle(request({ id: 'again' }));
  await flush();
  expect(sent.some((s) => s.message.id === 'again' && s.message.ok)).toBe(true);
});

test('không có phiên của em (trưng bày, link chạy thử): STAGE_AI_UNAVAILABLE và không gọi gì', async () => {
  const sent: Sent[] = [];
  const bridge = createAiBridge({ reply: (message, transfer) => sent.push({ message, transfer }), errorCode: () => 'UNKNOWN' });
  expect(bridge.handle(request())).toBe(true);
  expect(sent).toEqual([{ message: { type: 'moov:ai-result', id: 'r1', ok: false, code: 'STAGE_AI_UNAVAILABLE' }, transfer: [] }]);
});

test('khung đã đóng thì kết quả đến muộn bị bỏ', async () => {
  let release: (value: string) => void = () => undefined;
  const { bridge, sent } = setup({ translate: () => new Promise<string>((resolve) => { release = resolve; }) });
  bridge.handle(request());
  bridge.destroy();
  release('muộn');
  await flush();
  expect(sent).toEqual([]);
  // Sau khi đóng, yêu cầu mới cũng không được trả lời.
  expect(bridge.handle(request({ id: 'r9' }))).toBe(true);
  expect(sent).toEqual([]);
});
