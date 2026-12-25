import { parseActivity, type Block } from '../types';

/**
 * "Đề nói" (Nhóm 15): bài học có ít nhất một câu nói tự do (`TALK`). Mọi câu nói của nó (nói tự do và đọc to) được đánh số liền nhau và gom thành phần theo dạng đề; web suy từ `taskType` và
 * `rubric` vì `LessonView` không mang hệ thi. Hàm thuần: dùng chung cho phòng nói, màn thử micro và màn kết thúc.
 */
export type SpeakingSystem = 'IELTS' | 'TOEIC' | 'MOVERS' | 'FLYERS' | 'KET' | 'PET' | 'STARTERS';
export type PartKind = 'IELTS_1' | 'IELTS_2' | 'IELTS_3' | 'ALOUD' | 'PICTURE' | 'STORY' | 'ANSWER' | 'DISCUSS' | 'INFO' | 'OPINION';
export type CheckSet = 'answer' | 'card' | 'picture' | 'story' | 'info' | 'opinion';

export type RoomQuestion = {
  activityId: string;
  /** Vị trí trong `activities` của bài học. */
  index: number;
  /** Số thứ tự trong các câu nói, bắt đầu từ 1. */
  no: number;
  kind: PartKind;
  type: 'TALK' | 'SPEAKING';
  /** Câu hỏi để hiện trong danh sách: khối chữ cuối của đề (khối đầu là câu dẫn chung), không có thì tên bài. */
  text: string;
  /** Giây chuẩn bị cộng giây nói; câu đọc to tính theo số câu. */
  seconds: number;
};
export type RoomPart = { kind: PartKind; questions: RoomQuestion[] };
export type Room = { system: SpeakingSystem; parts: RoomPart[]; questions: RoomQuestion[] };

const KINDS: Record<string, PartKind> = {
  IELTS_PART_1: 'IELTS_1',
  IELTS_PART_2: 'IELTS_2',
  IELTS_PART_3: 'IELTS_3',
  TOEIC_S_DESCRIBE_PICTURE: 'PICTURE',
  TOEIC_S_RESPOND: 'ANSWER',
  TOEIC_S_RESPOND_WITH_INFO: 'INFO',
  TOEIC_S_OPINION: 'OPINION',
  DESCRIBE_PICTURE: 'PICTURE',
  TELL_STORY: 'STORY',
  ANSWER_QUESTION: 'ANSWER',
  DISCUSSION: 'DISCUSS',
};

const CAMBRIDGE: Record<string, SpeakingSystem> = {
  CAMBRIDGE_PRE_A1_STARTERS: 'STARTERS',
  CAMBRIDGE_A1_MOVERS: 'MOVERS',
  CAMBRIDGE_A2_FLYERS: 'FLYERS',
  CAMBRIDGE_A2_KEY: 'KET',
  CAMBRIDGE_B1_PRELIMINARY: 'PET',
};

function systemOf(rubric: string): SpeakingSystem {
  if (rubric.startsWith('IELTS_')) return 'IELTS';
  return CAMBRIDGE[rubric] ?? 'TOEIC';
}

export const checkSetOf = (kind: PartKind): CheckSet =>
  kind === 'IELTS_2' ? 'card' : kind === 'PICTURE' ? 'picture' : kind === 'STORY' ? 'story' : kind === 'INFO' ? 'info' : kind === 'OPINION' || kind === 'DISCUSS' || kind === 'IELTS_3' ? 'opinion' : 'answer';

const lastText = (blocks: Block[]) => blocks.reduce<string | null>((found, block) => (block.type === 'TEXT' ? block.markdown : found), null);

/** Một câu đọc to mất chừng này giây (đọc, chờ chấm, xem lại): chỉ để ước thời gian ở màn thử micro. */
const READ_SECONDS = 30;

/** Null khi bài học không có câu nói tự do: bài đó giữ màn bài học thường. */
export function speakingRoomOf(activities: readonly { id?: string; type?: string; title?: string; content?: unknown }[]): Room | null {
  let system: SpeakingSystem | null = null;
  const questions: RoomQuestion[] = [];
  activities.forEach((view, index) => {
    if (view.type !== 'TALK' && view.type !== 'SPEAKING') return;
    const activity = parseActivity(view.type, view.content);
    if (!activity || !view.id || (activity.type !== 'TALK' && activity.type !== 'SPEAKING')) return;
    if (activity.type === 'TALK') system ??= systemOf(activity.rubric);
    questions.push({
      activityId: view.id,
      index,
      no: questions.length + 1,
      kind: activity.type === 'TALK' ? (KINDS[activity.taskType] ?? 'ANSWER') : 'ALOUD',
      type: activity.type,
      text: (activity.type === 'TALK' ? lastText(activity.prompt)?.replace(/[*_`#>]/g, '') : null) ?? view.title ?? '',
      seconds: activity.type === 'TALK' ? activity.prepSeconds + activity.talkSeconds : activity.sentences.length * READ_SECONDS,
    });
  });
  if (!system) return null;
  const parts: RoomPart[] = [];
  for (const question of questions) {
    const last = parts[parts.length - 1];
    if (last && last.kind === question.kind) last.questions.push(question);
    else parts.push({ kind: question.kind, questions: [question] });
  }
  return { system, parts, questions };
}
