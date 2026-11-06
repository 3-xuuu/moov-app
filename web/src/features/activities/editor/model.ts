import { isRecord } from '../types';

/**
 * Mô hình dữ liệu của trình soạn bài tập (bản CÓ ĐÁP ÁN, chỉ giáo viên thấy). Hình dạng khớp `ActivityContent` ở api; api vẫn
 * kiểm tra lại mọi thứ (`ActivityCodec`), nên ở đây chỉ cần đủ để sửa và gửi lên đúng.
 *
 * Mỗi mục trong danh sách có `_k`: khoá React cục bộ (danh sách khối, thẻ, chỗ trống không có id riêng ở api). `_k` không bao giờ
 * gửi lên (`serialize` bỏ đi): api từ chối trường lạ. Số (đáp số, sai số) giữ dạng chuỗi lúc sửa để gõ dở "1," hay "-" không mất.
 */

export const ACTIVITY_TYPES = ['CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC'] as const;
export type ActivityType = (typeof ACTIVITY_TYPES)[number];

export function isActivityType(value: unknown): value is ActivityType {
  return typeof value === 'string' && ACTIVITY_TYPES.some((type) => type === value);
}

/** Loại có chấm điểm: chỉ loại này có ô điểm. */
export function isGraded(type: ActivityType): boolean {
  return type !== 'CONTENT' && type !== 'FLASHCARD';
}

type Keyed = { _k: string };

export type EBlock = Keyed &
  (
    | { type: 'TEXT'; markdown: string }
    | { type: 'IMAGE'; mediaId: string; alt: string }
    | { type: 'AUDIO'; mediaId: string }
    | { type: 'VIDEO'; url: string }
    // Biểu thức mỗi dòng một cái; khoảng giữ dạng chuỗi lúc gõ, đổi thành số khi gửi.
    | { type: 'GRAPH'; expressions: string; xMin: string; xMax: string; yMin: string; yMax: string }
  );

export type EContent =
  | { type: 'CONTENT'; blocks: EBlock[] }
  | { type: 'FLASHCARD'; cards: (Keyed & { front: string; back: string; imageMediaId: string; audioMediaId: string })[] }
  | { type: 'MCQ'; prompt: EBlock[]; options: (Keyed & { id: string; text: string; correct: boolean })[]; multiple: boolean; explanation: string }
  | { type: 'FILL_BLANK'; text: string; blanks: (Keyed & { answers: string[]; caseSensitive: boolean })[]; explanation: string }
  | { type: 'MATCH'; pairs: (Keyed & { id: string; left: string; right: string; leftImageMediaId: string })[]; explanation: string }
  | { type: 'ORDER'; items: (Keyed & { id: string; text: string })[]; explanation: string }
  | { type: 'NUMERIC'; prompt: EBlock[]; answer: string; tolerance: string; unit: string; explanation: string };

/** Khoá cục bộ và id ngắn cho mục mới. Id mục của api là `[a-z0-9]{1,12}`: 8 ký tự hex đầu của uuid. */
export const newKey = (): string => crypto.randomUUID();
export const newId = (): string => crypto.randomUUID().replaceAll('-', '').slice(0, 8);

export const newTextBlock = (): EBlock => ({ _k: newKey(), type: 'TEXT', markdown: '' });

/** Nội dung trống của loại bài mới, đủ số mục tối thiểu để form không trống trơn. */
export function blankContent(type: ActivityType): EContent {
  switch (type) {
    case 'CONTENT':
      return { type, blocks: [newTextBlock()] };
    case 'FLASHCARD':
      return { type, cards: [{ _k: newKey(), front: '', back: '', imageMediaId: '', audioMediaId: '' }] };
    case 'MCQ':
      return {
        type,
        prompt: [newTextBlock()],
        options: [
          { _k: newKey(), id: newId(), text: '', correct: true },
          { _k: newKey(), id: newId(), text: '', correct: false },
        ],
        multiple: false,
        explanation: '',
      };
    case 'FILL_BLANK':
      return { type, text: 'I {{1}} a student.', blanks: [{ _k: newKey(), answers: [''], caseSensitive: false }], explanation: '' };
    case 'MATCH':
      return {
        type,
        pairs: [
          { _k: newKey(), id: newId(), left: '', right: '', leftImageMediaId: '' },
          { _k: newKey(), id: newId(), left: '', right: '', leftImageMediaId: '' },
        ],
        explanation: '',
      };
    case 'ORDER':
      return {
        type,
        items: [
          { _k: newKey(), id: newId(), text: '' },
          { _k: newKey(), id: newId(), text: '' },
        ],
        explanation: '',
      };
    case 'NUMERIC':
      return { type, prompt: [newTextBlock()], answer: '', tolerance: '0', unit: '', explanation: '' };
  }
}

