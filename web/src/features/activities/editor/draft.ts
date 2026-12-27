import { isRecord } from '../types';
import {
  dialogueProblem,
  hasInvalidGraph,
  incompleteProblem,
  isActivityType,
  isGraded,
  isHintable,
  writingGuideProblem,
  parseContent,
  parseDecimal,
  serialize,
  wordsProblem,
  type ActivityType,
  type EContent,
} from './model';

/** Bài tập đang sửa, đọc từ `GET /api/admin/courses/{id}/activities/{id}` (bản CÓ ĐÁP ÁN, chỉ Studio). */
export type Loaded = { type: ActivityType; lessonId: string; title: string; points: number | null; section: string; hintEnabled: boolean; content: EContent };

export function parseLoaded(raw: unknown): Loaded | null {
  if (!isRecord(raw) || !isActivityType(raw.type) || typeof raw.title !== 'string' || typeof raw.lessonId !== 'string') return null;
  const content = parseContent(raw.type, raw.content);
  return content
    ? {
        type: raw.type,
        lessonId: raw.lessonId,
        title: raw.title,
        points: typeof raw.points === 'number' ? raw.points : null,
        section: typeof raw.section === 'string' ? raw.section : '',
        hintEnabled: raw.hintEnabled === true,
        content,
      }
    : null;
}

/** Thân `POST`/`PUT` bài tập. */
export type SaveBody = { type: ActivityType; title: string; points: number | undefined; section: string | undefined; hintEnabled: boolean | undefined; content: Record<string, unknown> };

/** Dịch lỗi cục bộ: `t(key, values)` của namespace `centerAdmin.activityEditor`. */
type Translate = (key: string, values?: Record<string, string | number>) => string;

/**
 * Kiểm tra bài đang soạn ở trình duyệt (api vẫn kiểm tra lại mọi thứ) và dựng thân lưu. Dùng chung cho màn soạn một bài (đề thi)
 * và trình soạn bài học 3 cột (tự lưu). Trả `error` là câu báo lỗi đã dịch; không có lỗi thì trả `body`.
 */
export function buildSaveBody(args: { type: ActivityType; title: string; points: string; content: EContent; section: string; hintEnabled: boolean; exam: boolean; t: Translate }): { error: string } | { body: SaveBody } {
  const { type, content, t } = args;
  const title = args.title.trim();
  if (!title) return { error: t('titleRequired') };
  const pointsValue = args.points.trim() === '' ? undefined : Number(args.points);
  if (pointsValue !== undefined && (!Number.isInteger(pointsValue) || pointsValue < 0 || pointsValue > 1000)) return { error: t('pointsInvalid') };
  if (content.type === 'NUMERIC' && (parseDecimal(content.answer) === null || (parseDecimal(content.tolerance) ?? -1) < 0)) return { error: t('numericInvalid') };
  if (hasInvalidGraph(content)) return { error: t('graphInvalid') };
  const incomplete = incompleteProblem(content);
  // Lỗi của khối dẫn chuyện và Bí kíp (Nhóm 13) có thông báo riêng ở `guideProblem.*`.
  if (incomplete) return { error: t(`${/^(story|guide)/.test(incomplete.code) ? 'guideProblem' : 'problem'}.${incomplete.code}`, { n: incomplete.n ?? 0 }) };
  if (content.type === 'DIALOGUE') {
    const problem = dialogueProblem(content);
    if (problem) return { error: t(`dialogue.problem.${problem.code}`, { n: 'turn' in problem ? problem.turn : 0 }) };
  }
  if (content.type === 'WRITING') {
    const words = wordsProblem(content);
    if (words) return { error: t(`writing.${words}`) };
    const problem = writingGuideProblem(content);
    if (problem) return { error: t(`writing.${problem}`) };
  }
  // Phần chỉ có trong đề thi; trống là phần chung không tên.
  const section = args.exam ? args.section.trim() || undefined : undefined;
  // Auto-Hint: chỉ gửi cho loại và bài học được phép (api từ chối bật ở chỗ khác); sửa bài mà vắng thì api giữ nguyên, nên gửi cả khi tắt.
  const hintEnabled = isHintable(type, args.exam) ? args.hintEnabled : undefined;
  return { body: { type, title, points: isGraded(type) ? pointsValue : undefined, section, hintEnabled, content: serialize(content) } };
}
