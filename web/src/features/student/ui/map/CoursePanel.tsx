'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useId } from 'react';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { BookIcon } from '@/features/activities/story/icons';
import { CheckIcon } from '../hub/icons';
import { CARD, FOCUS } from '../hub/styles';
import { CapstoneCard } from './CapstoneCard';
import { lessonDone, type CourseState, type MapLesson } from './model';

/**
 * "Khoá học của em" (V1-03, góc phải): tiến độ cả khoá theo số bài và danh sách chặng. Bấm một chặng là cuộn tới nhãn
 * chặng đó trên con đường. Cây lớn dần của Figma chưa có trong api: không làm.
 */
export function CoursePanel({
  course,
  lessons,
  currentModule,
  compact = false,
  onPickModule,
  onReplayIntro,
}: {
  course: CourseState;
  lessons: MapLesson[];
  currentModule: number;
  compact?: boolean;
  /** Bản đồ máy tính: bấm chặng là đổi chặng đang xem (thay cho cuộn tới nhãn chặng). */
  onPickModule?: (index: number) => void;
  /** Nút "Xem lại truyện" (truyện mở đầu của khoá, hay của thế giới nếu khoá chưa có): không đưa thì không hiện. */
  onReplayIntro?: () => void;
}) {
  const t = useTranslations('student.map');
  const format = useFormatter();
  // Bảng này có hai bản cùng lúc (điện thoại dưới con đường, máy tính ở cột phải): id phải khác nhau.
  const titleId = useId();
  const done = course.lessonsDone ?? 0;
  const total = course.lessonsTotal ?? 0;

  // Điện thoại (Figma V3-08 không có bảng này): chỉ giữ hạn học, chặng đã có nhãn ngay trên con đường.
  if (compact) {
    return course.accessEnd ? (
      <p className={`num mx-auto w-fit px-4 py-2 text-center text-sm font-semibold text-site-text-2 ${CARD}`}>
        {t('until', { date: format.dateTime(new Date(course.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) })}
      </p>
    ) : null;
  }

  return (
    <section aria-labelledby={titleId} className={`px-5 py-5 ${CARD}`}>
      <p className="font-display text-[13px] font-semibold text-site-muted">{t('yourCourse')}</p>
      <h2 id={titleId} className="mt-0.5 font-display text-2xl leading-tight font-bold text-site-ink">
        {course.title}
      </h2>
      {course.description ? <p className="mt-1.5 text-[15px] text-site-text-2">{course.description}</p> : null}
      <div className="mt-3 flex items-center gap-3">
        <ProgressBar done={done} total={total} label={t('courseProgress')} trackClass="h-3 flex-1 bg-site-lift" fillClass="bg-site-cyan-edge" />
        <span className="num font-display text-[15px] font-bold text-site-ink">
          {done}/{total}
        </span>
      </div>
      <ul className="mt-4 flex flex-col gap-2">
        {(course.modules ?? []).map((module, index) => {
          const items = lessons.filter((item) => item.moduleIndex === index);
          const finished = items.filter((item) => lessonDone(item.lesson)).length;
          const complete = items.length > 0 && finished === items.length;
          const current = index === currentModule;
          const row = `flex min-h-12 w-full items-center gap-3 rounded-xl border-2 px-3 py-2 text-left ${current ? 'border-site-orange bg-site-orange-soft' : 'border-transparent bg-site-paper-2'} ${FOCUS}`;
          const body = (
            <>
              <span
                className={`grid size-7 shrink-0 place-items-center rounded-lg font-display text-sm font-bold ${
                  complete ? 'bg-site-green text-white' : current ? 'bg-site-orange text-site-night' : 'bg-site-lift text-site-text-2'
                }`}
              >
                {complete ? <CheckIcon size={14} /> : index + 1}
              </span>
              <span className="min-w-0 flex-1 truncate font-display text-[15px] font-semibold text-site-ink">{t('module', { n: index + 1, title: module.title ?? '' })}</span>
              <span className="num font-display text-[13px] font-bold text-site-text-2">
                {finished}/{items.length}
              </span>
            </>
          );
          return (
            <li key={module.id}>
              {onPickModule ? (
                <button type="button" onClick={() => onPickModule(index)} aria-current={current ? 'step' : undefined} className={row}>
                  {body}
                </button>
              ) : (
                <a href={`#module-${module.id}`} aria-current={current ? 'step' : undefined} className={row}>
                  {body}
                </a>
              )}
            </li>
          );
        })}
      </ul>
      {onReplayIntro ? (
        <button
          type="button"
          onClick={onReplayIntro}
          className={`mt-4 inline-flex min-h-12 w-full touch-manipulation items-center justify-center gap-2 rounded-xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink ${FOCUS}`}
        >
          <BookIcon size={18} />
          {t('replayStory')}
        </button>
      ) : null}
      {course.courseId ? <CapstoneCard courseId={course.courseId} /> : null}
      {course.accessEnd ? (
        <p className="num mt-4 text-sm text-site-muted">{t('until', { date: format.dateTime(new Date(course.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) })}</p>
      ) : null}
    </section>
  );
}
