// Hàm thuần của màn "Xem lại bài làm" (Nhóm 13, P6). Không import gì ngoài kiểu nên Node và Playwright chạy thẳng được.

/** Một bài tập trong phản hồi của `GET /api/student/courses/{c}/lessons/{l}/review`. `answer` và `feedback` cùng dạng với body nộp bài và phản hồi sau khi nộp. */
export type ReviewActivity = {
  activityId: string;
  type: string;
  title: string;
  attempted: boolean;
  fraction: number | null;
  answer: unknown;
  feedback: unknown;
};

export type LessonReview = { lessonId: string; title: string; activities: ReviewActivity[] };

/** Trạng thái hiển thị của một bài tập: đúng, một phần, sai, đã xem (bài đọc, thẻ từ không chấm điểm), chưa làm. */
export type ReviewStatus = 'right' | 'partial' | 'wrong' | 'seen' | 'todo';

/**
 * Loại bài KHÔNG chấm điểm (đối chiếu `ActivityType.scored()` của api: CONTENT, FLASHCARD, WRITING). Api vẫn trả `fraction` = 1 cho bài đã nộp của các loại này ("nộp nghĩa là đã xem xong"),
 * nên trạng thái "Đã xem" và việc ẩn dấu % quyết theo loại bài, KHÔNG theo `fraction`.
 */
export const UNGRADED = new Set(['CONTENT', 'FLASHCARD', 'WRITING', 'TALK']);

/** Loại bài không có câu trả lời để xem lại (đọc và thẻ từ); bài viết không chấm nhưng có bài làm để xem. */
export const NO_ANSWER = new Set(['CONTENT', 'FLASHCARD', 'TALK']);

/**
 * Câu trả lời đã lưu còn khớp với các mục đang hiện không. MATCH và ORDER lưu id mục là token HMAC theo phiên bản xuất bản: giáo viên xuất bản lại thì id lưu không còn khớp id đang hiện, và
 * player sẽ lặng lẽ rơi về thứ tự mới (đúng sai lệch). ORDER: `itemIds` phải là hoán vị đúng của các mục; MATCH: mọi cặp phải có vế trái và vế phải đang hiện. Loại khác: luôn khớp.
 */
export function answerFits(type: string, shown: { itemIds?: readonly string[]; lefts?: readonly string[]; rights?: readonly string[] }, answer: { itemIds?: readonly string[]; pairs?: Readonly<Record<string, string>> }): boolean {
  if (type === 'ORDER') {
    const saved = answer.itemIds;
    const items = shown.itemIds ?? [];
    return !!saved && saved.length === items.length && new Set(saved).size === saved.length && saved.every((id) => items.includes(id));
  }
  if (type === 'MATCH') {
    const entries = Object.entries(answer.pairs ?? {});
    return entries.every(([left, right]) => !!shown.lefts?.includes(left) && !!shown.rights?.includes(right));
  }
  return true;
}

/** Dấu vân ngắn của một giá trị JSON (đổi khi nội dung đổi): dùng làm phần của `key` để dựng lại player khi đáp án hay phản hồi đổi sau khi làm lại. */
export function fingerprint(value: unknown): string {
  const text = JSON.stringify(value) ?? '';
  let hash = 5381;
  for (let i = 0; i < text.length; i++) hash = ((hash << 5) + hash + text.charCodeAt(i)) | 0;
  return (hash >>> 0).toString(36);
}

/** Số sao 1 đến 3 của bài từ điểm bài (0 đến 1): từ 0,9 là 3 sao, từ 0,6 là 2 sao, lớn hơn 0 là 1 sao; chưa có điểm (null) hay 0 là 0 sao. */
export function starsOf(score: number | null | undefined): 0 | 1 | 2 | 3 {
  if (score === null || score === undefined || Number.isNaN(score) || score <= 0) return 0;
  if (score >= 0.9) return 3;
  if (score >= 0.6) return 2;
  return 1;
}

/**
 * Trạng thái của một bài tập. Chưa làm là `todo`; làm rồi mà loại bài không chấm (`UNGRADED`) hay không có điểm (null) là `seen`;
 * có điểm thì 1 là đúng, lớn hơn 0 là một phần, 0 là sai. Sai số của số thực (0,9999999) tính là đúng.
 */
export function statusOf(item: Pick<ReviewActivity, 'attempted' | 'fraction' | 'type'>): ReviewStatus {
  if (!item.attempted) return 'todo';
  if (UNGRADED.has(item.type) || item.fraction === null || item.fraction === undefined) return 'seen';
  if (item.fraction >= 1 - 1e-9) return 'right';
  return item.fraction > 0 ? 'partial' : 'wrong';
}

/** Đếm số bài tập theo trạng thái (cho dòng tóm tắt ở đầu danh sách). */
export function countStatuses(items: Pick<ReviewActivity, 'attempted' | 'fraction' | 'type'>[]): Record<ReviewStatus, number> {
  const out: Record<ReviewStatus, number> = { right: 0, partial: 0, wrong: 0, seen: 0, todo: 0 };
  for (const item of items) out[statusOf(item)] += 1;
  return out;
}

/**
 * Điểm bài từ sườn khoá. `LessonState.score` (0 đến 1 hay null) do api tính; `schema.d.ts` chưa có trường này (chưa chạy `gen:api`)
 * nên đọc bằng kiểm kiểu. Api cũ không có trường thì null (không hiện sao).
 */
export function scoreOf(lesson: unknown): number | null {
  if (typeof lesson !== 'object' || lesson === null) return null;
  const score = (lesson as Record<string, unknown>).score;
  return typeof score === 'number' && Number.isFinite(score) ? score : null;
}

/** Đường vào xem lại của một bài (không phải đề thi: api trả 404 `REVIEW_NOT_AVAILABLE`). */
export function reviewPath(courseId: string, lessonId: string): string {
  return `/courses/${courseId}/lessons/${lessonId}/review`;
}

/** Đường "Làm lại": mở bài học và bắt đầu ở bài tập này. */
export function retryPath(courseId: string, lessonId: string, activityId: string): string {
  return `/courses/${courseId}/lessons/${lessonId}?activity=${encodeURIComponent(activityId)}`;
}

/** Vị trí bài tập bắt đầu từ tham số `?activity=<id>`; không có hay không khớp bài nào thì null (người gọi dùng bài đầu tiên chưa làm). */
export function startIndex(activityIds: (string | undefined)[], param: string | null): number | null {
  if (!param) return null;
  const index = activityIds.findIndex((id) => id === param);
  return index >= 0 ? index : null;
}
