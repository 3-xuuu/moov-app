/** Các dạng đề AI chấm nháp được (cùng danh sách ở `content.WritingGuide` của api). `picture`: đề có hình, giáo viên phải tả tranh. */
export const AI_WRITING_TASKS = [
  { rubric: 'CAMBRIDGE_A2_KEY', taskType: 'EMAIL', picture: false },
  { rubric: 'CAMBRIDGE_A2_KEY', taskType: 'PICTURE_STORY', picture: true },
  { rubric: 'CAMBRIDGE_B1_PRELIMINARY', taskType: 'EMAIL', picture: false },
  { rubric: 'CAMBRIDGE_B1_PRELIMINARY', taskType: 'ARTICLE', picture: false },
  { rubric: 'CAMBRIDGE_B1_PRELIMINARY', taskType: 'STORY', picture: false },
  { rubric: 'CAMBRIDGE_A2_FLYERS', taskType: 'PICTURE_STORY', picture: true },
  { rubric: 'CAMBRIDGE_A1_MOVERS', taskType: 'MOVERS_COMPLETE_SENTENCE', picture: true },
  { rubric: 'CAMBRIDGE_A1_MOVERS', taskType: 'MOVERS_ANSWER_QUESTION', picture: true },
  { rubric: 'CAMBRIDGE_A1_MOVERS', taskType: 'MOVERS_WRITE_SENTENCE', picture: true },
] as const;

export const AI_MAX_POINTS = 6;
export const AI_MAX_POINT_LENGTH = 300;
/** Trần của ô gõ: rộng hơn 6 ý đủ dài để không cắt ngầm; `aiPointsValid` mới là luật. */
export const AI_POINTS_INPUT_MAX = 2400;

export function aiTaskIndex(rubric: string | undefined, taskType: string | undefined): number {
  return AI_WRITING_TASKS.findIndex((item) => item.rubric === rubric && item.taskType === taskType);
}

/** Mỗi dòng một ý, bỏ dòng trống. */
export function aiPointLines(raw: string): string[] {
  return raw.split('\n').map((line) => line.trim()).filter(Boolean);
}

export function aiPointsValid(raw: string): boolean {
  const lines = aiPointLines(raw);
  return lines.length <= AI_MAX_POINTS && lines.every((line) => line.length <= AI_MAX_POINT_LENGTH);
}
