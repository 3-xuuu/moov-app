import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type WritingItem = components['schemas']['WritingItem'];
export type QueuePage = components['schemas']['WritingQueuePage'];
export type WritingStatus = 'PENDING' | 'GRADED';
export type Criterion = { code: string; max: number };
export type Marks = Partial<Record<string, number>>;

/** Hệ thi của hàng chờ (api `WritingRubrics.SYSTEMS`), theo thứ tự nút lọc. */
export const SYSTEMS = ['MOVERS', 'FLYERS', 'KET', 'PET', 'IELTS', 'TOEIC'] as const;
export type System = (typeof SYSTEMS)[number];

/** Mọi truy vấn hàng chờ chấm: lưu điểm xong thì làm mới cả nhánh này. */
export const QUEUE_KEY = ['admin', 'exam-writings'] as const;
export const PAGE_SIZE = 20;

export type Ref = { attemptId: string; activityId: string };
export const refOf = (item: WritingItem): Ref => ({ attemptId: item.attemptId ?? '', activityId: item.activityId ?? '' });

/** Chờ chấm thì cũ nhất trước (ai nộp trước được chấm trước), đã chấm thì mới nhất trước. */
export const fetchQueue = (status: WritingStatus, system: System | null, page: number, size = PAGE_SIZE) =>
  api.get<QueuePage>('/api/admin/reports/exam-writings', { status, system, sort: status === 'PENDING' ? 'OLDEST' : 'NEWEST', page, size });

/** Mọi bài viết đã trả lời của một lần thi (Task 1, Task 2; câu 1 đến 8), theo thứ tự trong đề. */
export const fetchAttempt = (attemptId: string) => api.get<QueuePage>('/api/admin/reports/exam-writings', { status: 'ALL', attemptId, sort: 'OLDEST', page: 0, size: 100 });

export function criteriaOf(item: WritingItem): Criterion[] | null {
  return item.criteria ? item.criteria.map((c) => ({ code: c.code ?? '', max: c.max ?? 0 })) : null;
}

export const sum = (values: readonly number[]) => values.reduce((total, value) => total + value, 0);

/** Band IELTS làm tròn tới 0,5: 0,25 lên 0,5 và 0,75 lên 1,0 (cùng cách với `ExamScoring.roundBand`). */
export const roundBand = (value: number) => Math.floor(value * 2 + 0.5) / 2;

/**
 * Điểm bài tính sẵn trên web để giáo viên thấy trước khi lưu (số chính thức là số server trả, `ExamGradingService.total`): IELTS trung bình làm tròn tới 0,5, TOEIC Viết là điểm thô, còn lại quy
 * về 100. Chưa chấm đủ tiêu chí thì null.
 */
export function previewScore(scale: string, criteria: readonly Criterion[], marks: Marks): number | null {
  const given = criteria.flatMap((c) => (marks[c.code] === undefined ? [] : [marks[c.code]!]));
  if (given.length !== criteria.length) return null;
  if (scale === 'IELTS_BAND') return roundBand(sum(given) / criteria.length);
  if (scale === 'TOEIC_RAW') return sum(given);
  return Math.round((sum(given) * 100) / sum(criteria.map((c) => c.max)));
}

/** Điểm một bài chấm bằng một số (không có bộ tiêu chí): cùng luật với `ExamGradingService.validScore`. */
export function parseScore(scale: string, raw: string): number | null {
  if (raw.trim() === '') return null;
  const value = Number(raw.trim().replace(',', '.'));
  if (!Number.isFinite(value)) return null;
  const ok =
    scale === 'IELTS_BAND'
      ? value >= 0 && value <= 9 && Number.isInteger(value * 2)
      : scale === 'TOEIC_SCALED'
        ? value >= 0 && value <= 200 && value % 10 === 0
        : value >= 0 && value <= 100 && Number.isInteger(value);
  return ok ? value : null;
}
