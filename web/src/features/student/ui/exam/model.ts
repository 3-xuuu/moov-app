import { isRecord } from '@/features/activities/types';
import type { components } from '@/shared/api/schema';

export type ExamState = components['schemas']['ExamState'];
export type ExamActivity = components['schemas']['ExamActivity'];

/** Bài làm tài liệu (đoạn đọc, thẻ từ): không có câu hỏi, hiện ở cột trái của đề 2 cột (V1-16). */
export const isMaterial = (type: string | undefined) => type === 'CONTENT' || type === 'FLASHCARD';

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
};
export type SectionResult = { name: string; pointsEarned: number; pointsPossible: number; ungradedAnswers: number };
export type ExamResult = {
  items: ItemResult[];
  sections: SectionResult[];
  pointsEarned: number;
  pointsPossible: number;
  xpGained: number;
  streak: number | null;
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
  };
}
