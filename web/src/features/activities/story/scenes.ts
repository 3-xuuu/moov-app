// Hàm thuần của bài dẫn chuyện (Nhóm 13, P4): KHÔNG import thứ gì ngoài kiểu, để Node chạy thẳng (scripts/story-scenes.test.mjs) và để Playwright kiểm không cần trình duyệt.
import type { Block, Mood, Phase } from '../types';

export type SayBlock = Extract<Block, { type: 'SAY' }>;
export type StepBlock = Extract<Block, { type: 'STEP' }>;

/**
 * Một màn của bài dẫn chuyện: MỘT ý một màn.
 * - `say`: lời robot (SAY mở màn mới) kèm các khối chữ, ảnh, video, audio đứng sau nó cho tới SAY hay STEP kế.
 * - `plain`: khối đứng trước SAY đầu tiên (hay sau một dãy STEP), không có robot nói.
 * - `step`: một bước Thử tay; `n` trên `of` là thứ tự trong dãy STEP liền nhau.
 */
export type Scene =
  | { kind: 'say'; say: SayBlock; blocks: Block[] }
  | { kind: 'plain'; blocks: Block[] }
  | { kind: 'step'; step: StepBlock; n: number; of: number };

/** CONTENT có SAY hay STEP thì là bài dẫn chuyện; còn lại hiện như cũ (`BlockView`). Chỉ `phase` mà không có SAY/STEP cũng hiện như cũ. */
export function isStory(blocks: readonly Block[]): boolean {
  return blocks.some((block) => block.type === 'SAY' || block.type === 'STEP');
}

/** Chia khối của một trang CONTENT thành các màn theo luật của `Scene`. Trang không có khối thì không có màn. */
export function splitScenes(blocks: readonly Block[]): Scene[] {
  const out: Scene[] = [];
  let run: StepBlock[] = [];
  let open: Extract<Scene, { kind: 'say' | 'plain' }> | null = null;
  const flushSteps = () => {
    run.forEach((step, i) => out.push({ kind: 'step', step, n: i + 1, of: run.length }));
    run = [];
  };
  for (const block of blocks) {
    if (block.type === 'STEP') {
      open = null;
      run.push(block);
      continue;
    }
    flushSteps();
    if (block.type === 'SAY') {
      open = { kind: 'say', say: block, blocks: [] };
      out.push(open);
    } else if (open) {
      open.blocks.push(block);
    } else {
      open = { kind: 'plain', blocks: [block] };
      out.push(open);
    }
  }
  flushSteps();
  return out;
}

/** Năm chặng của thanh tiến độ trong bài học. `TASK` là bài chấm được hay bài dự án. */
export const STAGES = ['OPEN', 'EXPLORE', 'TRY', 'TASK', 'CLOSE'] as const;
export type Stage = (typeof STAGES)[number];

/**
 * Chặng của một bài tập: CONTENT theo `phase` (không có thì là Khám phá), mọi loại khác là Nhiệm vụ. Bài học không có CONTENT nào mang `phase`
 * thì không dùng thanh chặng (`hasStages` sai): header giữ dạng "bước n/tổng".
 */
export function stageOf(type: string | undefined, phase: Phase | undefined): Stage {
  if (type !== 'CONTENT') return 'TASK';
  return phase === 'OPEN' ? 'OPEN' : phase === 'TRY' ? 'TRY' : phase === 'CLOSE' ? 'CLOSE' : 'EXPLORE';
}

export function hasStages(items: readonly { type?: string; phase?: Phase }[]): boolean {
  return items.some((item) => item.type === 'CONTENT' && item.phase !== undefined);
}

/** Màn robot dùng ảnh nào theo cảm xúc: ba ảnh có sẵn (không vẽ thêm), cảm xúc chỉ đổi biểu cảm. */
export const MOOD_ART: Record<Mood, 'wave' | 'speak' | 'celebrate' | 'hint'> = {
  WAVE: 'wave',
  HAPPY: 'speak',
  EXCITED: 'celebrate',
  PROUD: 'celebrate',
  CURIOUS: 'hint',
  THINKING: 'hint',
  SURPRISED: 'hint',
};

/** Hash ngắn, ổn định của intro (đổi chữ thì khoá nhớ "đã xem" đổi, em xem lại bản mới một lần). Không dùng cho bảo mật. */
export function introHash(texts: readonly string[]): string {
  let h = 5381;
  for (const text of texts) {
    for (let i = 0; i < text.length; i++) h = (Math.imul(h, 33) ^ text.charCodeAt(i)) >>> 0;
    h = (Math.imul(h, 33) ^ 31) >>> 0; // ngăn cách các khung: ["ab","c"] khác ["a","bc"]
  }
  return h.toString(36);
}
