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
  { rubric: 'IELTS_ACADEMIC', taskType: 'IELTS_TASK_1', picture: true },
  { rubric: 'IELTS_ACADEMIC', taskType: 'IELTS_TASK_2', picture: false },
  { rubric: 'IELTS_GENERAL', taskType: 'IELTS_TASK_1', picture: false },
  { rubric: 'IELTS_GENERAL', taskType: 'IELTS_TASK_2', picture: false },
  { rubric: 'TOEIC_SW', taskType: 'TOEIC_W_PICTURE_SENTENCE', picture: true },
  { rubric: 'TOEIC_SW', taskType: 'TOEIC_W_WRITTEN_REQUEST', picture: false },
  { rubric: 'TOEIC_SW', taskType: 'TOEIC_W_OPINION_ESSAY', picture: false },
] as const;

/** Các dạng AI SOẠN được đề: chỉ đề không có hình (cùng luật với `StudioJobService.writable`). */
export const AI_WRITABLE_TASKS = AI_WRITING_TASKS.filter((item) => !item.picture);

/** Điểm của dạng này có quy ra thang 100 được không (cùng luật với `WritingGuide.convertsToPercent`): band IELTS và điểm câu TOEIC thì không. */
export function aiConvertsToPercent(rubric: string | undefined): boolean {
  return rubric?.startsWith('CAMBRIDGE_') ?? false;
}

export function aiIsIelts(rubric: string | undefined): boolean {
  return rubric?.startsWith('IELTS_') ?? false;
}

/** Điểm IELTS một bài là trung bình bốn tiêu chí (ai-service trả chưa làm tròn): hiện theo nấc nửa band, .25 và .75 làm tròn lên. Dạng khác giữ nguyên. */
export function aiShownTotal(rubric: string | undefined, total: number): number {
  return aiIsIelts(rubric) ? Math.round(total * 2) / 2 : total;
}

/** Hệ tính số lượt chấm (cùng luật với `CenterQuotas.WritingGradeRuns.of` của api). */
export function aiRunsSystem(rubric: string): 'ielts' | 'cambridge' | 'toeic' {
  if (aiIsIelts(rubric)) return 'ielts';
  return rubric.startsWith('CAMBRIDGE_') ? 'cambridge' : 'toeic';
}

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
