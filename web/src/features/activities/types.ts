import type { Project } from '../workshop/model';
import { ALL_BLOCKS, type BlockType, type Failure, type ProgramNode, type RunResult } from './code-grid/gridRunner';

/**
 * Dữ liệu bài tập đã bỏ đáp án mà api gửi cho học sinh (`ActivityDelivery`) và phản hồi sau khi nộp (`ActivityScorer`).
 * Schema OpenAPI chỉ khai `JsonNode` (unknown) cho `content` và `feedback`, nên parse ở đây bằng type guard thay vì ép kiểu
 * bằng `as`: dữ liệu sai hình dạng cho ra `null`, màn hình báo lỗi thay vì vỡ.
 */

export type Block =
  // `speak` (khoá đọc to, K8) và `audioUrl` (audio TTS đã dựng) thì hiện nút loa, thiếu một thì không; `lang` ngôn ngữ chữ; `autoplay` tự đọc khi mở bài. Api chỉ gửi bốn trường này cho em.
  | { type: 'TEXT'; markdown: string; speak?: boolean; lang?: string; audioUrl?: string; autoplay?: boolean }
  | { type: 'IMAGE'; url: string | null; alt: string | null }
  | { type: 'AUDIO'; url: string | null }
  // Link YouTube, Vimeo ở `url`; file tải lên ở `src` (URL ký, null khi media không còn).
  | { type: 'VIDEO'; url: string; src?: string }
  | { type: 'GRAPH'; expressions: string[]; xMin: number; xMax: number; yMin: number; yMax: number }
  // Khối dẫn chuyện (Nhóm 13): SAY là lời robot (mở một cảnh mới), STEP là một bước "Thử tay". Chỉ có ở CONTENT; ngoài `StoryPlayer` hiện như chữ thường (BlockView). Giữ cùng các trường đọc to như TEXT.
  | { type: 'SAY'; text: string; mood: Mood; speak?: boolean; lang?: string; audioUrl?: string; autoplay?: boolean }
  | { type: 'STEP'; text: string; imageUrl?: string; speak?: boolean; lang?: string; audioUrl?: string };

/** Cảm xúc của robot khi nói một câu SAY: chỉ đổi biểu cảm và nhãn đọc, không đổi nội dung. */
export const MOODS = ['HAPPY', 'EXCITED', 'CURIOUS', 'THINKING', 'PROUD', 'SURPRISED', 'WAVE'] as const;
export type Mood = (typeof MOODS)[number];

/** Chặng của bài dẫn chuyện (trang CONTENT): Mở chuyện, Khám phá, Thử tay, Kết chuyện. */
export const PHASES = ['OPEN', 'EXPLORE', 'TRY', 'CLOSE'] as const;
export type Phase = (typeof PHASES)[number];

/** Đáp án, mục hay vế: chữ, kèm ảnh và âm thanh tuỳ chọn (URL ký). */
export type ChoiceItem = { id: string; text: string; imageUrl?: string; audioUrl?: string };

