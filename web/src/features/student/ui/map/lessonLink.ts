import { isExam, lessonDone, lessonPath, type MapLesson } from './model';

export function lessonHref(courseId: string, item: MapLesson): string {
  return lessonPath(courseId, item.lesson.id ?? '', isExam(item.lesson));
}

/** Nhãn nút vào bài: chưa làm bài tập nào là "Bắt đầu học", làm dở là "Học tiếp", xong rồi là "Ôn lại". */
export function startLabel(item: MapLesson, t: (key: string) => string): string {
  if (isExam(item.lesson)) return lessonDone(item.lesson) ? t('examRetake') : t('examStart');
  if (lessonDone(item.lesson)) return t('review');
  return (item.lesson.activitiesDone ?? 0) > 0 ? t('continue') : t('start');
}
