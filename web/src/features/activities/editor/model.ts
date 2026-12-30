import { checkBlocks, type ComponentType, type Project } from '../../workshop/model';
import { AI_WRITING_TASKS, aiPointLines, aiPointsValid, aiTaskIndex } from '../writing/aiTasks';
import { TALK_CUES_MAX, TALK_CUE_LENGTH, TALK_PREP_MAX, TALK_SECONDS_MAX, TALK_SECONDS_MIN, talkHasCues, talkHasInfo, talkTask } from '../talk/talkTasks';
import { subjectTypes } from '@/shared/courseSubjects';
import { isRecord, MOODS, PHASES, type Mood, type Phase } from '../types';
import { guideProblem, isGuideBlank, type GuideProblem } from '../story/guide';
import { storyProblem, type StoryCode } from './storyRules';
import { ALL_BLOCKS, countBlocks, countCoins, runGrid, type BlockType, type ProgramNode } from '../code-grid/gridRunner';
import { READING_MAX_WORDS, readingWords } from '../speaking/reading';

/**
 * Mô hình dữ liệu của trình soạn bài tập (bản CÓ ĐÁP ÁN, chỉ giáo viên thấy). Hình dạng khớp `ActivityContent` ở api; api vẫn
 * kiểm tra lại mọi thứ (`ActivityCodec`), nên ở đây chỉ cần đủ để sửa và gửi lên đúng.
 *
 * Mỗi mục trong danh sách có `_k`: khoá React cục bộ (danh sách khối, thẻ, chỗ trống không có id riêng ở api). `_k` không bao giờ
 * gửi lên (`serialize` bỏ đi): api từ chối trường lạ. Số (đáp số, sai số) giữ dạng chuỗi lúc sửa để gõ dở "1," hay "-" không mất.
 */