export type Activity =
  | { type: 'CONTENT'; blocks: Block[]; phase?: Phase }
  | { type: 'FLASHCARD'; cards: { id: string; front: string; back: string; phonetic: string | null; example: string | null; imageUrl: string | null; audioUrl: string | null; videoUrl?: string }[] }
  | { type: 'MCQ'; prompt: Block[]; multiple: boolean; options: ChoiceItem[] }
  | { type: 'FILL_BLANK'; prompt?: Block[]; text: string; blankCount: number }
  | { type: 'MATCH'; prompt?: Block[]; lefts: { id: string; text: string; imageUrl: string | null; audioUrl?: string }[]; rights: ChoiceItem[] }
  | { type: 'ORDER'; prompt?: Block[]; items: ChoiceItem[] }
  | { type: 'NUMERIC'; prompt: Block[]; unit: string | null }
  | { type: 'DIALOGUE'; prompt?: Block[]; partnerName: string; turns: DialogueTurn[] }
  | { type: 'WRITING'; prompt: Block[]; maxWords: number | null; minWords: number | null }
  // `audioUrl`: file của giáo viên; `voiceUrl`: giọng AI đã tạo, chỉ có khi câu không có file giáo viên.
  | { type: 'SPEAKING'; prompt: Block[]; sentences: { id: string; text: string; audioUrl: string | null; voiceUrl?: string }[] }
  // Nói tự do (Nhóm 15): không chấm. `cues` là thẻ ý gợi (IELTS phần 2), `info` là khối thông tin cho sẵn (TOEIC câu 8–10); giây chuẩn bị 0 là không có bước chuẩn bị.
  | { type: 'TALK'; rubric: string; taskType: string; prompt: Block[]; cues: string[]; info: Block[]; prepSeconds: number; talkSeconds: number }
  | { type: 'CODE_GRID'; prompt: Block[]; rows: string[]; allowedBlocks: BlockType[]; maxBlocks: number; starBlocks: number; guide?: Guide }
  | { type: 'PASSAGE'; blocks: Block[]; questions: PassageQuestion[] }
  // Bài nghe: trước khi nộp api KHÔNG gửi lời băng, lời giải. `audioUrl` null là bài chưa có âm thanh; `maxPlays` 0 là nghe không giới hạn.
  | { type: 'LISTENING'; prompt?: Block[]; audioUrl: string | null; maxPlays: number; questions: PassageQuestion[] }
  | { type: 'APP_BUILDER'; prompt: Block[]; template: Project; rubric: AppRubric; assets: AppAsset[]; guide?: Guide }
  | { type: 'BLOCK_STAGE'; prompt: Block[]; hasStarter: boolean; rubric: StageRubric; guide?: Guide }
  | { type: 'BLOCK_JR'; prompt: Block[]; hasStarter: boolean; rubric: JrRubric; guide?: Guide }
  | { type: 'CODE_TEXT'; prompt: Block[]; language: CodeLanguage; starterCode: string; timeLimitSeconds: number; tests: CodeTest[] };

/** Tiêu chí chấm của Xưởng App (công khai với em) và ảnh, âm thanh của bài. */
export type AppRubric = { requiredComponents: string[]; requiredEvents: string[]; minBlocks: number };
export type AppAsset = { id: string; kind: 'IMAGE' | 'AUDIO'; url: string | null };
export type AppCheck = { kind: string; name: string; ok: boolean };

/** Tiêu chí chấm của Sân khấu Khối (công khai với em): nhân vật, khối (opcode), sự kiện bắt buộc và số khối tối thiểu. */
export type StageRubric = { requiredSprites: string[]; requiredOpcodes: string[]; requiredEvents: string[]; minBlocks: number; minSprites: number };

/** Tiêu chí chấm của Sân khấu Bé (công khai với em): số nhân vật và trang tối thiểu, khối (opcode ScratchJr) bắt buộc, số khối tối thiểu. */
export type JrRubric = { minSprites: number; minPages: number; requiredOpcodes: string[]; minBlocks: number };

export type CodeLanguage = 'PYTHON' | 'JAVASCRIPT';

/** Một test của bài lập trình bằng chữ (B27): mọi đầu vào đều công khai, đầu ra mong đợi chỉ có ở test không ẩn. */
export type CodeTest = { id: string; input: string; hidden: boolean; expected: string | null };

/** Kết quả một test sau khi nộp: {@code expected} chỉ có ở test không ẩn. */
export type CodeTestResult = { id: string; passed: boolean; hidden: boolean; expected: string | null };

/** Câu con của bài đọc (B25) đã bỏ đáp án: trắc nghiệm (một hay nhiều đáp án), True/False/Not Given, hoặc điền từ. */
export type PassageQuestion = { imageUrl?: string; audioUrl?: string } & (
  | { id: string; kind: 'MCQ'; prompt: string; multiple: boolean; options: ChoiceItem[] }
  | { id: string; kind: 'TFNG'; prompt: string }
  | { id: string; kind: 'FILL'; prompt: string }
);

/** Câu trả lời của một câu con: {@code {optionIds}} (MCQ), {@code {value}} (TFNG: TRUE, FALSE, NOT_GIVEN) hoặc {@code {text}} (FILL). */
export type PassagePick = { optionIds: string[] } | { value: string } | { text: string };

