/**
 * Môn của khoá học (api V82, `content.CourseSubjects`): môn nào gợi ý dạng bài nào. Studio hiện các dạng của môn trước (giáo viên vẫn mở được "Dạng khác"), AI chỉ sinh dạng
 * của môn. Bản sao của `CourseSubjects.java`: đổi một bên thì đổi cả hai.
 */
export const COURSE_SUBJECTS = ['LANGUAGE', 'MATH', 'SCIENCE', 'CODING', 'BUSINESS', 'SKILLS', 'SPORTS', 'GENERAL'] as const;
export type CourseSubject = (typeof COURSE_SUBJECTS)[number];

export function isCourseSubject(value: unknown): value is CourseSubject {
  return typeof value === 'string' && COURSE_SUBJECTS.some((subject) => subject === value);
}

/** Môn lạ hay thiếu (khoá cũ, dữ liệu ngoài) là GENERAL. */
export function subjectOf(value: unknown): CourseSubject {
  return isCourseSubject(value) ? value : 'GENERAL';
}

const EVERY_TYPE = ['CONTENT', 'FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'DIALOGUE', 'WRITING', 'SPEAKING', 'TALK', 'CODE_GRID', 'PASSAGE', 'LISTENING', 'CODE_TEXT', 'APP_BUILDER', 'BLOCK_STAGE', 'BLOCK_JR'];

const SUBJECT_TYPES: Record<CourseSubject, readonly string[]> = {
  LANGUAGE: ['FLASHCARD', 'MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'DIALOGUE', 'PASSAGE', 'LISTENING', 'SPEAKING', 'TALK', 'WRITING', 'CONTENT'],
  MATH: ['MCQ', 'NUMERIC', 'FILL_BLANK', 'MATCH', 'ORDER', 'CONTENT', 'FLASHCARD'],
  SCIENCE: ['MCQ', 'NUMERIC', 'FILL_BLANK', 'MATCH', 'ORDER', 'PASSAGE', 'FLASHCARD', 'CONTENT'],
  CODING: ['CODE_GRID', 'CODE_TEXT', 'APP_BUILDER', 'BLOCK_STAGE', 'BLOCK_JR', 'MCQ', 'ORDER', 'FILL_BLANK', 'CONTENT'],
  BUSINESS: ['MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC', 'PASSAGE', 'DIALOGUE', 'WRITING', 'FLASHCARD', 'CONTENT'],
  SKILLS: ['MCQ', 'MATCH', 'ORDER', 'PASSAGE', 'DIALOGUE', 'WRITING', 'SPEAKING', 'TALK', 'FLASHCARD', 'CONTENT'],
  SPORTS: ['MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'FLASHCARD', 'CONTENT'],
  GENERAL: EVERY_TYPE,
};

/** Dạng bài của môn (mã `ActivityType`). */
export function subjectTypes(subject: unknown): readonly string[] {
  return SUBJECT_TYPES[subjectOf(subject)];
}

/** Thế giới mặc định khi tạo khoá theo môn (api đặt luôn; web dùng để báo trước). GENERAL không có. */
export const SUBJECT_WORLD: Partial<Record<CourseSubject, string>> = { LANGUAGE: 'sky', MATH: 'pyramid', SCIENCE: 'space', CODING: 'robot' };