export const ACTIVITY_TYPES = ['CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'TALK', 'CODE_GRID', 'PASSAGE', 'LISTENING', 'CODE_TEXT', 'APP_BUILDER', 'BLOCK_STAGE', 'BLOCK_JR'] as const;
export type ActivityType = (typeof ACTIVITY_TYPES)[number];

/** Loại không có trong đề thi (api `ActivityService.checkExamRules`): nói tự do, lập trình Robot, lập trình bằng chữ, Xưởng App, Sân khấu Khối, Sân khấu Bé. */
const NOT_IN_EXAMS: readonly ActivityType[] = ['TALK', 'CODE_GRID', 'CODE_TEXT', 'APP_BUILDER', 'BLOCK_STAGE', 'BLOCK_JR'];
/** Bài dự án: có trong đề thi CHỨNG CHỈ (phần thực hành, Nhóm 11 K5c phần B), không có ở đề khác. */
const PROJECT_TYPES: readonly ActivityType[] = ['APP_BUILDER', 'BLOCK_STAGE', 'BLOCK_JR'];

/**
 * Loại thêm được vào bài học: bài viết (WRITING, không chấm) có ở cả đề thi và bài học (luyện tập); các loại ở `NOT_IN_EXAMS` chỉ ở bài học thường, trừ bài dự án ở đề có vai trò thi chứng chỉ (`certExam`).
 */
export function typesFor(exam: boolean, certExam = false): ActivityType[] {
  return exam ? ACTIVITY_TYPES.filter((type) => !NOT_IN_EXAMS.includes(type) || (certExam && PROJECT_TYPES.includes(type))) : [...ACTIVITY_TYPES];
}

/**
 * Loại thêm được chia theo môn của khoá: `main` là dạng của môn (hiện sẵn), `other` là phần còn lại (sau nút "Dạng khác"). Môn chỉ GỢI Ý: api không chặn soạn tay dạng ngoài môn,
 * nên `main` và `other` cộng lại luôn bằng `typesFor(exam)`.
 */
export function typesForSubject(exam: boolean, subject: unknown, certExam = false): { main: ActivityType[]; other: ActivityType[] } {
  const all = typesFor(exam, certExam);
  const suggested = subjectTypes(subject);
  return { main: all.filter((type) => suggested.includes(type)), other: all.filter((type) => !suggested.includes(type)) };
}

/** Loại giáo viên bật được Auto-Hint (gợi ý AI khi em làm sai): chỉ loại có đáp án máy chấm được, và chỉ ngoài đề thi (api `ActivityService.checkHint`). */
export function isHintable(type: ActivityType, exam: boolean): boolean {
  // Bài dự án (Nhóm 10, H1) gợi ý theo tiêu chí còn thiếu; cùng danh sách với `ActivityType.hintable` của api.
  return !exam && (type === 'MCQ' || type === 'FILL_BLANK' || type === 'NUMERIC' || type === 'MATCH' || type === 'ORDER' || type === 'PASSAGE' || type === 'DIALOGUE' || type === 'APP_BUILDER' || type === 'BLOCK_STAGE' || type === 'BLOCK_JR');
}

export function isActivityType(value: unknown): value is ActivityType {
  return typeof value === 'string' && ACTIVITY_TYPES.some((type) => type === value);
}

/** Loại có chấm điểm: chỉ loại này có ô điểm (khớp `ActivityType.scored()` ở api: bài viết lưu cho giáo viên đọc và bài nói tự do đều 0 điểm). */
export function isGraded(type: ActivityType): boolean {
  return type !== 'CONTENT' && type !== 'FLASHCARD' && type !== 'WRITING' && type !== 'TALK';
}

type Keyed = { _k: string };

export type PassageKind = 'MCQ' | 'TFNG' | 'FILL';
export type PassageTfng = 'TRUE' | 'FALSE' | 'NOT_GIVEN';
export type EPassageQuestion = Keyed & EMedia & {
  id: string;
  kind: PassageKind;
  prompt: string;
  options: (Keyed & EMedia & { id: string; text: string; correct: boolean })[];
  multiple: boolean;
  tfng: PassageTfng;
  fillAnswers: string;
  caseSensitive: boolean;
};

export type ListeningVoice = 'female' | 'male';
/** Một dòng lời băng lúc sửa; `who` là người nói thứ mấy (độc thoại thì không dùng). */
export type EListeningLine = Keyed & { id: string; who: 0 | 1; text: string };
/** Khớp giới hạn của bài nghe ở api: lời băng tối đa 20 dòng, tổng 1.500 ký tự; 1 đến 10 câu hỏi. */
export const LISTENING_MAX_LINES = 20;
export const LISTENING_MAX_CHARS = 1500;
export const LISTENING_MAX_QUESTIONS = 10;
export const LISTENING_DEFAULT_PLAYS = 2;
export const newListeningLine = (who: 0 | 1 = 0): EListeningLine => ({ _k: newKey(), id: newId(), who, text: '' });
export const otherVoice = (voice: ListeningVoice): ListeningVoice => (voice === 'female' ? 'male' : 'female');

export type EBlock = Keyed &
  (
    | { type: 'TEXT'; markdown: string }
    | { type: 'IMAGE'; mediaId: string; alt: string }
    | { type: 'AUDIO'; mediaId: string }
    // Đúng một trong hai: link YouTube, Vimeo (`url`) hay file tải lên (`mediaId`).
    | { type: 'VIDEO'; url: string; mediaId?: string }
    // Biểu thức mỗi dòng một cái; khoảng giữ dạng chuỗi lúc gõ, đổi thành số khi gửi.
    | { type: 'GRAPH'; expressions: string; xMin: string; xMax: string; yMin: string; yMax: string }
    // Khối dẫn chuyện (Nhóm 13, chỉ ở trang CONTENT): lời robot kèm cảm xúc, và một bước "thử tay" kèm ảnh tuỳ chọn (id media, trống là không có). Luật ở `storyRules.ts`.
    | { type: 'SAY'; text: string; mood: Mood }
    | { type: 'STEP'; text: string; mediaId: string }
  );

/**
 * Bí kíp của bài thực hành (Nhóm 13): lời robot, tối đa 6 khối cần dùng (tên theo loại bài), ảnh ví dụ (id media, trống là không có), tối đa 3 gợi ý. Công khai với học sinh: gợi ý không được chứa đáp án.
 * Trống hoàn toàn thì không gửi `guide` (`wireGuide`).
 */
export type EGuide = { say: string; blocks: string[]; demoMediaId: string; hints: string[] };
export const blankGuide = (): EGuide => ({ say: '', blocks: [], demoMediaId: '', hints: [] });

/** Ảnh và âm thanh tuỳ chọn của một đáp án, mục hay câu hỏi (id media). Vắng là không có. */
export type EMedia = { imageMediaId?: string; audioMediaId?: string };

export type EContent =
  | { type: 'CONTENT'; blocks: EBlock[]; phase?: Phase | '' }
  | { type: 'FLASHCARD'; cards: (Keyed & { id: string; front: string; back: string; phonetic: string; example: string; imageMediaId: string; audioMediaId: string; videoMediaId?: string })[] }
  | { type: 'MCQ'; prompt: EBlock[]; options: (Keyed & EMedia & { id: string; text: string; correct: boolean })[]; multiple: boolean; explanation: string }
  | { type: 'FILL_BLANK'; prompt: EBlock[]; text: string; blanks: (Keyed & { answers: string[]; caseSensitive: boolean })[]; explanation: string }
  | { type: 'MATCH'; prompt: EBlock[]; pairs: (Keyed & { id: string; left: string; right: string; leftImageMediaId: string; leftAudioMediaId?: string; rightImageMediaId?: string; rightAudioMediaId?: string })[]; explanation: string }
  | { type: 'ORDER'; prompt: EBlock[]; items: (Keyed & EMedia & { id: string; text: string })[]; explanation: string }
  | { type: 'NUMERIC'; prompt: EBlock[]; answer: string; tolerance: string; unit: string; explanation: string }
  | { type: 'DIALOGUE'; prompt?: EBlock[]; partnerName: string; turns: ETurn[]; explanation: string }
  // Số từ tối đa chỉ là gợi ý cho học sinh (api không chặn theo số từ); giữ chuỗi lúc gõ, trống là không giới hạn.
  // `aiTask` là 'RUBRIC/TASK_TYPE' hay '' (không cài AI chấm nháp); `aiPoints` mỗi dòng một ý.
  | { type: 'WRITING'; prompt: EBlock[]; minWords: string; maxWords: string; aiTask: string; aiPoints: string; aiFacts: string }
  // Luyện nói: đề bài tuỳ chọn và các câu em đọc thành tiếng (công khai, không có đáp án); giọng mẫu của giáo viên tuỳ chọn.
  | { type: 'SPEAKING'; prompt: EBlock[]; sentences: (Keyed & { id: string; text: string; audioMediaId: string })[] }
  // Lập trình Robot (B24): lưới là danh sách chuỗi (ký tự ô theo `GridRunner`), khối cho phép, hai mốc giữ dạng chuỗi lúc gõ, lời giải mẫu là cây khối (ĐÁP ÁN, chỉ Studio thấy).
  // Bài đọc kèm câu con (B25): phần đề (khối chữ, ảnh, audio) và tối đa 15 câu con. Đáp án điền từ giữ mỗi dòng một đáp án chấp nhận được lúc gõ.
  | { type: 'TALK'; /** `rubric/taskType`, trống khi chưa chọn. */ task: string; prompt: EBlock[]; /** Ý gợi IELTS phần 2, mỗi dòng một ý. */ cues: string; info: EBlock[]; prepSeconds: string; talkSeconds: string; visualFacts: string }
  | { type: 'PASSAGE'; blocks: EBlock[]; questions: EPassageQuestion[]; explanation: string }
  // Bài nghe: lời băng (độc thoại hay hội thoại hai người, mỗi người một giọng), một file âm thanh cho cả bài (id media, trống là chưa có), số lần nghe (0 là không giới hạn),
  // câu con như PASSAGE. `audioScriptHash` là băm lời băng lúc tạo bằng AI; null khi file là của giáo viên. Khác băm của lời băng đang sửa thì âm thanh đã cũ.
  | { type: 'LISTENING'; prompt?: EBlock[]; dialogue: boolean; speakers: [{ name: string; voice: ListeningVoice }, { name: string; voice: ListeningVoice }]; lines: EListeningLine[]; audioMediaId: string; audioScriptHash: string | null; maxPlays: number; questions: EPassageQuestion[]; explanation: string }
  // Lập trình bằng chữ (B27): đề, ngôn ngữ, mã khởi đầu, giờ mỗi test (chuỗi lúc gõ), bộ test (đầu vào, đầu ra mong đợi, ẩn), lời giải mẫu (ĐÁP ÁN, chỉ Studio thấy).
  // `verified`: lời giải mẫu đã chạy ĐÚNG hết bộ test ở trình duyệt này (server không chạy mã nên không kiểm được); chỉ ở editor, không gửi lên api; sửa bất cứ gì liên quan thì về false.
  // Xưởng App (B28, A14): dự án mẫu (điểm xuất phát của học sinh), rubric (thành phần, sự kiện bắt buộc, số khối tối thiểu giữ dạng chuỗi lúc gõ) và media của bài (id; học sinh chỉ chọn được những media này).
  | { type: 'APP_BUILDER'; prompt: EBlock[]; project: Project; requiredComponents: ComponentType[]; requiredEvents: string[]; minBlocks: string; imageMediaIds: string[]; audioMediaIds: string[]; explanation: string; guide: EGuide }
  // Sân khấu Khối (S3): đề, dự án mẫu (id media loại PROJECT, trống là sân khấu trống), rubric (tên sprite mỗi dòng một tên; khối và sự kiện là mã opcode của Scratch; số khối giữ chuỗi lúc gõ).
  | { type: 'BLOCK_STAGE'; prompt: EBlock[]; starterMediaId: string; requiredSprites: string; requiredOpcodes: string[]; requiredEvents: string[]; minBlocks: string; minSprites: string; explanation: string; guide: EGuide }
  | { type: 'BLOCK_JR'; prompt: EBlock[]; starterMediaId: string; minSprites: string; minPages: string; requiredOpcodes: string[]; minBlocks: string; explanation: string; guide: EGuide }
  | { type: 'CODE_TEXT'; prompt: EBlock[]; language: 'PYTHON' | 'JAVASCRIPT'; starterCode: string; timeLimitSeconds: string; tests: ECodeTest[]; sampleSolution: string; explanation: string; verified: boolean }
  | { type: 'CODE_GRID'; prompt: EBlock[]; rows: string[]; allowedBlocks: BlockType[]; maxBlocks: string; starBlocks: string; sampleSolution: ProgramNode[]; explanation: string; guide: EGuide };

/**
 * Một lượt của hội thoại (api `ActivityContent.Dialogue.Turn`). Lời nhân vật có `text` và audio tuỳ chọn; lượt học sinh chỉ có các
 * câu để chọn (2 tới 4, đúng một câu đúng). Editor giữ cả hai nhóm trường cho mọi lượt, `serialize` chỉ gửi nhóm của người nói.
 */
export type ETurnOption = Keyed & EMedia & { id: string; text: string; correct: boolean };
export type ETurn = Keyed & { id: string; speaker: 'PARTNER' | 'STUDENT'; text: string; audioMediaId: string; options: ETurnOption[] };

export const DIALOGUE_MAX_TURNS = 20;
export const DIALOGUE_MAX_OPTIONS = 4;
export const WRITING_MAX_WORDS = 2000;
/** Khớp `ActivityContent.Speaking`: tối đa 20 câu, mỗi câu tối đa 200 ký tự. */
export const SPEAKING_MAX_SENTENCES = 20;
/** Khớp `GridPrograms`: lưới tối đa 10 cột 8 hàng, chương trình tối đa 50 khối. */
export const GRID_MAX_WIDTH = 10;
export const GRID_MAX_HEIGHT = 8;
export const GRID_MAX_BLOCKS = 50;
/** Khớp `ActivityContent.Passage`: tối đa 15 câu con, mỗi câu tối đa 6 đáp án và 10 đáp án điền từ. */
export const PASSAGE_MAX_QUESTIONS = 15;
export const PASSAGE_MAX_OPTIONS = 6;

/** Khoá cục bộ và id ngắn cho mục mới. Id mục của api là `[a-z0-9]{1,12}`: 8 ký tự hex đầu của uuid. */
export const newKey = (): string => crypto.randomUUID();

/** Thẻ từ vựng trống (id để api suy từ mặt trước lúc lưu). */
export const newCard = () => ({ _k: newKey(), id: '', front: '', back: '', phonetic: '', example: '', imageMediaId: '', audioMediaId: '' });
export const newId = (): string => crypto.randomUUID().replaceAll('-', '').slice(0, 8);

/** Một test của bài lập trình bằng chữ (api `ActivityContent.CodeText.TestCase`). */
export type ECodeTest = Keyed & { id: string; input: string; expected: string; hidden: boolean };
export const CODE_MAX = 20_000;
export const CODE_IO_MAX = 2_000;
export const CODE_TESTS_MAX = 20;
/** Trùng `ActivityContent.CodeText.MAX_TOTAL` ở api, trừ phần dự phòng cho đề bài và khung JSON. */
export const CODE_TOTAL_MAX = 100_000;
export const newCodeTest = (): ECodeTest => ({ _k: newKey(), id: newId(), input: '', expected: '', hidden: false });
export const newSentence = () => ({ _k: newKey(), id: newId(), text: '', audioMediaId: '' });

export const newTextBlock = (): EBlock => ({ _k: newKey(), type: 'TEXT', markdown: '' });

export const newOption = (correct: boolean): ETurnOption => ({ _k: newKey(), id: newId(), text: '', correct });
export const newTurn = (speaker: ETurn['speaker']): ETurn => ({
  _k: newKey(),
  id: newId(),
  speaker,
  text: '',
  audioMediaId: '',
  options: speaker === 'STUDENT' ? [newOption(true), newOption(false)] : [],
});

/** Câu con trống của bài đọc: trắc nghiệm có sẵn hai đáp án (đáp án đầu đúng) để form không trống trơn. */
export const newPassageQuestion = (kind: PassageKind): EPassageQuestion => ({
  _k: newKey(),
  id: newId(),
  kind,
  prompt: '',
  options: kind === 'MCQ' ? [{ _k: newKey(), id: newId(), text: '', correct: true }, { _k: newKey(), id: newId(), text: '', correct: false }] : [],
  multiple: false,
  tfng: 'TRUE',
  fillAnswers: '',
  caseSensitive: false,
});

/** Nội dung trống của loại bài mới, đủ số mục tối thiểu để form không trống trơn. */
export function blankContent(type: ActivityType): EContent {
  switch (type) {
    case 'CONTENT':
      return { type, blocks: [newTextBlock()] };
    case 'FLASHCARD':
      return { type, cards: [newCard()] };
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
      return { type, prompt: [], text: 'I {{1}} a student.', blanks: [{ _k: newKey(), answers: [''], caseSensitive: false }], explanation: '' };
    case 'MATCH':
      return {
        type,
        prompt: [],
        pairs: [
          { _k: newKey(), id: newId(), left: '', right: '', leftImageMediaId: '' },
          { _k: newKey(), id: newId(), left: '', right: '', leftImageMediaId: '' },
        ],
        explanation: '',
      };
    case 'ORDER':
      return {
        type,
        prompt: [],
        items: [
          { _k: newKey(), id: newId(), text: '' },
          { _k: newKey(), id: newId(), text: '' },
        ],
        explanation: '',
      };
    case 'NUMERIC':
      return { type, prompt: [newTextBlock()], answer: '', tolerance: '0', unit: '', explanation: '' };
    case 'DIALOGUE':
      return { type, partnerName: '', turns: [newTurn('PARTNER'), newTurn('STUDENT')], explanation: '' };
    case 'WRITING':
      return { type, prompt: [newTextBlock()], minWords: '', maxWords: '', aiTask: '', aiPoints: '', aiFacts: '' };
    case 'SPEAKING':
      return { type, prompt: [], sentences: [newSentence()] };
    case 'TALK':
      return { type, task: '', prompt: [newTextBlock()], cues: '', info: [], prepSeconds: '30', talkSeconds: '60', visualFacts: '' };
    case 'PASSAGE':
      return { type, blocks: [newTextBlock()], questions: [newPassageQuestion('MCQ')], explanation: '' };
    case 'LISTENING':
      return { type, dialogue: false, speakers: [{ name: '', voice: 'female' }, { name: '', voice: 'male' }], lines: [newListeningLine()], audioMediaId: '', audioScriptHash: null, maxPlays: LISTENING_DEFAULT_PLAYS, questions: [newPassageQuestion('MCQ')], explanation: '' };
    case 'BLOCK_STAGE':
      return { type, prompt: [newTextBlock()], starterMediaId: '', requiredSprites: '', requiredOpcodes: [], requiredEvents: ['event_whenflagclicked'], minBlocks: '2', minSprites: '0', explanation: '', guide: blankGuide() };
    // Bài mẫu: một nhân vật, bấm cờ xanh cho nó đi (giáo viên sửa theo bài).
    case 'BLOCK_JR':
      return { type, prompt: [newTextBlock()], starterMediaId: '', minSprites: '1', minPages: '1', requiredOpcodes: ['onflag', 'forward'], minBlocks: '2', explanation: '', guide: blankGuide() };
    // Bài mẫu chạy được ngay: cộng hai số bằng Python. `verified: false`: giáo viên phải chạy lời giải mẫu một lần trước khi lưu.
    // Dự án mẫu có sẵn một nút và một nhãn; rubric đòi nút, nhãn và sự kiện bấm nút (giáo viên sửa theo bài).
    case 'APP_BUILDER':
      return {
        type,
        prompt: [newTextBlock()],
        project: {
          design: {
            components: [
              { id: 'Button1', type: 'Button', parent: null, props: { Text: 'Nút', Enabled: true, BackgroundColor: '#2563eb' } },
              { id: 'Label1', type: 'Label', parent: null, props: { Text: 'Nhãn', FontSize: 18, TextColor: '#111827' } },
            ],
          },
          blocks: [],
        },
        requiredComponents: ['Button', 'Label'],
        requiredEvents: ['Button.Click'],
        minBlocks: '3',
        imageMediaIds: [],
        audioMediaIds: [],
        explanation: '',
        guide: blankGuide(),
      };
    case 'CODE_TEXT':
      return {
        type,
        prompt: [newTextBlock()],
        language: 'PYTHON',
        starterCode: '',
        timeLimitSeconds: '3',
        tests: [{ ...newCodeTest(), input: '2 3', expected: '5' }, { ...newCodeTest(), input: '10 20', expected: '30', hidden: true }],
        sampleSolution: 'a, b = map(int, input().split())\nprint(a + b)\n',
        explanation: '',
        verified: false,
      };
    // Lưới mẫu giải được ngay (đi thẳng 4 ô tới đích bằng một khối lặp), để bài mới hợp lệ và lưu được.
    case 'CODE_GRID':
      return {
        type,
        prompt: [newTextBlock()],
        rows: ['>...*', '.....', '.....', '.....'],
        allowedBlocks: ['FORWARD', 'TURN_LEFT', 'TURN_RIGHT', 'REPEAT'],
        maxBlocks: '8',
        starBlocks: '3',
        sampleSolution: [{ id: 'b1', type: 'REPEAT', times: 4, body: [{ id: 'b2', type: 'FORWARD' }] }],
        explanation: '',
        guide: blankGuide(),
      };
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
      return { _k, type: 'VIDEO', url: str(entry.url), ...optionalIds(entry, ['mediaId']) };
    case 'SAY':
      return { _k, type: 'SAY', text: str(entry.text), mood: MOODS.find((mood) => mood === entry.mood) ?? 'HAPPY' };
    case 'STEP':
      return { _k, type: 'STEP', text: str(entry.text), mediaId: str(entry.imageMediaId) };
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
      const phase = PHASES.find((value) => value === raw.phase);
      return blocks ? (phase ? { type, blocks, phase } : { type, blocks }) : null;
    }
    case 'FLASHCARD': {
      const cards = items(raw.cards, (c) => ({ _k: newKey(), id: str(c.id), front: str(c.front), back: str(c.back), phonetic: str(c.phonetic), example: str(c.example), imageMediaId: str(c.imageMediaId), audioMediaId: str(c.audioMediaId), ...optionalIds(c, ['videoMediaId']) }));
      return cards ? { type, cards } : null;
    }
    case 'MCQ': {
      const prompt = items(raw.prompt, parseBlock);
      const options = items(raw.options, (o) => ({ _k: newKey(), id: str(o.id), text: str(o.text), correct: o.correct === true, ...optionalIds(o, CHOICE_MEDIA) }));
      return prompt && options ? { type, prompt, options, multiple: raw.multiple === true, explanation } : null;
    }
    case 'FILL_BLANK': {
      const blanks = items(raw.blanks, (b) => ({
        _k: newKey(),
        answers: Array.isArray(b.answers) ? b.answers.filter((a): a is string => typeof a === 'string') : [],
        caseSensitive: b.caseSensitive === true,
      }));
      const prompt = raw.prompt === undefined ? [] : items(raw.prompt, parseBlock);
      return blanks && prompt ? { type, prompt, text: str(raw.text), blanks, explanation } : null;
    }
    case 'MATCH': {
      const pairs = items(raw.pairs, (p) => ({ _k: newKey(), id: str(p.id), left: str(p.left), right: str(p.right), leftImageMediaId: str(p.leftImageMediaId), ...optionalIds(p, ['leftAudioMediaId', 'rightImageMediaId', 'rightAudioMediaId']) }));
      const prompt = raw.prompt === undefined ? [] : items(raw.prompt, parseBlock);
      return pairs && prompt ? { type, prompt, pairs, explanation } : null;
    }
    case 'ORDER': {
      const list = items(raw.items, (i) => ({ _k: newKey(), id: str(i.id), text: str(i.text), ...optionalIds(i, CHOICE_MEDIA) }));
      const prompt = raw.prompt === undefined ? [] : items(raw.prompt, parseBlock);
      return list && prompt ? { type, prompt, items: list, explanation } : null;
    }
    case 'NUMERIC': {
      const prompt = items(raw.prompt, parseBlock);
      return prompt ? { type, prompt, answer: num(raw.answer), tolerance: num(raw.tolerance), unit: str(raw.unit), explanation } : null;
    }
    case 'DIALOGUE': {
      const turns = items(raw.turns, parseTurn);
      const prompt = raw.prompt === undefined || raw.prompt === null ? [] : items(raw.prompt, parseBlock);
      return turns && prompt ? { type, ...(prompt.length > 0 ? { prompt } : {}), partnerName: str(raw.partnerName), turns, explanation } : null;
    }
    case 'WRITING': {
      const prompt = items(raw.prompt, parseBlock);
      if (!prompt) return null;
      const guide = isRecord(raw.aiGuide) ? raw.aiGuide : null;
      const lines = Array.isArray(guide?.contentPoints) ? guide.contentPoints.map(str) : [];
      return { type, prompt, minWords: num(raw.minWords), maxWords: num(raw.maxWords), aiTask: guide ? `${str(guide.rubric)}/${str(guide.taskType)}` : '', aiPoints: lines.join('\n'), aiFacts: str(guide?.visualFacts) };
    }
    case 'SPEAKING': {
      const prompt = raw.prompt === undefined || raw.prompt === null ? [] : items(raw.prompt, parseBlock);
      const sentences = items(raw.sentences, (s) => ({ _k: newKey(), id: str(s.id), text: str(s.text), audioMediaId: str(s.audioMediaId) }));
      return prompt && sentences ? { type, prompt, sentences } : null;
    }
    case 'TALK': {
      const prompt = items(raw.prompt, parseBlock);
      const info = raw.info === undefined || raw.info === null ? [] : items(raw.info, parseBlock);
      const cues = Array.isArray(raw.cues) ? raw.cues.map(str).join('\n') : '';
      return prompt && info ? { type, task: `${str(raw.rubric)}/${str(raw.taskType)}`, prompt, cues, info, prepSeconds: num(raw.prepSeconds), talkSeconds: num(raw.talkSeconds), visualFacts: str(raw.visualFacts) } : null;
    }
    case 'PASSAGE': {
      const blocks = items(raw.blocks, parseBlock);
      const questions = items(raw.questions, parseQuestion);
      return blocks && questions ? { type, blocks, questions, explanation } : null;
    }
    case 'LISTENING': {
      const script = items(raw.script ?? [], (line) => ({ id: str(line.id), speaker: str(line.speaker), voice: line.voice === 'male' ? ('male' as const) : ('female' as const), text: str(line.text) }));
      const questions = items(raw.questions, parseQuestion);
      const prompt = raw.prompt === undefined || raw.prompt === null ? [] : items(raw.prompt, parseBlock);
      if (!script || !questions || !prompt) return null;
      const names = [...new Set(script.map((line) => line.speaker).filter((name) => name !== ''))];
      const dialogue = names.length > 0;
      const first = script.find((line) => line.speaker === (names[0] ?? ''))?.voice ?? 'female';
      const second = script.find((line) => dialogue && line.speaker === names[1])?.voice ?? otherVoice(first);
      return {
        type,
        ...(prompt.length > 0 ? { prompt } : {}),
        dialogue,
        speakers: [{ name: names[0] ?? '', voice: first }, { name: names[1] ?? '', voice: second }],
        lines: script.map((line): EListeningLine => ({ _k: newKey(), id: line.id || newId(), who: dialogue && line.speaker === names[1] ? 1 : 0, text: line.text })),
        audioMediaId: str(raw.audioMediaId),
        audioScriptHash: typeof raw.audioScriptHash === 'string' && raw.audioScriptHash !== '' ? raw.audioScriptHash : null,
        maxPlays: typeof raw.maxPlays === 'number' ? raw.maxPlays : LISTENING_DEFAULT_PLAYS,
        questions,
        explanation,
      };
    }
    case 'APP_BUILDER': {
      const prompt = items(raw.prompt, parseBlock);
      const rubric = typeof raw.rubric === 'object' && raw.rubric !== null ? (raw.rubric as Record<string, unknown>) : {};
      const strings = (value: unknown): string[] => (Array.isArray(value) ? value.filter((entry): entry is string => typeof entry === 'string') : []);
      const design = typeof raw.design === 'object' && raw.design !== null && Array.isArray((raw.design as { components?: unknown }).components) ? (raw.design as Project['design']) : null;
      if (!prompt || !design || !Array.isArray(raw.blocks)) return null;
      return {
        type,
        prompt,
        project: { design, blocks: raw.blocks as Project['blocks'] },
        requiredComponents: strings(rubric.requiredComponents) as ComponentType[],
        requiredEvents: strings(rubric.requiredEvents),
        minBlocks: num(rubric.minBlocks),
        imageMediaIds: strings(raw.imageMediaIds),
        audioMediaIds: strings(raw.audioMediaIds),
        explanation,
        guide: readGuide(raw.guide),
      };
    }
    case 'BLOCK_STAGE': {
      const prompt = items(raw.prompt, parseBlock);
      const rubric = typeof raw.rubric === 'object' && raw.rubric !== null ? (raw.rubric as Record<string, unknown>) : {};
      const strings = (value: unknown): string[] => (Array.isArray(value) ? value.filter((entry): entry is string => typeof entry === 'string') : []);
      if (!prompt) return null;
      return {
        type,
        prompt,
        starterMediaId: str(raw.starterMediaId),
        requiredSprites: strings(rubric.requiredSprites).join('\n'),
        requiredOpcodes: strings(rubric.requiredOpcodes),
        requiredEvents: strings(rubric.requiredEvents),
        minBlocks: num(rubric.minBlocks),
        minSprites: num(rubric.minSprites),
        explanation,
        guide: readGuide(raw.guide),
      };
    }
    case 'BLOCK_JR': {
      const prompt = items(raw.prompt, parseBlock);
      const rubric = typeof raw.rubric === 'object' && raw.rubric !== null ? (raw.rubric as Record<string, unknown>) : {};
      if (!prompt) return null;
      return {
        type,
        prompt,
        starterMediaId: str(raw.starterMediaId),
        minSprites: num(rubric.minSprites),
        minPages: num(rubric.minPages),
        requiredOpcodes: Array.isArray(rubric.requiredOpcodes) ? rubric.requiredOpcodes.filter((entry): entry is string => typeof entry === 'string') : [],
        minBlocks: num(rubric.minBlocks),
        explanation,
        guide: readGuide(raw.guide),
      };
    }
    case 'CODE_TEXT': {
      const prompt = items(raw.prompt, parseBlock);
      const tests = items(raw.tests, (t): ECodeTest | null => (typeof t.id === 'string' ? { _k: newKey(), id: t.id, input: str(t.input), expected: str(t.expected), hidden: t.hidden === true } : null));
      const language = raw.language === 'JAVASCRIPT' ? 'JAVASCRIPT' : 'PYTHON';
      // Bài đã lưu thì lời giải mẫu đã qua kiểm lúc lưu; mở lên chưa sửa gì thì coi là đã kiểm (sửa mới đổi về false).
      return prompt && tests ? { type, prompt, language, starterCode: str(raw.starterCode), timeLimitSeconds: num(raw.timeLimitSeconds), tests, sampleSolution: str(raw.sampleSolution), explanation, verified: true } : null;
    }
    case 'CODE_GRID': {
      const prompt = items(raw.prompt, parseBlock);
      const rows = Array.isArray(raw.rows) ? raw.rows.filter((row): row is string => typeof row === 'string') : null;
      const allowed = Array.isArray(raw.allowedBlocks) ? ALL_BLOCKS.filter((block) => (raw.allowedBlocks as unknown[]).includes(block)) : null;
      const sample = parseProgram(raw.sampleSolution);
      return prompt && rows && rows.length > 0 && allowed && sample ? { type, prompt, rows, allowedBlocks: allowed, maxBlocks: num(raw.maxBlocks), starBlocks: num(raw.starBlocks), sampleSolution: sample, explanation, guide: readGuide(raw.guide) } : null;
    }
  }
}