/** Lượt hội thoại đã bỏ đáp án: lời nhân vật công khai; lượt của học sinh chỉ có các câu chọn (không có cờ đúng). */
export type DialogueTurn =
  | { id: string; speaker: 'PARTNER'; text: string; audioUrl: string | null }
  | { id: string; speaker: 'STUDENT'; options: ChoiceItem[] };

/** Câu trả lời gửi lên, đúng hình dạng `ActivityScorer` đọc. */
export type Answer =
  | Record<string, never>
  | { again: string[] }
  | { optionIds: string[] }
  | { answers: string[] }
  | { pairs: Record<string, string> }
  | { itemIds: string[] }
  | { value: number }
  | { choices: Record<string, string> }
  | { text: string }
  | { done: true; seconds: number }
  | { program: ProgramNode[] }
  | { answers: Record<string, PassagePick> }
  | { code: string; outputs: (string | null)[] }
  | { design: Project['design']; blocks: Project['blocks'] };

/** Phản hồi sau khi nộp: đáp án đúng và lời giải chỉ có ở đây. `results` là đúng sai từng chỗ (FILL_BLANK, MATCH, ORDER). */
export type Feedback = {
  explanation: string | null;
  correct: Record<string, unknown> | null;
  results: unknown;
  /** Bài lập trình Robot (B24): kết quả chạy chương trình trên server và kỷ lục của trung tâm (số khối ít nhất, null nếu chưa ai giải trọn). */
  codeGrid: { result: RunResult; record: number | null } | null;
  /** Bài lập trình bằng chữ (B27): kết quả từng test do server so đầu ra em gửi. */
  codeText: CodeTestResult[] | null;
  /** Xưởng App (B28) và Sân khấu Khối: từng điều kiện của rubric và có đạt không. */
  appChecks: AppCheck[] | null;
  /** Bài nghe: lời băng, chỉ có sau khi nộp (đề thi: khi đề cho xem đáp án). */
  script: ScriptLine[] | null;
  /** Bài nghe: link nghe lại ký mới theo mỗi lần đọc kết quả (link trong bài sống 1 giờ). */
  audioUrl: string | null;
};

/** Một dòng lời băng gửi cho học sinh; `speaker` null là độc thoại. */
export type ScriptLine = { speaker: string | null; text: string };

