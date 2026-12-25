/** Đếm chữ và tình trạng một bài viết. Cách đếm trùng api (`ExamGradingService.words`): tách theo khoảng trắng. */
export function countWords(text: string): number {
  const trimmed = text.trim();
  return trimmed ? trimmed.split(/\s+/).length : 0;
}

/** `empty` chưa viết gì; `doing` đã viết mà chưa đủ số chữ tối thiểu; `complete` đủ (bài không đòi số chữ thì có chữ là đủ). */
export type WritingStatus = 'empty' | 'doing' | 'complete';

export function writingStatus(text: string, minWords: number | null): WritingStatus {
  const words = countWords(text);
  if (words === 0) return 'empty';
  return minWords !== null && words < minWords ? 'doing' : 'complete';
}