/** Một câu con của PASSAGE hay LISTENING đã lưu. */
function parseQuestion(q: Record<string, unknown>): EPassageQuestion | null {
  if (q.kind !== 'MCQ' && q.kind !== 'TFNG' && q.kind !== 'FILL') return null;
  const options = q.options === undefined || q.options === null ? [] : items(q.options, (o) => ({ _k: newKey(), id: str(o.id), text: str(o.text), correct: o.correct === true, ...optionalIds(o, CHOICE_MEDIA) }));
  if (!options) return null;
  const tfng: PassageTfng = q.answer === 'FALSE' || q.answer === 'NOT_GIVEN' ? q.answer : 'TRUE';
  const fill = Array.isArray(q.answers) ? q.answers.filter((a): a is string => typeof a === 'string').join('\n') : '';
  return { _k: newKey(), id: str(q.id), kind: q.kind, prompt: str(q.prompt), options, multiple: q.multiple === true, tfng, fillAnswers: fill, caseSensitive: q.caseSensitive === true, ...optionalIds(q, CHOICE_MEDIA) };
}

/** Cây khối của api (`GridRunner.Node`): chỉ giữ trường biết, sai hình dạng thì null (màn hình báo lỗi, không sửa nhầm). */
function parseProgram(value: unknown): ProgramNode[] | null {
  if (!Array.isArray(value)) return null;
  const out: ProgramNode[] = [];
  for (const entry of value) {
    if (!isRecord(entry) || typeof entry.id !== 'string') return null;
    const type = ALL_BLOCKS.find((block) => block === entry.type);
    if (!type) return null;
    const node: ProgramNode = { id: entry.id, type };
    if (typeof entry.times === 'number') node.times = entry.times;
    for (const key of ['body', 'then', 'else'] as const) {
      if (entry[key] !== undefined && entry[key] !== null) {
        const children = parseProgram(entry[key]);
        if (!children) return null;
        node[key] = children;
      }
    }
    out.push(node);
  }
  return out;
}

