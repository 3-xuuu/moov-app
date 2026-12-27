/** Bản sao của api (`content/TalkTasks.java`): các cặp rubric, taskType mà bài nói tự do nhận, và đề nào dựa trên tranh (xuất bản đòi ảnh và mô tả tranh). Sửa api thì sửa cả đây. */
const CAMBRIDGE = ['CAMBRIDGE_PRE_A1_STARTERS', 'CAMBRIDGE_A1_MOVERS', 'CAMBRIDGE_A2_FLYERS', 'CAMBRIDGE_A2_KEY', 'CAMBRIDGE_B1_PRELIMINARY'] as const;
const CAMBRIDGE_TASKS = [
  { taskType: 'ANSWER_QUESTION', picture: false },
  { taskType: 'DESCRIBE_PICTURE', picture: true },
  { taskType: 'TELL_STORY', picture: true },
  { taskType: 'DISCUSSION', picture: false },
] as const;

export const TALK_TASKS = [
  ...CAMBRIDGE.flatMap((rubric) => CAMBRIDGE_TASKS.map((task) => ({ rubric, ...task }))),
  { rubric: 'IELTS_ACADEMIC', taskType: 'IELTS_PART_1', picture: false },
  { rubric: 'IELTS_ACADEMIC', taskType: 'IELTS_PART_2', picture: false },
  { rubric: 'IELTS_ACADEMIC', taskType: 'IELTS_PART_3', picture: false },
  { rubric: 'TOEIC_SW', taskType: 'TOEIC_S_DESCRIBE_PICTURE', picture: true },
  { rubric: 'TOEIC_SW', taskType: 'TOEIC_S_RESPOND', picture: false },
  { rubric: 'TOEIC_SW', taskType: 'TOEIC_S_RESPOND_WITH_INFO', picture: false },
  { rubric: 'TOEIC_SW', taskType: 'TOEIC_S_OPINION', picture: false },
] as const;

/** Các dạng AI SOẠN được đề: chỉ đề không có tranh (cùng luật với `StudioJobService.speakable`). */
export const AI_TALK_TASKS = TALK_TASKS.filter((task) => !task.picture);

export const TALK_RUBRICS: readonly string[] = [...new Set(TALK_TASKS.map((task) => task.rubric))];

/** IELTS phần 2 có ý gợi trên thẻ đề; TOEIC câu 8 đến 10 có thông tin cho sẵn. */
export const talkHasCues = (taskType: string) => taskType === 'IELTS_PART_2';
export const talkHasInfo = (taskType: string) => taskType === 'TOEIC_S_RESPOND_WITH_INFO';
export const talkTask = (rubric: string, taskType: string) => TALK_TASKS.find((task) => task.rubric === rubric && task.taskType === taskType);

export const TALK_CUES_MAX = 6;
export const TALK_CUE_LENGTH = 200;
export const TALK_PREP_MAX = 180;
export const TALK_SECONDS_MIN = 5;
export const TALK_SECONDS_MAX = 180;