export function parseScript(value: unknown): ScriptLine[] | null {
  if (!Array.isArray(value)) return null;
  const out: ScriptLine[] = [];
  for (const entry of value) {
    if (!isRecord(entry) || typeof entry.text !== 'string') return null;
    out.push({ speaker: typeof entry.speaker === 'string' && entry.speaker !== '' ? entry.speaker : null, text: entry.text });
  }
  return out;
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Bài làm tài liệu của đề thi (đoạn đọc, thẻ từ): không có câu hỏi, không tính vào số câu. Phòng thi hiện ở cột trái của đề 2 cột
 * (V1-16); màn soạn đề và Studio đếm câu theo cùng luật này.
 */
export const isMaterial = (type: string | undefined) => type === 'CONTENT' || type === 'FLASHCARD';

function str(value: unknown): string | null {
  return typeof value === 'string' ? value : null;
}

function list<T>(value: unknown, item: (entry: unknown) => T | null): T[] | null {
  if (!Array.isArray(value)) return null;
  const out: T[] = [];
  for (const entry of value) {
    const parsed = item(entry);
    if (parsed === null) return null;
    out.push(parsed);
  }
  return out;
}

/** Cảm xúc không biết (api mới thêm sau này) thì coi như vui, không làm hỏng cả bài. */
export function parseMood(value: unknown): Mood {
  return MOODS.find((mood) => mood === value) ?? 'HAPPY';
}

export function parsePhase(value: unknown): Phase | undefined {
  return PHASES.find((phase) => phase === value);
}

export function parseBlock(value: unknown): Block | null {
  if (!isRecord(value)) return null;
  switch (value.type) {
    case 'TEXT': {
      const markdown = str(value.markdown);
      if (markdown === null) return null;
      // Giữ bốn trường đọc to của api (K8): trước đây bị bỏ nên nút loa trong bài không bao giờ hiện (phát hiện 15/12).
      const block: Block = { type: 'TEXT', markdown };
      if (value.speak === true) block.speak = true;
      if (typeof value.lang === 'string') block.lang = value.lang;
      if (typeof value.audioUrl === 'string') block.audioUrl = value.audioUrl;
      if (value.autoplay === true) block.autoplay = true;
      return block;
    }
    case 'SAY': {
      const text = str(value.text);
      if (text === null) return null;
      const block: Block = { type: 'SAY', text, mood: parseMood(value.mood) };
      if (value.speak === true) block.speak = true;
      if (typeof value.lang === 'string') block.lang = value.lang;
      if (typeof value.audioUrl === 'string') block.audioUrl = value.audioUrl;
      if (value.autoplay === true) block.autoplay = true;
      return block;
    }
    case 'STEP': {
      const text = str(value.text);
      if (text === null) return null;
      const block: Block = { type: 'STEP', text };
      if (typeof value.imageUrl === 'string') block.imageUrl = value.imageUrl;
      if (value.speak === true) block.speak = true;
      if (typeof value.lang === 'string') block.lang = value.lang;
      if (typeof value.audioUrl === 'string') block.audioUrl = value.audioUrl;
      return block;
    }
    case 'IMAGE':
      return { type: 'IMAGE', url: str(value.url), alt: str(value.alt) };
    case 'AUDIO':
      return { type: 'AUDIO', url: str(value.url) };
    case 'VIDEO': {
      const url = str(value.url);
      if (url !== null) return { type: 'VIDEO', url };
      const src = optStr(value.src);
      return { type: 'VIDEO', url: '', ...(src ? { src } : {}) };
    }
    case 'GRAPH': {
      const expressions = list(value.expressions, str);
      const { xMin, xMax, yMin, yMax } = value;
      if (!expressions || typeof xMin !== 'number' || typeof xMax !== 'number' || typeof yMin !== 'number' || typeof yMax !== 'number') return null;
      return { type: 'GRAPH', expressions, xMin, xMax, yMin, yMax };
    }
    default:
      return null;
  }
}

/** Ảnh, âm thanh đi kèm: chỉ có trường khi api gửi URL. */
function choiceMedia(value: Record<string, unknown>): { imageUrl?: string; audioUrl?: string } {
  const imageUrl = optStr(value.imageUrl);
  const audioUrl = optStr(value.audioUrl);
  return { ...(imageUrl ? { imageUrl } : {}), ...(audioUrl ? { audioUrl } : {}) };
}

function idText(value: unknown): ChoiceItem | null {
  if (!isRecord(value)) return null;
  const id = str(value.id);
  const text = str(value.text);
  return id === null || text === null ? null : { id, text, ...choiceMedia(value) };
}

/** Một gợi ý tĩnh của Bí kíp (cờ đọc to như khối TEXT: `speak` hiện nút loa, `audioUrl` là audio dựng sẵn). */
export type GuideHint = { text: string; speak?: boolean; lang?: string; audioUrl?: string };

/**
 * Bí kíp (Nhóm 13) của bài thực hành BLOCK_JR, BLOCK_STAGE, APP_BUILDER, CODE_GRID (`content.guide`, công khai với em): lời robot, tối đa 6 khối nên dùng (tên theo loại bài: opcode
 * Jr, opcode Scratch, loại thành phần của Xưởng App, khối Robot), ví dụ động `demoUrl` (ảnh), tối đa 3 gợi ý tĩnh. Cờ đọc to của `say` nằm ngay trên đối tượng này.
 */
export type Guide = { say: string; blocks: string[]; demoUrl?: string; hints: GuideHint[]; speak?: boolean; lang?: string; audioUrl?: string; autoplay?: boolean };

/** Bốn loại bài thực hành có thể có Bí kíp. */
export const GUIDE_TYPES = ['BLOCK_JR', 'BLOCK_STAGE', 'APP_BUILDER', 'CODE_GRID'] as const;

function optStr(value: unknown): string | undefined {
  return typeof value === 'string' && value !== '' ? value : undefined;
}

/** Bí kíp sai hình dạng thì bỏ (bài vẫn chạy như không có Bí kíp), không làm hỏng cả bài. */
export function parseGuide(value: unknown): Guide | undefined {
  if (!isRecord(value) || typeof value.say !== 'string' || value.say.trim() === '' || !Array.isArray(value.blocks)) return undefined;
  const hints: GuideHint[] = [];
  if (Array.isArray(value.hints)) {
    for (const entry of value.hints) {
      if (isRecord(entry) && typeof entry.text === 'string' && entry.text.trim() !== '') {
        hints.push({ text: entry.text, ...(entry.speak === true ? { speak: true } : {}), ...(optStr(entry.lang) ? { lang: optStr(entry.lang) } : {}), ...(optStr(entry.audioUrl) ? { audioUrl: optStr(entry.audioUrl) } : {}) });
      }
    }
  }
  return {
    say: value.say,
    blocks: value.blocks.filter((block): block is string => typeof block === 'string' && block !== ''),
    hints,
    ...(optStr(value.demoUrl) ? { demoUrl: optStr(value.demoUrl) } : {}),
    ...(value.speak === true ? { speak: true } : {}),
    ...(optStr(value.lang) ? { lang: optStr(value.lang) } : {}),
    ...(optStr(value.audioUrl) ? { audioUrl: optStr(value.audioUrl) } : {}),
    ...(value.autoplay === true ? { autoplay: true } : {}),
  };
}

/** Bí kíp của bài (chỉ bốn loại thực hành có). */
export function guideOf(activity: Activity): Guide | undefined {
  return activity.type === 'BLOCK_JR' || activity.type === 'BLOCK_STAGE' || activity.type === 'APP_BUILDER' || activity.type === 'CODE_GRID' ? activity.guide : undefined;
}

/** Đọc `content` của bài; bốn loại thực hành thêm `guide` (Bí kíp) khi có. */
export function parseActivity(type: string | undefined, content: unknown): Activity | null {
  const parsed = parseActivityBody(type, content);
  if (!parsed || !isRecord(content)) return parsed;
  if (parsed.type !== 'BLOCK_JR' && parsed.type !== 'BLOCK_STAGE' && parsed.type !== 'APP_BUILDER' && parsed.type !== 'CODE_GRID') return parsed;
  const guide = parseGuide(content.guide);
  return guide ? { ...parsed, guide } : parsed;
}

function parseActivityBody(type: string | undefined, content: unknown): Activity | null {
  if (!isRecord(content)) return null;
  switch (type) {
    case 'CONTENT': {
      const blocks = list(content.blocks, parseBlock);
      if (!blocks) return null;
      const phase = parsePhase(content.phase);
      return phase ? { type, blocks, phase } : { type, blocks };
    }
    case 'FLASHCARD': {
      const cards = list(content.cards, (card) => {
        if (!isRecord(card)) return null;
        const id = str(card.id);
        const front = str(card.front);
        const back = str(card.back);
        const videoUrl = optStr(card.videoUrl);
        return id === null || front === null || back === null ? null : { id, front, back, phonetic: str(card.phonetic), example: str(card.example), imageUrl: str(card.imageUrl), audioUrl: str(card.audioUrl), ...(videoUrl ? { videoUrl } : {}) };
      });
      return cards ? { type, cards } : null;
    }
    case 'MCQ': {
      const prompt = list(content.prompt, parseBlock);
      const options = list(content.options, idText);
      return prompt && options ? { type, prompt, multiple: content.multiple === true, options } : null;
    }
    case 'FILL_BLANK': {
      const text = str(content.text);
      const prompt = content.prompt === undefined ? [] : list(content.prompt, parseBlock);
      return text !== null && prompt && typeof content.blankCount === 'number' ? { type, prompt, text, blankCount: content.blankCount } : null;
    }
    case 'MATCH': {
      const lefts = list(content.lefts, (entry) => {
        const base = idText(entry);
        return base && isRecord(entry) ? { ...base, imageUrl: str(entry.imageUrl) } : null;
      });
      const rights = list(content.rights, idText);
      const prompt = content.prompt === undefined ? [] : list(content.prompt, parseBlock);
      return lefts && rights && prompt ? { type, prompt, lefts, rights } : null;
    }
    case 'ORDER': {
      const items = list(content.items, idText);
      const prompt = content.prompt === undefined ? [] : list(content.prompt, parseBlock);
      return items && prompt ? { type, prompt, items } : null;
    }
    case 'NUMERIC': {
      const prompt = list(content.prompt, parseBlock);
      return prompt ? { type, prompt, unit: str(content.unit) } : null;
    }
    case 'DIALOGUE': {
      const partnerName = str(content.partnerName);
      const turns = list(content.turns, parseTurn);
      const prompt = content.prompt === undefined ? [] : list(content.prompt, parseBlock);
      return partnerName !== null && turns && prompt ? { type, ...(prompt.length > 0 ? { prompt } : {}), partnerName, turns } : null;
    }
    case 'WRITING': {
      const prompt = list(content.prompt, parseBlock);
      return prompt ? { type, prompt, maxWords: typeof content.maxWords === 'number' ? content.maxWords : null, minWords: typeof content.minWords === 'number' ? content.minWords : null } : null;
    }
    case 'SPEAKING': {
      const prompt = content.prompt === undefined ? [] : list(content.prompt, parseBlock);
      const sentences = list(content.sentences, (entry) => {
        const base = idText(entry);
        return base && isRecord(entry) ? { id: base.id, text: base.text, audioUrl: str(entry.audioUrl), voiceUrl: str(entry.voiceUrl) ?? undefined } : null;
      });
      return prompt && sentences ? { type, prompt, sentences } : null;
    }
    case 'TALK': {
      const rubric = str(content.rubric);
      const taskType = str(content.taskType);
      const prompt = list(content.prompt, parseBlock);
      const cues = content.cues === undefined ? [] : list(content.cues, str);
      const info = content.info === undefined ? [] : list(content.info, parseBlock);
      return rubric !== null && taskType !== null && prompt && cues && info && typeof content.prepSeconds === 'number' && typeof content.talkSeconds === 'number'
        ? { type, rubric, taskType, prompt, cues, info, prepSeconds: content.prepSeconds, talkSeconds: content.talkSeconds }
        : null;
    }
    case 'CODE_GRID': {
      const prompt = list(content.prompt, parseBlock);
      const rows = list(content.rows, str);
      const allowed = list(content.allowedBlocks, (entry) => ALL_BLOCKS.find((block) => block === entry) ?? null);
      return prompt && rows && rows.length > 0 && allowed && typeof content.maxBlocks === 'number' && typeof content.starBlocks === 'number'
        ? { type, prompt, rows, allowedBlocks: allowed, maxBlocks: content.maxBlocks, starBlocks: content.starBlocks }
        : null;
    }
    case 'APP_BUILDER': {
      const prompt = list(content.prompt, parseBlock);
      const rubric = isRecord(content.rubric) ? content.rubric : null;
      const assets = list(content.assets, (entry): AppAsset | null =>
        isRecord(entry) && typeof entry.id === 'string' && (entry.kind === 'IMAGE' || entry.kind === 'AUDIO') ? { id: entry.id, kind: entry.kind, url: str(entry.url) } : null);
      const design = isRecord(content.design) && Array.isArray(content.design.components) ? content.design : null;
      // Dự án mẫu đã được api kiểm chặt và chuẩn hoá: ở đây chỉ chắc đúng hình dạng khung, không kiểm lại từng khối.
      if (!prompt || !rubric || !assets || !design || !Array.isArray(content.blocks) || !Array.isArray(rubric.requiredComponents) || !Array.isArray(rubric.requiredEvents) || typeof rubric.minBlocks !== 'number') return null;
      return {
        type,
        prompt,
        template: { design: design as unknown as Project['design'], blocks: content.blocks as unknown as Project['blocks'] },
        rubric: { requiredComponents: rubric.requiredComponents.filter((x): x is string => typeof x === 'string'), requiredEvents: rubric.requiredEvents.filter((x): x is string => typeof x === 'string'), minBlocks: rubric.minBlocks },
        assets,
      };
    }
    case 'BLOCK_STAGE': {
      const prompt = list(content.prompt, parseBlock);
      const rubric = isRecord(content.rubric) ? content.rubric : null;
      const sprites = rubric ? list(rubric.requiredSprites, str) : null;
      const opcodes = rubric ? list(rubric.requiredOpcodes, str) : null;
      const events = rubric ? list(rubric.requiredEvents, str) : null;
      return prompt && rubric && sprites && opcodes && events && typeof rubric.minBlocks === 'number'
        ? { type, prompt, hasStarter: content.hasStarter === true, rubric: { requiredSprites: sprites, requiredOpcodes: opcodes, requiredEvents: events, minBlocks: rubric.minBlocks, minSprites: typeof rubric.minSprites === 'number' ? rubric.minSprites : 0 } }
        : null;
    }
    case 'BLOCK_JR': {
      const prompt = list(content.prompt, parseBlock);
      const rubric = isRecord(content.rubric) ? content.rubric : null;
      const opcodes = rubric ? list(rubric.requiredOpcodes, str) : null;
      return prompt && rubric && opcodes && typeof rubric.minSprites === 'number' && typeof rubric.minPages === 'number' && typeof rubric.minBlocks === 'number'
        ? { type, prompt, hasStarter: content.hasStarter === true, rubric: { minSprites: rubric.minSprites, minPages: rubric.minPages, requiredOpcodes: opcodes, minBlocks: rubric.minBlocks } }
        : null;
    }
    case 'CODE_TEXT': {
      const prompt = list(content.prompt, parseBlock);
      const tests = list(content.tests, (entry): CodeTest | null => {
        if (!isRecord(entry)) return null;
        const id = str(entry.id);
        const input = str(entry.input);
        return id !== null && input !== null ? { id, input, hidden: entry.hidden === true, expected: str(entry.expected) } : null;
      });
      const language = content.language === 'PYTHON' || content.language === 'JAVASCRIPT' ? content.language : null;
      const starter = str(content.starterCode);
      return prompt && tests && tests.length > 0 && language && starter !== null && typeof content.timeLimitSeconds === 'number'
        ? { type, prompt, language, starterCode: starter, timeLimitSeconds: content.timeLimitSeconds, tests }
        : null;
    }
    case 'PASSAGE': {
      const blocks = list(content.blocks, parseBlock);
      const questions = list(content.questions, parseQuestion);
      return blocks && questions ? { type, blocks, questions } : null;
    }
    case 'LISTENING': {
      const questions = list(content.questions, parseQuestion);
      const prompt = content.prompt === undefined ? [] : list(content.prompt, parseBlock);
      return questions && prompt && typeof content.maxPlays === 'number' ? { type, ...(prompt.length > 0 ? { prompt } : {}), audioUrl: optStr(content.audioUrl) ?? null, maxPlays: content.maxPlays, questions } : null;
    }
    default:
      return null;
  }
}

function parseQuestion(entry: unknown): PassageQuestion | null {
  if (!isRecord(entry)) return null;
  const media = choiceMedia(entry);
  const id = str(entry.id);
  const prompt = str(entry.prompt);
  if (id === null || prompt === null) return null;
  if (entry.kind === 'MCQ') {
    const options = list(entry.options, idText);
    return options ? { id, kind: 'MCQ', prompt, multiple: entry.multiple === true, options, ...media } : null;
  }
  return entry.kind === 'TFNG' || entry.kind === 'FILL' ? { id, kind: entry.kind, prompt, ...media } : null;
}

function parseTurn(value: unknown): DialogueTurn | null {
  if (!isRecord(value)) return null;
  const id = str(value.id);
  if (id === null) return null;
  if (value.speaker === 'PARTNER') {
    const text = str(value.text);
    return text === null ? null : { id, speaker: 'PARTNER', text, audioUrl: str(value.audioUrl) };
  }
  if (value.speaker === 'STUDENT') {
    const options = list(value.options, idText);
    return options ? { id, speaker: 'STUDENT', options } : null;
  }
  return null;
}

/** Bản đồ id sang chuỗi (đáp án đúng của DIALOGUE: id lượt sang id câu). */
export function stringMap(value: unknown): Record<string, string> {
  if (!isRecord(value)) return {};
  return Object.fromEntries(Object.entries(value).filter((entry): entry is [string, string] => typeof entry[1] === 'string'));
}

const FAILURE_REASONS = ['HIT_CRATE', 'HIT_TREE', 'WATER', 'OUT_OF_GRID', 'GOAL_NOT_REACHED', 'STEP_LIMIT'] as const;

function parseFailure(value: unknown): Failure | null {
  if (!isRecord(value)) return null;
  const reason = FAILURE_REASONS.find((item) => item === value.reason);
  if (!reason || typeof value.step !== 'number' || typeof value.x !== 'number' || typeof value.y !== 'number') return null;
  return { step: value.step, blockId: str(value.blockId), x: value.x, y: value.y, reason };
}

function parseRunResult(value: unknown): RunResult | null {
  if (!isRecord(value)) return null;
  const { coins, coinsTotal, blocks, steps, stars } = value;
  if (typeof coins !== 'number' || typeof coinsTotal !== 'number' || typeof blocks !== 'number' || typeof steps !== 'number' || typeof stars !== 'number') return null;
  return { reached: value.reached === true, coins, coinsTotal, blocks, steps, stars, error: parseFailure(value.error) };
}

function parseCodeTests(value: unknown): CodeTestResult[] | null {
  if (!Array.isArray(value)) return null;
  const out: CodeTestResult[] = [];
  for (const entry of value) {
    if (!isRecord(entry) || typeof entry.id !== 'string') return null;
    out.push({ id: entry.id, passed: entry.passed === true, hidden: entry.hidden === true, expected: typeof entry.expected === 'string' ? entry.expected : null });
  }
  return out;
}

export function parseFeedback(value: unknown): Feedback {
  if (!isRecord(value)) return { explanation: null, correct: null, results: null, codeGrid: null, codeText: null, appChecks: null, script: null, audioUrl: null };
  const result = parseRunResult(value.result);
  return {
    explanation: str(value.explanation),
    correct: isRecord(value.correct) ? value.correct : null,
    results: value.results ?? null,
    codeGrid: result ? { result, record: typeof value.centerRecord === 'number' ? value.centerRecord : null } : null,
    codeText: parseCodeTests(value.tests),
    appChecks: Array.isArray(value.checks) ? value.checks.filter(isRecord).map((c) => ({ kind: String(c.kind), name: String(c.name), ok: c.ok === true })) : null,
    script: parseScript(value.script),
    audioUrl: optStr(value.audioUrl) ?? null,
  };
}

/** Mảng đúng sai theo vị trí (FILL_BLANK, ORDER). */
export function boolList(value: unknown): boolean[] {
  return Array.isArray(value) ? value.map((entry) => entry === true) : [];
}

/** Bản đồ đúng sai theo id (MATCH). */
export function boolMap(value: unknown): Record<string, boolean> {
  if (!isRecord(value)) return {};
  return Object.fromEntries(Object.entries(value).map(([key, entry]) => [key, entry === true]));
}

export function stringList(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((entry): entry is string => typeof entry === 'string') : [];
}

/** Câu trả lời đã lưu (đề thi lưu nháp) đọc lại từ api: chỉ nhận đúng hình dạng `Answer`, lạ thì null. */
export function parseAnswer(value: unknown): Answer | null {
  if (!isRecord(value)) return null;
  if (Array.isArray(value.optionIds)) return { optionIds: stringList(value.optionIds) };
  if (Array.isArray(value.answers)) return { answers: stringList(value.answers) };
  if (isRecord(value.answers)) return { answers: parsePicks(value.answers) };
  if (Array.isArray(value.itemIds)) return { itemIds: stringList(value.itemIds) };
  if (typeof value.value === 'number') return { value: value.value };
  if (typeof value.text === 'string') return { text: value.text };
  if (isRecord(value.choices)) return { choices: stringMap(value.choices) };
  if (isRecord(value.pairs)) return { pairs: stringMap(value.pairs) };
  return Object.keys(value).length === 0 ? {} : null;
}

/** Câu trả lời đã lưu của bài đọc: chỉ giữ câu con có đúng một trong ba hình dạng. */
function parsePicks(value: Record<string, unknown>): Record<string, PassagePick> {
  const out: Record<string, PassagePick> = {};
  for (const [id, pick] of Object.entries(value)) {
    if (!isRecord(pick)) continue;
    if (Array.isArray(pick.optionIds)) out[id] = { optionIds: stringList(pick.optionIds) };
    else if (typeof pick.value === 'string') out[id] = { value: pick.value };
    else if (typeof pick.text === 'string') out[id] = { text: pick.text };
  }
  return out;
}