/** Bí kíp đã lưu (api trả `{say, blocks, demoMediaId?, hints: [chữ]}`); không có thì bản trống. */
function readGuide(value: unknown): EGuide {
  if (!isRecord(value)) return blankGuide();
  const strings = (list: unknown): string[] => (Array.isArray(list) ? list.filter((entry): entry is string => typeof entry === 'string') : []);
  return { say: str(value.say), blocks: strings(value.blocks), demoMediaId: str(value.demoMediaId), hints: strings(value.hints) };
}

function parseTurn(entry: Record<string, unknown>): ETurn | null {
  const speaker = entry.speaker;
  if (speaker !== 'PARTNER' && speaker !== 'STUDENT') return null;
  const options = entry.options === undefined || entry.options === null ? [] : items(entry.options, (o) => ({ _k: newKey(), id: str(o.id), text: str(o.text), correct: o.correct === true, ...optionalIds(o, CHOICE_MEDIA) }));
  return options ? { _k: newKey(), id: str(entry.id), speaker, text: str(entry.text), audioMediaId: str(entry.audioMediaId), options } : null;
}

// ── Gửi lên api ───────────────────────────────────────────────────────────────

const CHOICE_MEDIA = ['imageMediaId', 'audioMediaId'] as const;

/** Chỉ giữ các id media CÓ giá trị của `source` (đọc từ api hay từ state): trường trống thì vắng hẳn. */
function optionalIds<K extends string>(source: object, keys: readonly K[]): Partial<Record<K, string>> {
  const out: Partial<Record<K, string>> = {};
  for (const key of keys) {
    const value = (source as Record<string, unknown>)[key];
    if (typeof value === 'string' && value !== '') out[key] = value;
  }
  return out;
}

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

