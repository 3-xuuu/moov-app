import { isRecord, parseActivity, parseScript, type ScriptLine } from '@/features/activities/types';
import type { components } from '@/shared/api/schema';

export type ExamState = components['schemas']['ExamState'];
export type ExamActivity = components['schemas']['ExamActivity'];

export type ItemResult = {
  id: string;
  type: string;
  section: string | null;
  answered: boolean;
  graded: boolean;
  fraction: number;
  correct: boolean;
  pointsEarned: number;
  pointsPossible: number;
  explanation: string | null;
  /** Lời băng của bài nghe (chỉ có khi đề cho xem đáp án). */
  script: ScriptLine[] | null;
  /** Link nghe lại bài nghe, ký mới mỗi lần mở kết quả. */
  audioUrl: string | null;
  /** Điểm thầy cô duyệt cho bài nói (thang 100), có khi đề cho xem đáp án. */
  teacher: { score: number; comment: string | null } | null;
};
export type SectionResult = { name: string; pointsEarned: number; pointsPossible: number; ungradedAnswers: number };
export type ExamResult = {
  items: ItemResult[];
  sections: SectionResult[];
  pointsEarned: number;
  pointsPossible: number;
  xpGained: number;
  streak: number | null;
  /** Đề chứng chỉ có phần thực hành (K5c phần B): điểm đề = (100 - w)% lý thuyết + w% thực hành. Khi có, `pointsEarned/pointsPossible` đã theo thang 10000 nên chỉ hiện phần trăm. */
  weighted: { theoryPercent: number; practicalPercent: number; practicalWeight: number; percent: number } | null;
};

const num = (value: unknown) => (typeof value === 'number' ? value : 0);
const text = (value: unknown) => (typeof value === 'string' ? value : null);

/** Kết quả đề (`ExamStore.finalize` dựng; schema khai `JsonNode`) đọc bằng type guard, không ép kiểu. */
export function parseResult(value: unknown): ExamResult | null {
  if (!isRecord(value) || !Array.isArray(value.activities)) return null;
  const items: ItemResult[] = value.activities.filter(isRecord).map((item) => ({
    id: text(item.id) ?? '',
    type: text(item.type) ?? '',
    section: text(item.section),
    answered: item.answered === true,
    graded: item.graded === true,
    fraction: num(item.fraction),
    correct: item.correct === true,
    pointsEarned: num(item.pointsEarned),
    pointsPossible: num(item.pointsPossible),
    explanation: isRecord(item.feedback) ? text(item.feedback.explanation) : null,
    script: isRecord(item.feedback) ? parseScript(item.feedback.script) : null,
    audioUrl: isRecord(item.feedback) ? text(item.feedback.audioUrl) : null,
    teacher: isRecord(item.teacher) ? { score: num(item.teacher.score), comment: text(item.teacher.comment) } : null,
  }));
  const sections: SectionResult[] = (Array.isArray(value.sections) ? value.sections : []).filter(isRecord).map((section) => ({
    name: text(section.name) ?? '',
    pointsEarned: num(section.pointsEarned),
    pointsPossible: num(section.pointsPossible),
    ungradedAnswers: num(section.ungradedAnswers),
  }));
  return {
    items,
    sections,
    pointsEarned: num(value.pointsEarned),
    pointsPossible: num(value.pointsPossible),
    xpGained: num(value.xpGained),
    streak: typeof value.streak === 'number' ? value.streak : null,
    weighted: isRecord(value.weighted)
      ? { theoryPercent: num(value.weighted.theoryPercent), practicalPercent: num(value.weighted.practicalPercent), practicalWeight: num(value.weighted.practicalWeight), percent: num(value.weighted.percent) }
      : null,
  };
}

/** Điểm thang của một phần (B25): `score` null khi phần không quy ra điểm thang (ví dụ Speaking) hoặc còn chờ chấm (`pending`); `max` chỉ có ở phần giáo viên chấm mà thang khác mặc định (TOEIC Writing: 200). */
export type ScaleSection = { name: string; raw: number; possible: number; score: number | null; pending: boolean; max: number | null };
/** `TOEIC_RAW` (TOEIC Viết): tổng điểm thô giáo viên chấm, kèm `max` là tổng điểm tối đa (28 với đủ 8 câu). */
export type ExamScale = { kind: 'IELTS_BAND' | 'TOEIC_SCALED' | 'TOEIC_RAW'; sections: ScaleSection[]; overall: number | null; pendingWriting: boolean; max: number | null };
export type Criterion = { code: string; max: number; score: number };
/** Điểm và nhận xét của giáo viên cho một bài viết; `criteria` rỗng với bài chấm bằng một điểm số. */
export type WritingGrade = { activityId: string; score: number; comment: string | null; criteria: Criterion[] };

/** Khối `scale` của kết quả (`ExamScoring.scale`; schema khai `JsonNode`): sai hình dạng thì null, màn hình chỉ hiện điểm thô. */
export function parseScale(value: unknown): ExamScale | null {
  if (!isRecord(value) || (value.kind !== 'IELTS_BAND' && value.kind !== 'TOEIC_SCALED' && value.kind !== 'TOEIC_RAW') || !Array.isArray(value.sections)) return null;
  const sections: ScaleSection[] = value.sections.filter(isRecord).map((section) => ({
    name: text(section.name) ?? '',
    raw: num(section.raw),
    possible: num(section.possible),
    score: typeof section.score === 'number' ? section.score : null,
    pending: section.pending === true,
    max: typeof section.max === 'number' ? section.max : null,
  }));
  return { kind: value.kind, sections, overall: typeof value.overall === 'number' ? value.overall : null, pendingWriting: value.pendingWriting === true, max: typeof value.max === 'number' ? value.max : null };
}

export function parseWriting(value: unknown): WritingGrade[] {
  if (!Array.isArray(value)) return [];
  return value.filter(isRecord).map((grade) => ({
    activityId: text(grade.activityId) ?? '',
    score: num(grade.score),
    comment: text(grade.comment),
    criteria: (Array.isArray(grade.criteria) ? grade.criteria : []).filter(isRecord).map((criterion) => ({ code: text(criterion.code) ?? '', max: num(criterion.max), score: num(criterion.score) })),
  }));
}

/** Id các câu nhỏ của bài đọc và bài nghe (theo thứ tự hiện). Loại bài khác: rỗng, cả bài là một câu. */
export function partIds(activity: ExamActivity): string[] {
  const parsed = parseActivity(activity.type, activity.content);
  return parsed?.type === 'PASSAGE' || parsed?.type === 'LISTENING' ? parsed.questions.map((question) => question.id) : [];
}

/** Id các câu nhỏ đã trả lời trong một câu trả lời (`Answer` lúc đang làm, hay nháp đọc từ api). */
export function answeredParts(answer: unknown): string[] {
  return isRecord(answer) && isRecord(answer.answers) ? Object.keys(answer.answers) : [];
}
