'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { ActivityTypeIcon, CheckIcon, PlayIcon } from '../hub/icons';
import { BTN_ORANGE } from '../hub/styles';
import { isExam, lessonDone, type MapLesson } from './model';

/** Màu ô icon theo loại bài (V1-04): chỉ để phân biệt nhanh, chữ bên cạnh đã nói loại gì. */
const TYPE_TONE: Record<string, string> = {
  CONTENT: 'bg-site-cyan-soft text-site-cyan-ink',
  FLASHCARD: 'bg-site-navy text-white',
  MCQ: 'bg-site-orange text-site-night',
  FILL_BLANK: 'bg-site-orange text-site-night',
  MATCH: 'bg-site-green text-white',
  ORDER: 'bg-site-green text-white',
  NUMERIC: 'bg-site-navy text-white',
  DIALOGUE: 'bg-site-cyan-soft text-site-cyan-ink',
  WRITING: 'bg-site-navy text-white',
};

/** Đường vào một bài học (đề thi chưa có phòng thi ở web: null). */
export function lessonHref(courseId: string, item: MapLesson): string | null {
  return isExam(item.lesson) ? null : `/courses/${courseId}/lessons/${item.lesson.id}`;
}

/** Nhãn nút vào bài: chưa làm bài tập nào là "Bắt đầu học", làm dở là "Học tiếp", xong rồi là "Ôn lại". */
export function startLabel(item: MapLesson, t: (key: string) => string): string {
  if (lessonDone(item.lesson)) return t('review');
  return (item.lesson.activitiesDone ?? 0) > 0 ? t('continue') : t('start');
}

/** Xem trước một bài trước khi vào (V1-04): chặng, tên bài, danh sách bài tập kèm điểm hoặc dấu đã làm. */
export function LessonPreview({ courseId, item }: { courseId: string; item: MapLesson }) {
  const t = useTranslations('student.map');
  const { lesson } = item;
  const href = lessonHref(courseId, item);
  const activities = lesson.activities ?? [];

  return (
    <section aria-labelledby="preview-title" className="overflow-hidden rounded-[24px] border-2 border-site-lift bg-white shadow-[0_5px_0_var(--site-lift)]">
      <div className="bg-site-navy px-6 pt-4 pb-5 text-white">
        <p className="font-display text-[13px] font-semibold text-site-sky-text">
          {t('previewKicker', { module: item.moduleIndex + 1, n: item.number })}
        </p>
        <h2 id="preview-title" className="mt-1 line-clamp-2 font-display text-2xl leading-tight font-bold">
          {lesson.title}
        </h2>
        <p className="mt-1.5 text-sm text-site-sky-text">
          {isExam(lesson)
            ? t('examMinutes', { minutes: lesson.timeLimitMinutes ?? 0 })
            : t('activitiesProgress', { done: lesson.activitiesDone ?? 0, total: lesson.activitiesTotal ?? 0 })}
        </p>
      </div>
      <ul className="flex max-h-[42vh] flex-col gap-2 overflow-y-auto px-4 py-4">
        {activities.map((activity) => (
          <li
            key={activity.id}
            className={`flex min-h-12 items-center gap-3 rounded-xl px-3 py-2 ${activity.done ? 'bg-site-cyan-soft' : 'bg-site-paper-2'}`}
          >
            <span className={`grid size-8 shrink-0 place-items-center rounded-lg ${TYPE_TONE[activity.type ?? ''] ?? TYPE_TONE.CONTENT}`}>
              <ActivityTypeIcon type={activity.type ?? 'CONTENT'} size={17} />
            </span>
            <span className="min-w-0 flex-1 truncate font-display text-[15px] font-semibold text-site-ink">{activity.title}</span>
            {activity.done ? (
              <span className="flex items-center text-site-green">
                <CheckIcon size={16} />
                <span className="sr-only">{t('activityDone')}</span>
              </span>
            ) : (activity.points ?? 0) > 0 ? (
              <span className="num font-display text-[13px] font-bold whitespace-nowrap text-site-text-2">{t('points', { n: activity.points ?? 0 })}</span>
            ) : null}
          </li>
        ))}
      </ul>
      <div className="px-4 pb-5">
        {href ? (
          <Link href={href} className={`${BTN_ORANGE} w-full`}>
            {startLabel(item, t)}
            <PlayIcon size={16} />
          </Link>
        ) : (
          <p className="rounded-xl bg-site-paper-2 px-4 py-3 text-[15px] text-site-text-2">{t('examSoon')}</p>
        )}
      </div>
    </section>
  );
}