/** `guide` gửi lên: bỏ hẳn khi Bí kíp còn trống (bài không có Bí kíp); chữ giữ nguyên, api tự bỏ khoảng trắng hai đầu. */
function wireGuide(guide: EGuide) {
  if (isGuideBlank(guide)) return undefined;
  return { say: guide.say, blocks: guide.blocks, demoMediaId: orUndefined(guide.demoMediaId), hints: guide.hints };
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
        return block.mediaId ? { type: block.type, mediaId: block.mediaId } : { type: block.type, url: block.url.trim() };
      case 'SAY':
        return { type: block.type, text: block.text, mood: block.mood };
      case 'STEP':
        return { type: block.type, text: block.text, imageMediaId: orUndefined(block.mediaId) };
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
      return { blocks: wireBlocks(content.blocks), phase: content.phase ? content.phase : undefined };
    case 'FLASHCARD':
      // id giữ nguyên khi sửa thẻ (api suy id từ mặt trước nếu để trống): học sinh gửi id này khi bấm "Ôn lại".
      return { cards: content.cards.map((c) => ({ id: orUndefined(c.id), front: c.front, back: c.back, phonetic: orUndefined(c.phonetic), example: orUndefined(c.example), imageMediaId: orUndefined(c.imageMediaId), audioMediaId: orUndefined(c.audioMediaId), ...optionalIds(c, ['videoMediaId']) })) };
    case 'MCQ':
      return {
        prompt: wireBlocks(content.prompt),
        options: content.options.map((o) => ({ id: o.id, text: o.text, correct: o.correct, ...optionalIds(o, CHOICE_MEDIA) })),
        multiple: content.multiple,
        explanation: orUndefined(content.explanation),
      };
    case 'FILL_BLANK':
      return {
        prompt: content.prompt.length > 0 ? wireBlocks(content.prompt) : undefined,
        text: content.text,
        blanks: content.blanks.map((b) => ({ answers: b.answers.map((a) => a.trim()).filter((a) => a !== ''), caseSensitive: b.caseSensitive })),
        explanation: orUndefined(content.explanation),
      };
    case 'MATCH':
      return { prompt: content.prompt.length > 0 ? wireBlocks(content.prompt) : undefined, pairs: content.pairs.map((p) => ({ id: p.id, left: p.left, right: p.right, leftImageMediaId: orUndefined(p.leftImageMediaId), ...optionalIds(p, ['leftAudioMediaId', 'rightImageMediaId', 'rightAudioMediaId']) })), explanation: orUndefined(content.explanation) };
    case 'ORDER':
      return { prompt: content.prompt.length > 0 ? wireBlocks(content.prompt) : undefined, items: content.items.map((i) => ({ id: i.id, text: i.text, ...optionalIds(i, CHOICE_MEDIA) })), explanation: orUndefined(content.explanation) };
    case 'NUMERIC':
      return {
        prompt: wireBlocks(content.prompt),
        answer: parseDecimal(content.answer),
        tolerance: parseDecimal(content.tolerance),
        unit: orUndefined(content.unit),
        explanation: orUndefined(content.explanation),
      };
    case 'DIALOGUE':
      return {
        prompt: content.prompt?.length ? wireBlocks(content.prompt) : undefined,
        partnerName: content.partnerName,
        turns: content.turns.map((turn) =>
          turn.speaker === 'PARTNER'
            ? { id: turn.id, speaker: turn.speaker, text: turn.text, audioMediaId: orUndefined(turn.audioMediaId) }
            : { id: turn.id, speaker: turn.speaker, options: turn.options.map((o) => ({ id: o.id, text: o.text, correct: o.correct, ...optionalIds(o, CHOICE_MEDIA) })) },
        ),
        explanation: orUndefined(content.explanation),
      };
    case 'WRITING':
      return { prompt: wireBlocks(content.prompt), minWords: wordLimit(content.minWords), maxWords: wordLimit(content.maxWords), aiGuide: writingGuide(content) };
    case 'SPEAKING':
      return {
        prompt: content.prompt.length > 0 ? wireBlocks(content.prompt) : undefined,
        sentences: content.sentences.map((s) => ({ id: s.id, text: s.text.trim(), audioMediaId: orUndefined(s.audioMediaId) })),
      };
    case 'TALK': {
      const [rubric, taskType = ''] = content.task.split('/');
      const cues = talkCueLines(content.cues);
      return {
        rubric,
        taskType,
        prompt: wireBlocks(content.prompt),
        cues: talkHasCues(taskType) && cues.length > 0 ? cues : undefined,
        info: talkHasInfo(taskType) && content.info.length > 0 ? wireBlocks(content.info) : undefined,
        prepSeconds: Number(content.prepSeconds),
        talkSeconds: Number(content.talkSeconds),
        visualFacts: talkTask(rubric ?? '', taskType)?.picture ? orUndefined(content.visualFacts) : undefined,
      };
    }
    case 'PASSAGE':
      return {
        blocks: wireBlocks(content.blocks),
        questions: content.questions.map(wireQuestion),
        explanation: orUndefined(content.explanation),
      };
    case 'LISTENING':
      return {
        prompt: content.prompt?.length ? wireBlocks(content.prompt) : undefined,
        script: spokenLines(content).map((line) => ({ id: line.id, speaker: line.speaker, voice: line.voice, text: line.text })),
        audioMediaId: orUndefined(content.audioMediaId),
        // Bỏ file thì bỏ luôn băm: băm chỉ có nghĩa với file AI đã tạo.
        audioScriptHash: content.audioMediaId ? (content.audioScriptHash ?? undefined) : undefined,
        maxPlays: content.maxPlays,
        questions: content.questions.map(wireQuestion),
        explanation: orUndefined(content.explanation),
      };
    case 'APP_BUILDER':
      return {
        prompt: wireBlocks(content.prompt),
        design: content.project.design,
        blocks: content.project.blocks,
        rubric: { requiredComponents: content.requiredComponents, requiredEvents: content.requiredEvents, minBlocks: Number(content.minBlocks.trim() || '0') },
        imageMediaIds: content.imageMediaIds.filter((id) => id !== ''),
        audioMediaIds: content.audioMediaIds.filter((id) => id !== ''),
        explanation: orUndefined(content.explanation),
        guide: wireGuide(content.guide),
      };
    case 'BLOCK_STAGE':
      return {
        prompt: wireBlocks(content.prompt),
        starterMediaId: orUndefined(content.starterMediaId),
        rubric: { requiredSprites: stageSprites(content.requiredSprites), requiredOpcodes: content.requiredOpcodes, requiredEvents: content.requiredEvents, minBlocks: Number(content.minBlocks.trim() || '0'), minSprites: Number(content.minSprites.trim() || '0') },
        explanation: orUndefined(content.explanation),
        guide: wireGuide(content.guide),
      };
    case 'BLOCK_JR':
      return {
        prompt: wireBlocks(content.prompt),
        starterMediaId: orUndefined(content.starterMediaId),
        rubric: { minSprites: Number(content.minSprites.trim() || '0'), minPages: Number(content.minPages.trim() || '0'), requiredOpcodes: content.requiredOpcodes, minBlocks: Number(content.minBlocks.trim() || '0') },
        explanation: orUndefined(content.explanation),
        guide: wireGuide(content.guide),
      };
    case 'CODE_TEXT':
      return {
        prompt: wireBlocks(content.prompt),
        language: content.language,
        starterCode: content.starterCode,
        timeLimitSeconds: Number(content.timeLimitSeconds.trim()),
        tests: content.tests.map((test) => ({ id: test.id, input: test.input, expected: test.expected, hidden: test.hidden })),
        sampleSolution: content.sampleSolution,
        explanation: orUndefined(content.explanation),
      };
    case 'CODE_GRID':
      return {
        prompt: wireBlocks(content.prompt),
        rows: content.rows,
        allowedBlocks: content.allowedBlocks,
        maxBlocks: Number(content.maxBlocks.trim()),
        starBlocks: Number(content.starBlocks.trim()),
        sampleSolution: content.sampleSolution,
        explanation: orUndefined(content.explanation),
        guide: wireGuide(content.guide),
      };
  }
}