// ── Đọc từ api ────────────────────────────────────────────────────────────────

function str(value: unknown): string {
  return typeof value === 'string' ? value : '';
}

function items<T>(value: unknown, parse: (entry: Record<string, unknown>) => T | null): T[] | null {
  if (!Array.isArray(value)) return null;
  const out: T[] = [];
  for (const entry of value) {
    const parsed = isRecord(entry) ? parse(entry) : null;
    if (parsed === null) return null;
    out.push(parsed);
  }
  return out;
}

function parseBlock(entry: Record<string, unknown>): EBlock | null {
  const _k = newKey();
  switch (entry.type) {
    case 'TEXT':
      return { _k, type: 'TEXT', markdown: str(entry.markdown) };
    case 'IMAGE':
      return { _k, type: 'IMAGE', mediaId: str(entry.mediaId), alt: str(entry.alt) };
    case 'AUDIO':
      return { _k, type: 'AUDIO', mediaId: str(entry.mediaId) };
    case 'VIDEO':
      return { _k, type: 'VIDEO', url: str(entry.url) };
    case 'GRAPH': {
      const { expressions, xMin, xMax, yMin, yMax } = entry;
      if (!Array.isArray(expressions) || typeof xMin !== 'number' || typeof xMax !== 'number' || typeof yMin !== 'number' || typeof yMax !== 'number') return null;
      return { _k, type: 'GRAPH', expressions: expressions.filter((e): e is string => typeof e === 'string').join('\n'), xMin: String(xMin), xMax: String(xMax), yMin: String(yMin), yMax: String(yMax) };
    }
    default:
      return null;
  }
}

const num = (value: unknown): string => (typeof value === 'number' ? String(value) : '');

/** Dựng state sửa từ JSON của api; hình dạng lạ trả `null` (màn hình báo lỗi, không sửa nhầm). */
export function parseContent(type: ActivityType, raw: unknown): EContent | null {
  if (!isRecord(raw)) return null;
  const explanation = str(raw.explanation);
  switch (type) {
    case 'CONTENT': {
      const blocks = items(raw.blocks, parseBlock);
      return blocks ? { type, blocks } : null;
    }
    case 'FLASHCARD': {
      const cards = items(raw.cards, (c) => ({ _k: newKey(), front: str(c.front), back: str(c.back), imageMediaId: str(c.imageMediaId), audioMediaId: str(c.audioMediaId) }));
      return cards ? { type, cards } : null;
    }
    case 'MCQ': {
      const prompt = items(raw.prompt, parseBlock);
      const options = items(raw.options, (o) => ({ _k: newKey(), id: str(o.id), text: str(o.text), correct: o.correct === true }));
      return prompt && options ? { type, prompt, options, multiple: raw.multiple === true, explanation } : null;
    }
    case 'FILL_BLANK': {
      const blanks = items(raw.blanks, (b) => ({
        _k: newKey(),
        answers: Array.isArray(b.answers) ? b.answers.filter((a): a is string => typeof a === 'string') : [],
        caseSensitive: b.caseSensitive === true,
      }));
      return blanks ? { type, text: str(raw.text), blanks, explanation } : null;
    }
    case 'MATCH': {
      const pairs = items(raw.pairs, (p) => ({ _k: newKey(), id: str(p.id), left: str(p.left), right: str(p.right), leftImageMediaId: str(p.leftImageMediaId) }));
      return pairs ? { type, pairs, explanation } : null;
    }
    case 'ORDER': {
      const list = items(raw.items, (i) => ({ _k: newKey(), id: str(i.id), text: str(i.text) }));
      return list ? { type, items: list, explanation } : null;
    }
    case 'NUMERIC': {
      const prompt = items(raw.prompt, parseBlock);
      return prompt ? { type, prompt, answer: num(raw.answer), tolerance: num(raw.tolerance), unit: str(raw.unit), explanation } : null;
    }
  }
}

// ── Gửi lên api ───────────────────────────────────────────────────────────────

