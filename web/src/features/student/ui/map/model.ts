import type { components } from '@/shared/api/schema';

export type CourseState = components['schemas']['CourseState'];
export type ModuleState = components['schemas']['ModuleState'];
export type LessonState = components['schemas']['LessonState'];

/** Một bài trên bản đồ: số thứ tự trong cả khoá (như "Bài 13" của Figma) và chặng chứa nó. */
export type MapLesson = { lesson: LessonState; module: ModuleState; moduleIndex: number; number: number };

export function flattenLessons(course: CourseState): MapLesson[] {
  const out: MapLesson[] = [];
  (course.modules ?? []).forEach((module, moduleIndex) => {
    for (const lesson of module.lessons ?? []) out.push({ lesson, module, moduleIndex, number: out.length + 1 });
  });
  return out;
}

export function lessonDone(lesson: LessonState): boolean {
  const total = lesson.activitiesTotal ?? 0;
  return total > 0 && (lesson.activitiesDone ?? 0) >= total;
}

/**
 * Bài đang học: bài đầu tiên còn bài tập chưa làm. Bỏ qua đề thi: web chưa có phòng thi (lát U5), nếu chọn đề thi làm bài
 * đang học thì nút lớn trên bản đồ dẫn vào ngõ cụt và các bài sau không bao giờ thành "đang học". Học hết thì null.
 */
export function currentLesson(lessons: MapLesson[]): MapLesson | null {
  return lessons.find((item) => !isExam(item.lesson) && (item.lesson.activitiesTotal ?? 0) > 0 && !lessonDone(item.lesson)) ?? null;
}

/**
 * Đường đi zigzag: mỗi bài lệch ngang theo hình sin, để các điểm nối thành con đường uốn lượn như bản đồ của Figma (V1-03,
 * V3-08) mà không cần toạ độ riêng cho từng ảnh bản đồ. Trả về độ lệch tính bằng phần của biên độ (-1..1).
 */
export function zigzag(index: number): number {
  return Math.round(Math.sin(index * 0.85) * 100) / 100;
}

/** Bài đề thi chưa mở được ở web (phòng thi làm ở lát U5): bản đồ hiện nhưng không có nút vào. */
export function isExam(lesson: LessonState): boolean {
  return lesson.kind === 'EXAM';
}
