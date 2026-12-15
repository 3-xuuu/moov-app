import type { Guide, GuideHint } from '../types';

/**
 * Luật và hàm thuần của Bí kíp (Nhóm 13). Dùng ở hai nơi: học sinh (`GuideCard`, `HintLadder`) và Studio (kiểm cục bộ trước khi lưu). Giới hạn khớp api
 * (`ActivityContent.Guide`: say tối đa 160, tối đa 6 khối không trùng, tối đa 3 gợi ý mỗi cái tối đa 160); đổi một bên thì đổi bên kia.
 */
export const GUIDE_LIMITS = { say: 160, blocks: 6, hints: 3, hint: 160 } as const;

/** Loại bài có Bí kíp. */
export type GuideKind = 'BLOCK_JR' | 'BLOCK_STAGE' | 'APP_BUILDER' | 'CODE_GRID';

/** Nhóm khối, để tô màu chip. Màu chỉ là điểm nhấn (viền, chấm): tên khối luôn bằng chữ nên không ai phải phân biệt bằng màu. */
export const BLOCK_GROUPS = ['event', 'motion', 'looks', 'sound', 'control', 'sensing', 'operator', 'data', 'pen', 'end', 'ui', 'other'] as const;
export type BlockGroup = (typeof BLOCK_GROUPS)[number];

/** Màu nhóm khối (gần màu khối của Scratch và ScratchJr: bé thấy ở Bí kíp là nhận ra khối trong trình soạn). Dùng cho viền và chấm; chữ trên chip luôn là màu mực navy. */
export const GROUP_COLOR: Record<BlockGroup, string> = {
  event: '#e6a800',
  motion: '#3d7be0',
  looks: '#8a55d7',
  sound: '#cf4fb3',
  control: '#e8892b',
  sensing: '#2aa6c9',
  operator: '#3aa65a',
  data: '#e0612b',
  pen: '#0e9f7e',
  end: '#d93f3f',
  ui: '#4a6fa5',
  other: '#6b7a90',
};

const JR_GROUP: Record<string, BlockGroup> = {
  onflag: 'event',
  onclick: 'event',
  ontouch: 'event',
  onmessage: 'event',
  message: 'event',
  forward: 'motion',
  back: 'motion',
  up: 'motion',
  down: 'motion',
  right: 'motion',
  left: 'motion',
  hop: 'motion',
  home: 'motion',
  say: 'looks',
  grow: 'looks',
  shrink: 'looks',
  same: 'looks',
  hide: 'looks',
  show: 'looks',
  playsnd: 'sound',
  playusersnd: 'sound',
  wait: 'control',
  stopmine: 'control',
  setspeed: 'control',
  repeat: 'control',
  forever: 'control',
  endstack: 'end',
  gotopage: 'end',
};

const GRID_GROUP: Record<string, BlockGroup> = {
  FORWARD: 'motion',
  TURN_LEFT: 'motion',
  TURN_RIGHT: 'motion',
  JUMP: 'motion',
  WAIT: 'control',
  REPEAT: 'control',
  IF_OBSTACLE: 'sensing',
  PICK: 'data',
};

const STAGE_PREFIX: Record<string, BlockGroup> = {
  event: 'event',
  motion: 'motion',
  looks: 'looks',
  sound: 'sound',
  control: 'control',
  sensing: 'sensing',
  operator: 'operator',
  data: 'data',
  pen: 'pen',
};

/** Nhóm của một khối trong Bí kíp, theo cách đặt tên của từng loại bài (Jr: opcode Jr; Khối: `nhóm_tên`; Robot: tên khối; Xưởng App: `Thành phần` hay `Thành phần.Sự kiện`). */
export function blockGroup(kind: GuideKind, block: string): BlockGroup {
  switch (kind) {
    case 'BLOCK_JR':
      return JR_GROUP[block] ?? 'other';
    case 'CODE_GRID':
      return GRID_GROUP[block] ?? 'other';
    case 'BLOCK_STAGE':
      return STAGE_PREFIX[block.split('_', 1)[0] ?? ''] ?? 'other';
    case 'APP_BUILDER':
      // `Button.Click` là một sự kiện của thành phần; `Button` chỉ là thành phần.
      return block.includes('.') ? 'event' : 'ui';
  }
}

/** Một bậc của thang gợi ý. */
export type Rung =
  | { kind: 'guide' }
  | { kind: 'hints'; hints: GuideHint[] }
  | { kind: 'ai' };

/**
 * Thang gợi ý tăng dần trong lúc làm bài thực hành: bậc 1 mở lại Bí kíp, bậc 2 là hai gợi ý đầu, bậc 3 là gợi ý thứ ba, rồi gợi ý AI nếu bật (`ai`; luật Kim cương cũ vẫn do `HintPanel` và api giữ).
 * Bậc nào không có gì để hiện thì bỏ (Bí kíp không có gợi ý nào thì chỉ còn bậc Bí kíp và AI), nên danh sách trả về luôn liền mạch từ bậc đầu.
 */