/** Chuỗi trống thành `undefined` (JSON bỏ trường): id media và lời giải trống là "không có", không phải chuỗi rỗng. */
const orUndefined = (value: string): string | undefined => (value.trim() === '' ? undefined : value);

/** Số từ ô nhập: nhận cả dấu phẩy thập phân; không phải số hữu hạn thì `null`. */
export function parseDecimal(raw: string): number | null {
  const text = raw.trim();
  // Có cả ký hiệu mũ: số api trả về, như 1.6e-19, được `String()` đổi thành dạng đó, và editor phải đọc lại được dữ liệu của chính nó.
  if (!/^[+-]?(\d+([.,]\d*)?|[.,]\d+)([eE][+-]?\d+)?$/.test(text)) return null;
  const value = Number(text.replace(',', '.'));
  return Number.isFinite(value) ? value : null;
}

function wireBlocks(blocks: EBlock[]) {
  return blocks.map((block) => {
    switch (block.type) {
      case 'TEXT':
        return { type: block.type, markdown: block.markdown };
      case 'IMAGE':
        return { type: block.type, mediaId: block.mediaId, alt: orUndefined(block.alt) };
      case 'AUDIO':
        return { type: block.type, mediaId: block.mediaId };
      case 'VIDEO':
        return { type: block.type, url: block.url.trim() };
      case 'GRAPH':
        return {
          type: block.type,
          expressions: block.expressions.split('\n').map((line) => line.trim()).filter((line) => line !== ''),
          xMin: parseDecimal(block.xMin),
          xMax: parseDecimal(block.xMax),
          yMin: parseDecimal(block.yMin),
          yMax: parseDecimal(block.yMax),
        };
    }
  });
}

/** JSON gửi lên: bỏ `_k`, chuỗi trống thành vắng mặt, số đổi từ chuỗi. */
export function serialize(content: EContent): Record<string, unknown> {
  switch (content.type) {
    case 'CONTENT':
      return { blocks: wireBlocks(content.blocks) };
    case 'FLASHCARD':
      return { cards: content.cards.map((c) => ({ front: c.front, back: c.back, imageMediaId: orUndefined(c.imageMediaId), audioMediaId: orUndefined(c.audioMediaId) })) };
    case 'MCQ':
      return {
        prompt: wireBlocks(content.prompt),
        options: content.options.map((o) => ({ id: o.id, text: o.text, correct: o.correct })),
        multiple: content.multiple,
        explanation: orUndefined(content.explanation),
      };
    case 'FILL_BLANK':
      return {
        text: content.text,
        blanks: content.blanks.map((b) => ({ answers: b.answers.map((a) => a.trim()).filter((a) => a !== ''), caseSensitive: b.caseSensitive })),
        explanation: orUndefined(content.explanation),
      };
    case 'MATCH':
      return { pairs: content.pairs.map((p) => ({ id: p.id, left: p.left, right: p.right, leftImageMediaId: orUndefined(p.leftImageMediaId) })), explanation: orUndefined(content.explanation) };
    case 'ORDER':
      return { items: content.items.map((i) => ({ id: i.id, text: i.text })), explanation: orUndefined(content.explanation) };
    case 'NUMERIC':
      return {
        prompt: wireBlocks(content.prompt),
        answer: parseDecimal(content.answer),
        tolerance: parseDecimal(content.tolerance),
        unit: orUndefined(content.unit),
        explanation: orUndefined(content.explanation),
      };
  }
}

/** Props chung của editor từng loại: nhận nội dung của đúng loại đó và trả nội dung mới. */
export type EditorProps<K extends EContent['type']> = {
  content: Extract<EContent, { type: K }>;
  onChange: (content: Extract<EContent, { type: K }>) => void;
};

/** Mọi khối của nội dung (đề bài hoặc trang), để kiểm tra chung trước khi gửi. */
export function blocksOf(content: EContent): EBlock[] {
  switch (content.type) {
    case 'CONTENT':
      return content.blocks;
    case 'MCQ':
    case 'NUMERIC':
      return content.prompt;
    default:
      return [];
  }
}

/** Khối đồ thị có khoảng không phải số, hoặc không có biểu thức nào: báo ngay ở trình duyệt thay vì lỗi chung của api. */
export function hasInvalidGraph(content: EContent): boolean {
  return blocksOf(content).some(
    (block) =>
      block.type === 'GRAPH' &&
      (block.expressions.trim() === '' || [block.xMin, block.xMax, block.yMin, block.yMax].some((value) => parseDecimal(value) === null)),
  );
}