function wireQuestion(q: EPassageQuestion): Record<string, unknown> {
  const base = { id: q.id, kind: q.kind, prompt: q.prompt.trim(), ...optionalIds(q, CHOICE_MEDIA) };
  return q.kind === 'MCQ'
    ? { ...base, options: q.options.map((o) => ({ id: o.id, text: o.text, correct: o.correct, ...optionalIds(o, CHOICE_MEDIA) })), multiple: q.multiple }
    : q.kind === 'TFNG'
      ? { ...base, answer: q.tfng }
      : { ...base, answers: fillList(q.fillAnswers), caseSensitive: q.caseSensitive };
}

/** Dòng lời băng như sẽ lưu và đọc thành tiếng: người nói, giọng, chữ. Mọi dòng đều trống (giáo viên dùng file riêng, không chép lời) thì lời băng rỗng. */
export function spokenLines(content: Extract<EContent, { type: 'LISTENING' }>): { id: string; speaker: string | null; voice: ListeningVoice; text: string }[] {
  if (content.lines.every((line) => line.text.trim() === '')) return [];
  return content.lines.map((line) => {
    const speaker = content.speakers[content.dialogue ? line.who : 0];
    return { id: line.id, speaker: content.dialogue ? speaker.name.trim() : null, voice: speaker.voice, text: line.text.trim() };
  });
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
    case 'PASSAGE':
      return content.blocks;
    case 'TALK':
      return [...content.prompt, ...content.info];
    case 'MCQ':
    case 'NUMERIC':
    case 'WRITING':
    case 'SPEAKING':
    case 'CODE_GRID':
    case 'CODE_TEXT':
    case 'APP_BUILDER':
    case 'BLOCK_STAGE':
    case 'BLOCK_JR':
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

/**
 * Lỗi của hội thoại, nói theo SỐ THỨ TỰ lượt (lỗi của api nói theo id lượt, là chuỗi ngẫu nhiên giáo viên không thấy). Cùng luật
 * với `ActivityCodec.checkDialogue`; api vẫn kiểm tra lại.
 */
export type DialogueProblem =
  | { code: 'partnerName' }
  | { code: 'noStudentTurn' }
  | { code: 'partnerText' | 'optionEmpty' | 'optionDuplicate' | 'optionCount' | 'twoStudentTurns'; turn: number };

export function dialogueProblem(content: Extract<EContent, { type: 'DIALOGUE' }>): DialogueProblem | null {
  if (content.partnerName.trim() === '') return { code: 'partnerName' };
  let previousStudent = false;
  for (const [index, turn] of content.turns.entries()) {
    const n = index + 1;
    if (turn.speaker === 'PARTNER') {
      if (turn.text.trim() === '') return { code: 'partnerText', turn: n };
      previousStudent = false;
      continue;
    }
    if (previousStudent) return { code: 'twoStudentTurns', turn: n };
    previousStudent = true;
    if (turn.options.length < 2 || turn.options.length > DIALOGUE_MAX_OPTIONS) return { code: 'optionCount', turn: n };
    if (turn.options.some((option) => option.text.trim() === '')) return { code: 'optionEmpty', turn: n };
    // Api so trùng theo NFKC, bỏ hoa thường và khoảng trắng thừa.
    const keys = turn.options.map((option) => option.text.normalize('NFKC').trim().replace(/\s+/g, ' ').toLowerCase());
    if (new Set(keys).size !== keys.length) return { code: 'optionDuplicate', turn: n };
  }
  return content.turns.some((turn) => turn.speaker === 'STUDENT') ? null : { code: 'noStudentTurn' };
}

/** Cài đặt AI chấm nháp gửi lên api; không chọn dạng đề thì không gửi. */
function writingGuide(content: Extract<EContent, { type: 'WRITING' }>) {
  const [rubric, taskType] = content.aiTask.split('/');
  if (!rubric || !taskType) return undefined;
  const picture = AI_WRITING_TASKS[aiTaskIndex(rubric, taskType)]?.picture ?? false;
  const points = aiPointLines(content.aiPoints);
  return { rubric, taskType, contentPoints: points.length > 0 ? points : undefined, visualFacts: picture ? content.aiFacts.trim() || undefined : undefined };
}

/** Lỗi của phần AI chấm nháp, null nếu ổn (cùng luật với `ActivityCodec.checkGuide`). */
export function writingGuideProblem(content: Extract<EContent, { type: 'WRITING' }>): 'aiPointsInvalid' | 'aiFactsRequired' | null {
  const [rubric, taskType] = content.aiTask.split('/');
  if (!rubric || !taskType) return null;
  if (!aiPointsValid(content.aiPoints)) return 'aiPointsInvalid';
  return AI_WRITING_TASKS[aiTaskIndex(rubric, taskType)]?.picture && !content.aiFacts.trim() ? 'aiFactsRequired' : null;
}

const wordLimit = (raw: string): number | undefined => (raw.trim() === '' ? undefined : Number(raw.trim()));

/** Lỗi của số từ tối thiểu và tối đa của bài viết: mỗi ô trống hoặc là số nguyên 1–2000, tối thiểu không quá tối đa (như api). */
export function wordsProblem({ minWords, maxWords }: { minWords: string; maxWords: string }): 'minWordsInvalid' | 'maxWordsInvalid' | 'wordsOrder' | null {
  if (!wordLimitValid(minWords)) return 'minWordsInvalid';
  if (!wordLimitValid(maxWords)) return 'maxWordsInvalid';
  return (wordLimit(minWords) ?? 0) > (wordLimit(maxWords) ?? Infinity) ? 'wordsOrder' : null;
}

function wordLimitValid(raw: string): boolean {
  const text = raw.trim();
  if (text === '') return true;
  if (!/^\d+$/.test(text)) return false;
  const value = Number(text);
  return value >= 1 && value <= WRITING_MAX_WORDS;
}

/**
 * Bài chưa điền đủ: báo ngay ở trình duyệt bằng câu dễ hiểu, thay vì để api từ chối bằng lỗi kỹ thuật ("blanks[0].answers must not be
 * empty"). Cùng luật với `ActivityCodec` và Bean Validation ở api (api vẫn kiểm tra lại); đổi luật ở đó thì sửa cả hàm này.
 * Trả mã lỗi và số thứ tự (từ 1) của mục sai, nếu có.
 */
export type IncompleteProblem = { code: 'stageMinSprites' | 'blockText' | 'mcqOptionEmpty' | 'mcqNoCorrect' | 'mcqOneCorrect' | 'mcqDuplicate' | 'fillText' | 'fillAnswer' | 'matchEmpty' | 'matchDuplicate' | 'orderEmpty' | 'flashcardEmpty' | 'speakingEmpty' | 'speakingAllDigits' | 'speakingWords' | 'speakingCount' | 'talkTask' | 'talkPrompt' | 'talkPrep' | 'talkSeconds' | 'talkCues' | 'gridRows' | 'gridAllowed' | 'gridMax' | 'gridStars' | 'gridSampleEmpty' | 'gridSampleBlocks' | 'gridSampleLimit' | 'gridUnsolvable' | 'passageCount' | 'passagePrompt' | 'passageOption' | 'passageNoCorrect' | 'passageOneCorrect' | 'passageDuplicate' | 'passageFill' | 'listeningLines' | 'listeningLineEmpty' | 'listeningChars' | 'listeningSpeaker' | 'listeningSameName' | 'listeningCount' | 'codeTime' | 'codeTests' | 'codeNoVisible' | 'codeExpected' | 'codeSize' | 'codeSampleEmpty' | 'codeUnverified' | 'appErrors' | 'appMinBlocks' | 'appMedia' | 'appEmptyDesign' | 'stageMinBlocks' | 'stageSprites' | 'stageSpriteCount' | 'stageSpriteLength' | 'stageOpcodes' | 'jrMinSprites' | 'jrMinPages' | 'jrMinBlocks' | 'jrOpcodes' | StoryCode | GuideCode; n?: number };

const blank = (text: string): boolean => text.trim() === '';
/** Khoá so trùng đáp án trắc nghiệm như api: NFKC, bỏ khoảng trắng thừa, GIỮ hoa thường (AABB, AaBb, aabb là ba đáp án). */
const optionKey = (text: string): string => text.normalize('NFKC').trim().replace(/\s+/g, ' ');
/** Khoá so trùng ở các dạng khác: như trên và bỏ hoa thường. */
const sameKey = (text: string): string => optionKey(text).toLowerCase();

/** Lỗi của khối dẫn chuyện (`storyRules.ts`) và của Bí kíp (`guide.ts`) ở dạng mã của editor (thông báo ở `centerAdmin.activityEditor.guideProblem.<mã>`). */
export type GuideCode = `guide${Capitalize<GuideProblem>}`;
const guideCode = (problem: GuideProblem): GuideCode => `guide${problem[0]!.toUpperCase()}${problem.slice(1)}` as GuideCode;

/** Kiểm trang dẫn chuyện (SAY, STEP) và Bí kíp trước, rồi luật riêng của từng loại bài. */
export function incompleteProblem(content: EContent): IncompleteProblem | null {
  const story = storyProblem(blocksOf(content), content.type === 'CONTENT');
  if (story) return { code: story.code, n: story.n };
  const base = loadProblem(content);
  if (base) return base;
  if (content.type === 'APP_BUILDER' || content.type === 'BLOCK_STAGE' || content.type === 'BLOCK_JR' || content.type === 'CODE_GRID') {
    const problem = guideProblem(content.guide);
    if (problem) return { code: guideCode(problem) };
  }
  return null;
}

function loadProblem(content: EContent): IncompleteProblem | null {
  if (blocksOf(content).some((block) => block.type === 'TEXT' && blank(block.markdown))) return { code: 'blockText' };
  switch (content.type) {
    case 'MCQ': {
      const empty = content.options.findIndex((option) => blank(option.text));
      if (empty >= 0) return { code: 'mcqOptionEmpty', n: empty + 1 };
      const keys = content.options.map((option) => optionKey(option.text));
      if (new Set(keys).size !== keys.length) return { code: 'mcqDuplicate' };
      const correct = content.options.filter((option) => option.correct).length;
      if (correct === 0) return { code: 'mcqNoCorrect' };
      if (!content.multiple && correct !== 1) return { code: 'mcqOneCorrect' };
      return null;
    }
    case 'FILL_BLANK': {
      // Chỗ trống trong câu phải là {{1}} đến {{n}}, mỗi số đúng một lần, khớp số ô đáp án.
      const found = [...content.text.matchAll(/\{\{(\d+)\}\}/g)].map((match) => Number(match[1]));
      const expected = content.blanks.map((_, index) => index + 1);
      if (found.length !== expected.length || !expected.every((n) => found.includes(n))) return { code: 'fillText' };
      const missing = content.blanks.findIndex((entry) => entry.answers.every((answer) => blank(answer)));
      return missing >= 0 ? { code: 'fillAnswer', n: missing + 1 } : null;
    }
    case 'MATCH': {
      const empty = content.pairs.findIndex((pair) => blank(pair.left) || blank(pair.right));
      if (empty >= 0) return { code: 'matchEmpty', n: empty + 1 };
      const rights = content.pairs.map((pair) => sameKey(pair.right));
      return new Set(rights).size === rights.length ? null : { code: 'matchDuplicate' };
    }
    case 'ORDER': {
      const empty = content.items.findIndex((item) => blank(item.text));
      return empty >= 0 ? { code: 'orderEmpty', n: empty + 1 } : null;
    }
    case 'FLASHCARD': {
      const empty = content.cards.findIndex((card) => blank(card.front) || blank(card.back));
      return empty >= 0 ? { code: 'flashcardEmpty', n: empty + 1 } : null;
    }
    case 'TALK':
      return talkProblem(content);
    case 'SPEAKING': {
      if (content.sentences.length < 1 || content.sentences.length > SPEAKING_MAX_SENTENCES) return { code: 'speakingCount' };
      const empty = content.sentences.findIndex((sentence) => blank(sentence.text));
      if (empty >= 0) return { code: 'speakingEmpty', n: empty + 1 };
      const long = content.sentences.findIndex((sentence) => readingWords(sentence.text) > READING_MAX_WORDS);
      if (long >= 0) return { code: 'speakingWords', n: long + 1 };
      // Cùng luật với `ActivityCodec.checkSpeaking`: máy chấm từ chối câu có chữ số, cả bài đều vậy thì không em nào có điểm.
      return content.sentences.every((sentence) => /\p{Nd}/u.test(sentence.text)) ? { code: 'speakingAllDigits' } : null;
    }
    case 'CODE_GRID':
      return codeGridProblem(content);
    case 'CODE_TEXT':
      return codeTextProblem(content);
    case 'APP_BUILDER':
      return appBuilderProblem(content);
    case 'BLOCK_STAGE':
      return stageProblem(content);
    case 'BLOCK_JR':
      return jrProblem(content);
    case 'PASSAGE':
      return passageProblem(content);
    case 'LISTENING':
      return listeningProblem(content);
    default:
      return null;
  }
}

/** Mỗi dòng một đáp án chấp nhận được; bỏ dòng trống và khoảng trắng hai đầu (như `ActivityCodec.checkPassage`). */
const fillList = (text: string): string[] => text.split('\n').map((line) => line.trim()).filter((line) => line !== '');

/** Cùng luật với `ActivityCodec.checkPassage` (api vẫn kiểm tra lại): số câu con, đề của từng câu, đáp án đủ và không trùng. n là số thứ tự (từ 1) của câu con sai. */
/** Ý gợi của thẻ đề: mỗi dòng một ý, dòng trống bỏ qua (api cũng bỏ). */
const talkCueLines = (raw: string): string[] => raw.split('\n').map((line) => line.trim()).filter((line) => line !== '');

/** Cùng luật với `ActivityContent.Talk` và `TalkTasks` ở api. */
function talkProblem(content: Extract<EContent, { type: 'TALK' }>): IncompleteProblem | null {
  const [rubric = '', taskType = ''] = content.task.split('/');
  if (!talkTask(rubric, taskType)) return { code: 'talkTask' };
  if (content.prompt.length === 0) return { code: 'talkPrompt' };
  const whole = (raw: string, min: number, max: number) => /^\d+$/.test(raw.trim()) && Number(raw) >= min && Number(raw) <= max;
  if (!whole(content.prepSeconds, 0, TALK_PREP_MAX)) return { code: 'talkPrep' };
  if (!whole(content.talkSeconds, TALK_SECONDS_MIN, TALK_SECONDS_MAX)) return { code: 'talkSeconds' };
  const cues = talkCueLines(content.cues);
  return talkHasCues(taskType) && (cues.length > TALK_CUES_MAX || cues.some((cue) => cue.length > TALK_CUE_LENGTH)) ? { code: 'talkCues' } : null;
}

/** Cùng luật với api cho bài nghe (chưa có âm thanh vẫn lưu được, chỉ không xuất bản được). */
function listeningProblem(content: Extract<EContent, { type: 'LISTENING' }>): IncompleteProblem | null {
  const lines = spokenLines(content);
  if (lines.length > LISTENING_MAX_LINES) return { code: 'listeningLines' };
  const empty = lines.findIndex((line) => line.text === '');
  if (empty >= 0) return { code: 'listeningLineEmpty', n: empty + 1 };
  if (lines.reduce((sum, line) => sum + line.text.length, 0) > LISTENING_MAX_CHARS) return { code: 'listeningChars' };
  if (content.dialogue && lines.length > 0) {
    const unnamed = lines.findIndex((line) => !line.speaker);
    if (unnamed >= 0) return { code: 'listeningSpeaker', n: unnamed + 1 };
    if (new Set(lines.map((line) => line.speaker)).size > 1 && sameKey(content.speakers[0].name) === sameKey(content.speakers[1].name)) return { code: 'listeningSameName' };
  }
  if (content.questions.length < 1 || content.questions.length > LISTENING_MAX_QUESTIONS) return { code: 'listeningCount' };
  return questionProblem(content.questions);
}

function passageProblem(content: Extract<EContent, { type: 'PASSAGE' }>): IncompleteProblem | null {
  if (content.questions.length < 1 || content.questions.length > PASSAGE_MAX_QUESTIONS) return { code: 'passageCount' };
  return questionProblem(content.questions);
}

function questionProblem(questions: EPassageQuestion[]): IncompleteProblem | null {
  for (const [index, q] of questions.entries()) {
    const n = index + 1;
    if (blank(q.prompt)) return { code: 'passagePrompt', n };
    if (q.kind === 'FILL' && fillList(q.fillAnswers).length === 0) return { code: 'passageFill', n };
    if (q.kind !== 'MCQ') continue;
    if (q.options.length < 2 || q.options.length > PASSAGE_MAX_OPTIONS || q.options.some((o) => blank(o.text))) return { code: 'passageOption', n };
    const keys = q.options.map((o) => optionKey(o.text));
    if (new Set(keys).size !== keys.length) return { code: 'passageDuplicate', n };
    const correct = q.options.filter((o) => o.correct).length;
    if (correct === 0) return { code: 'passageNoCorrect', n };
    if (!q.multiple && correct !== 1) return { code: 'passageOneCorrect', n };
  }
  return null;
}

/** Lưới hợp lệ như `GridPrograms.checkRows`: 1 đến 8 hàng, 1 đến 10 cột, hàng đều nhau, ký tự hợp lệ, đúng một ô xuất phát và một đích. */
export function validGrid(rows: readonly string[]): boolean {
  if (rows.length < 1 || rows.length > GRID_MAX_HEIGHT || rows[0].length < 1 || rows[0].length > GRID_MAX_WIDTH) return false;
  const cells = rows.join('');
  return rows.every((row) => row.length === rows[0].length) && /^[.=~BTo*^>v<]*$/.test(cells) && [...cells].filter((c) => '^>v<'.includes(c)).length === 1 && [...cells].filter((c) => c === '*').length === 1;
}

/** Các loại khối trong cây chương trình (kể cả lồng). */
function typesIn(program: readonly ProgramNode[]): Set<BlockType> {
  const out = new Set<BlockType>();
  for (const node of program) {
    out.add(node.type);
    for (const type of [...typesIn(node.body ?? []), ...typesIn(node.then ?? []), ...typesIn(node.else ?? [])]) out.add(type);
  }
  return out;
}

/** Tên sprite bắt buộc: mỗi dòng một tên, bỏ khoảng trắng hai đầu và dòng trống (api so không phân biệt hoa thường). */
export function stageSprites(text: string): string[] {
  return text.split('\n').map((line) => line.trim()).filter((line) => line !== '');
}

/** Giới hạn của `ActivityContent.Stage.Rubric` (api vẫn kiểm tra lại). */
export const STAGE_LIMITS = { sprites: 10, spriteLength: 100, opcodes: 20, events: 10, minBlocks: 5000, minSprites: 10 } as const;

/** Cùng luật với `ActivityCodec.checkStage` và `ActivityContent.Stage.Rubric`: số khối hợp lệ, tên sprite không trùng (không phân biệt hoa thường) và không quá giới hạn. Bài không có tiêu chí nào vẫn lưu được. */
function stageProblem(content: Extract<EContent, { type: 'BLOCK_STAGE' }>): IncompleteProblem | null {
  const minBlocks = content.minBlocks.trim() || '0';
  if (!/^\d{1,4}$/.test(minBlocks) || Number(minBlocks) > STAGE_LIMITS.minBlocks) return { code: 'stageMinBlocks' };
  const minSprites = content.minSprites.trim() || '0';
  if (!/^\d{1,2}$/.test(minSprites) || Number(minSprites) > STAGE_LIMITS.minSprites) return { code: 'stageMinSprites' };
  const sprites = stageSprites(content.requiredSprites);
  if (sprites.length > STAGE_LIMITS.sprites) return { code: 'stageSpriteCount', n: STAGE_LIMITS.sprites };
  if (sprites.some((name) => name.length > STAGE_LIMITS.spriteLength)) return { code: 'stageSpriteLength', n: STAGE_LIMITS.spriteLength };
  if (content.requiredOpcodes.length > STAGE_LIMITS.opcodes) return { code: 'stageOpcodes', n: STAGE_LIMITS.opcodes };
  const names = sprites.map((name) => name.toLowerCase());
  return new Set(names).size === names.length ? null : { code: 'stageSprites' };
}

/** Trần rubric Sân khấu Bé, cùng số với `ActivityContent.Jr.Rubric` và `JrInspector` (nhân vật trên một trang, số trang). */
export const JR_LIMITS = { sprites: 8, pages: 8, opcodes: 20, minBlocks: 5000 } as const;

/** Cùng luật với `ActivityContent.Jr.Rubric` và `ActivityCodec.checkJr` (api vẫn kiểm lại): ba con số trong khoảng, khối bắt buộc không quá trần. Bài không có tiêu chí nào vẫn lưu được. */
function jrProblem(content: Extract<EContent, { type: 'BLOCK_JR' }>): IncompleteProblem | null {
  const within = (value: string, max: number) => /^\d{1,4}$/.test(value.trim() || '0') && Number(value.trim() || '0') <= max;
  if (!within(content.minSprites, JR_LIMITS.sprites)) return { code: 'jrMinSprites', n: JR_LIMITS.sprites };
  if (!within(content.minPages, JR_LIMITS.pages)) return { code: 'jrMinPages', n: JR_LIMITS.pages };
  if (!within(content.minBlocks, JR_LIMITS.minBlocks)) return { code: 'jrMinBlocks', n: JR_LIMITS.minBlocks };
  if (content.requiredOpcodes.length > JR_LIMITS.opcodes) return { code: 'jrOpcodes', n: JR_LIMITS.opcodes };
  return null;
}

/** Cùng luật với `ActivityCodec.checkAppBuilder` (api vẫn kiểm tra lại): rubric hợp lệ, dự án mẫu không có lỗi khối và chỉ dùng media của bài. */
function appBuilderProblem(content: Extract<EContent, { type: 'APP_BUILDER' }>): IncompleteProblem | null {
  if (!/^\d{1,3}$/.test(content.minBlocks.trim() || '0') || Number(content.minBlocks.trim() || '0') > 500) return { code: 'appMinBlocks' };
  const components = content.project.design.components;
  const images = new Set(content.imageMediaIds);
  const audios = new Set(content.audioMediaIds);
  const outside = components.some((component) => (typeof component.props.Picture === 'string' && component.props.Picture !== '' && !images.has(component.props.Picture)) || (typeof component.props.Source === 'string' && component.props.Source !== '' && !audios.has(component.props.Source)));
  if (outside) return { code: 'appMedia' };
  return checkBlocks(content.project).errors > 0 ? { code: 'appErrors' } : null;
}

/** Cùng luật với `ActivityCodec.checkCodeText` (api vẫn kiểm tra lại), cộng việc chỉ lưu khi lời giải mẫu đã chạy đúng hết bộ test ở trình duyệt. */
function codeTextProblem(content: Extract<EContent, { type: 'CODE_TEXT' }>): IncompleteProblem | null {
  const seconds = /^\d+$/.test(content.timeLimitSeconds.trim()) ? Number(content.timeLimitSeconds.trim()) : NaN;
  if (!(seconds >= 1 && seconds <= 10)) return { code: 'codeTime' };
  if (content.tests.length < 1 || content.tests.length > CODE_TESTS_MAX) return { code: 'codeTests' };
  if (content.tests.every((test) => test.hidden)) return { code: 'codeNoVisible' };
  const empty = content.tests.findIndex((test) => blank(test.expected));
  if (empty >= 0) return { code: 'codeExpected', n: empty + 1 };
  const total = content.starterCode.length + content.sampleSolution.length + content.explanation.length + content.tests.reduce((sum, test) => sum + test.input.length + test.expected.length, 0);
  if (content.tests.some((test) => test.input.length > CODE_IO_MAX || test.expected.length > CODE_IO_MAX) || content.starterCode.length > CODE_MAX || content.sampleSolution.length > CODE_MAX || total > CODE_TOTAL_MAX) return { code: 'codeSize' };
  if (blank(content.sampleSolution)) return { code: 'codeSampleEmpty' };
  return content.verified ? null : { code: 'codeUnverified' };
}

/** Cùng luật với `ActivityCodec.checkCodeGrid` (api vẫn kiểm tra lại): lưới, khối, hai mốc, và lời giải mẫu phải giải được bài. */
function codeGridProblem(content: Extract<EContent, { type: 'CODE_GRID' }>): IncompleteProblem | null {
  if (!validGrid(content.rows)) return { code: 'gridRows' };
  if (content.allowedBlocks.length === 0) return { code: 'gridAllowed' };
  const max = /^\d+$/.test(content.maxBlocks.trim()) ? Number(content.maxBlocks.trim()) : NaN;
  const stars = /^\d+$/.test(content.starBlocks.trim()) ? Number(content.starBlocks.trim()) : NaN;
  if (!(max >= 1 && max <= GRID_MAX_BLOCKS)) return { code: 'gridMax' };
  if (!(stars >= 1 && stars <= max)) return { code: 'gridStars' };
  if (content.sampleSolution.length === 0) return { code: 'gridSampleEmpty' };
  if ([...typesIn(content.sampleSolution)].some((type) => !content.allowedBlocks.includes(type))) return { code: 'gridSampleBlocks' };
  if (countBlocks(content.sampleSolution) > max) return { code: 'gridSampleLimit' };
  const run = runGrid(content.rows, stars, content.sampleSolution).result;
  return run.reached && run.coins >= countCoins(content.rows) ? null : { code: 'gridUnsolvable' };
}