export function ladderRungs(guide: Guide, ai: boolean): Rung[] {
  const rungs: Rung[] = [{ kind: 'guide' }];
  const early = guide.hints.slice(0, 2);
  if (early.length > 0) rungs.push({ kind: 'hints', hints: early });
  const last = guide.hints.slice(2, 3);
  if (last.length > 0) rungs.push({ kind: 'hints', hints: last });
  if (ai) rungs.push({ kind: 'ai' });
  return rungs;
}

/** Số bậc đang mở sau một lần bấm "Gợi ý tiếp" (không vượt quá tổng số bậc). */
export function nextOpen(open: number, total: number): number {
  return Math.min(Math.max(open, 1) + 1, total);
}

/** Lỗi nhập của phần Bí kíp ở Studio (cùng luật api, báo trước khi lưu). */
export type GuideProblem = 'sayEmpty' | 'sayLong' | 'blocksMax' | 'blocksDuplicate' | 'hintsMax' | 'hintEmpty' | 'hintLong';

/** Bản nháp của Bí kíp ở Studio: chữ thô như người soạn gõ (`demoMediaId` là id ảnh của thư viện media, trống là không có). */
export type GuideDraft = { say: string; blocks: string[]; hints: string[]; demoMediaId?: string };

/**
 * Kiểm bản nháp Bí kíp theo luật của api. Bí kíp còn trống hoàn toàn (không lời, không khối, không ảnh, không gợi ý nào có chữ) là "không có Bí kíp", không phải lỗi. Gợi ý chứa lời giải thì máy không
 * biết (api cũng vậy): người soạn tự giữ, Studio nhắc bằng cảnh báo tĩnh.
 */
export function guideProblem(draft: GuideDraft): GuideProblem | null {
  if (isGuideBlank(draft)) return null;
  if (draft.say.trim() === '') return 'sayEmpty';
  if (draft.say.length > GUIDE_LIMITS.say) return 'sayLong';
  if (draft.blocks.length > GUIDE_LIMITS.blocks) return 'blocksMax';
  if (new Set(draft.blocks).size !== draft.blocks.length) return 'blocksDuplicate';
  if (draft.hints.length > GUIDE_LIMITS.hints) return 'hintsMax';
  if (draft.hints.some((hint) => hint.trim() === '')) return 'hintEmpty';
  if (draft.hints.some((hint) => hint.length > GUIDE_LIMITS.hint)) return 'hintLong';
  return null;
}

/** Chưa nhập gì: không gửi `guide` lên api (một ô gợi ý còn trống không tính là đã nhập). */
export function isGuideBlank(draft: GuideDraft): boolean {
  return draft.say.trim() === '' && draft.blocks.length === 0 && (draft.demoMediaId ?? '') === '' && draft.hints.every((hint) => hint.trim() === '');
}

/* ---- Nhớ "đã xem Bí kíp" theo bài trong phiên ---- */

const SEEN_PREFIX = 'moov.guide.seen:';
const memory = new Set<string>();
const listeners = new Set<() => void>();

/** Khoá nhớ theo bài và theo em (hai em dùng chung một thiết bị, một tab thì mỗi em thấy Bí kíp của mình); chưa biết em thì khoá theo bài. */
export const guideKey = (courseId: string, activityId: string, studentId?: string): string => `${studentId ? `${studentId}:` : ''}${courseId}:${activityId}`;

function storage(): Storage | null {
  try {
    return typeof sessionStorage === 'undefined' ? null : sessionStorage;
  } catch {
    // Trình duyệt chặn kho (chế độ riêng tư): chỉ nhớ trong bộ nhớ của trang.
    return null;
  }
}

/** Em đã xem Bí kíp của bài này trong phiên chưa (bộ nhớ trang, rồi `sessionStorage`). */
export function isGuideSeen(key: string): boolean {
  if (memory.has(key)) return true;
  try {
    if (storage()?.getItem(SEEN_PREFIX + key) === '1') {
      memory.add(key);
      return true;
    }
  } catch {
    // Đọc lỗi thì coi như chưa xem: hiện lại Bí kíp vô hại hơn là ẩn mất.
  }
  return false;
}

/** Ghi nhận đã xem (em bấm "Bắt đầu làm"); các nơi đang theo dõi được báo. */
export function markGuideSeen(key: string): void {
  memory.add(key);
  try {
    storage()?.setItem(SEEN_PREFIX + key, '1');
  } catch {
    // Hết chỗ hay bị chặn: vẫn nhớ trong bộ nhớ trang.
  }
  listeners.forEach((listener) => listener());
}

/** Cho `useSyncExternalStore`. */
export function subscribeGuideSeen(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

/** Chỉ cho test: xoá trí nhớ. */
export function resetGuideSeen(): void {
  memory.clear();
}
