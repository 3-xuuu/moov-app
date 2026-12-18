'use client';

/* eslint-disable @next/next/no-img-element -- hành tinh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useId, type CSSProperties } from 'react';
import { BookIcon } from '@/features/activities/story/icons';
import { planetImage, WORLD_MAP_THEME, worldOfCourse } from '@/shared/worlds';
import { CheckIcon, PlayIcon, TrophyIcon } from '../hub/icons';
import { CARD, FOCUS } from '../hub/styles';
import { CapstoneCard } from './CapstoneCard';
import { lessonDone, type CourseState, type MapLesson } from './model';

/**
 * "Khoá học của em" (V1-03, góc phải): tiến độ cả khoá theo số bài và danh sách chặng. Bấm một chặng là cuộn tới nhãn
 * chặng đó trên con đường. Máy tính: bấm chặng là đổi chặng đang xem.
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
  const tOverview = useTranslations('student.courseOverview');
  const format = useFormatter();
  // Bảng này có hai bản cùng lúc (điện thoại dưới con đường, máy tính ở cột phải): id phải khác nhau.
  const titleId = useId();
  const done = course.lessonsDone ?? 0;
  const total = course.lessonsTotal ?? 0;
  const remaining = Math.max(0, total - done);
  const percent = total > 0 ? Math.round((done / total) * 100) : 0;
  const world = worldOfCourse(course.courseId ?? '', course.world);
  const theme = WORLD_MAP_THEME[world.slug];
  // Cùng chữ với trang giới thiệu khoá (CourseOverview): hai nơi nói về cùng một khoá thì dùng cùng một cách nói.
  const meta = [
    course.ageMin && course.ageMax ? tOverview('ages', { min: course.ageMin, max: course.ageMax }) : null,
    (course.modulesTotal ?? course.modules?.length ?? 0) > 0 ? tOverview('modules', { n: course.modulesTotal ?? course.modules?.length ?? 0 }) : null,
    total > 0 ? tOverview('lessons', { n: total }) : null,
    course.durationWeeks ? tOverview('weeks', { n: course.durationWeeks }) : null,
  ].filter((item): item is string => Boolean(item));
  const themeVars = { '--map-main': theme.main, '--map-edge': theme.edge, '--map-soft': theme.soft, '--map-bg': theme.bg } as CSSProperties;

  // Điện thoại (Figma V3-08 không có bảng này): chỉ giữ hạn học, chặng đã có nhãn ngay trên con đường.
  if (compact) {
    return course.accessEnd ? (
      <p className={`num mx-auto w-fit px-4 py-2 text-center text-sm font-semibold text-site-text-2 ${CARD}`}>
        {t('until', { date: format.dateTime(new Date(course.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) })}
      </p>
    ) : null;
  }

  return (
    <section
      aria-labelledby={titleId}
      style={themeVars}
      className="overflow-hidden rounded-[28px] border-2 border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]"
    >
      <div className="px-5 pt-5 pb-4 sm:px-6" style={{ backgroundColor: theme.bg }}>
        <div className="flex items-start gap-3">
          <div className="min-w-0 flex-1">
            <h2 id={titleId} className="font-display text-[24px] leading-[1.15] font-extrabold text-site-ink sm:text-[26px]">
              {course.title}
            </h2>
            {meta.length > 0 ? (
              <ul className="mt-2.5 flex flex-wrap gap-1.5">
                {meta.map((item) => (
                  <li key={item} className="rounded-full bg-white/85 px-3 py-1 font-display text-xs font-extrabold text-site-ink">
                    {item}
                  </li>
                ))}
              </ul>
            ) : null}
          </div>
          <img src={planetImage(world)} alt="" width={190} height={190} className="site-float pointer-events-none size-20 shrink-0 object-contain sm:size-24" />
        </div>
        {course.courseId ? (
          <Link href={`/courses/${course.courseId}/overview`} className={`mt-3 inline-flex min-h-11 items-center gap-1.5 rounded-xl bg-white/85 px-3.5 font-display text-sm font-extrabold text-site-ink ${FOCUS}`}>
            {t('panelAbout')}
            <span aria-hidden="true">→</span>
          </Link>
        ) : null}
        <div className="mt-4 rounded-2xl bg-white/90 p-3">
          <div className="flex items-center justify-between gap-3">
            <span className="flex items-center gap-1.5 font-display text-sm font-extrabold text-site-ink">
              <TrophyIcon size={18} className="text-site-orange-edge" />
              {t('panelPercent', { percent })}
            </span>
            <span className="num rounded-full bg-site-paper-2 px-2.5 py-1 font-display text-xs font-extrabold text-site-ink">
              {done}/{total}
            </span>
          </div>
          <div
            role="progressbar"
            aria-label={t('courseProgress')}
            aria-valuemin={0}
            aria-valuemax={total}
            aria-valuenow={done}
            className="mt-2 h-4 overflow-hidden rounded-full bg-site-lift p-0.5"
          >
            <div className="h-full rounded-full transition-[width] duration-500 motion-reduce:transition-none" style={{ width: `${percent}%`, backgroundColor: theme.main }} />
          </div>
          <p className="mt-2 flex items-center gap-1.5 text-[13px] font-semibold text-site-text-2">
            {remaining > 0 ? t('panelRemaining', { n: remaining }) : t('panelAllDone')}
          </p>
        </div>
      </div>

      <div className="flex flex-col gap-2.5 px-4 pt-4 pb-4 sm:px-5">
        <p className="px-1 font-display text-sm font-extrabold text-site-text-2">{t('panelLead')}</p>
        <ul className="flex flex-col gap-2.5">
          {(course.modules ?? []).map((module, index) => {
            const items = lessons.filter((item) => item.moduleIndex === index);
            const finished = items.filter((item) => lessonDone(item.lesson)).length;
            const complete = items.length > 0 && finished === items.length;
            const current = index === currentModule;
            // Tên chặng trong một số khoá đã có sẵn "Chặng 1: ...": bỏ tiền tố để không lặp "Chặng 1 · Chặng 1: ...".
            const cleanTitle = (module.title ?? '').replace(/^\s*Chặng\s*\d+\s*[:·-]\s*/i, '');
            const pct = items.length > 0 ? Math.round((finished / items.length) * 100) : 0;
            const row = `group flex min-h-[72px] w-full items-center gap-3 rounded-[20px] border-2 px-3 py-3 text-left transition-transform duration-150 active:scale-[0.99] ${
              current
                ? 'border-site-orange bg-site-orange-soft shadow-[0_4px_0_var(--site-orange-edge)]'
                : complete
                  ? 'border-site-green bg-[color-mix(in_srgb,var(--site-green)_12%,white)]'
                  : 'border-site-lift bg-site-paper-2 hover:border-[var(--map-main)] hover:bg-white'
            } ${FOCUS}`;
            const body = (
              <>
                <span
                  aria-hidden="true"
                  className={`grid size-12 shrink-0 place-items-center rounded-2xl font-display text-xl font-extrabold shadow-[inset_0_-3px_0_rgba(15,23,42,0.12)] ${
                    complete
                      ? 'bg-site-green text-white'
                      : current
                        ? 'bg-site-orange text-site-night'
                        : 'bg-white text-site-ink ring-2 ring-site-lift'
                  }`}
                >
                  {complete ? <CheckIcon size={24} /> : index + 1}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="flex flex-wrap items-center gap-1.5">
                    <span className="font-display text-xs font-extrabold text-site-text-2">{t('trailChapter', { n: index + 1 })}</span>
                    {current ? (
                      <span className="rounded-full bg-site-orange px-2 py-0.5 font-display text-[11px] font-extrabold text-site-night">{t('panelCurrent')}</span>
                    ) : complete ? (
                      <span className="rounded-full bg-site-green px-2 py-0.5 font-display text-[11px] font-extrabold text-white">{t('panelDone')}</span>
                    ) : null}
                  </span>
                  <span className="mt-0.5 block font-display text-[15px] leading-snug font-extrabold text-site-ink">{cleanTitle || t('trailChapter', { n: index + 1 })}</span>
                  <span className="mt-1.5 flex items-center gap-2">
                    <span aria-hidden="true" className="h-2 min-w-0 flex-1 overflow-hidden rounded-full bg-white/80">
                      <span className="block h-full rounded-full" style={{ width: `${pct}%`, backgroundColor: complete ? 'var(--site-green, #2e7d32)' : current ? '#f97316' : theme.main }} />
                    </span>
                    <span className="num shrink-0 font-display text-xs font-extrabold text-site-text-2">{finished}/{items.length}</span>
                  </span>
                </span>
                <span aria-hidden="true" className="grid size-8 shrink-0 place-items-center rounded-full bg-white/80 text-site-ink group-hover:bg-white">
                  <PlayIcon size={13} />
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
            className={`mt-1 inline-flex min-h-12 w-full touch-manipulation items-center justify-center gap-2 rounded-2xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-extrabold text-site-ink shadow-[0_3px_0_var(--site-lift)] active:translate-y-px ${FOCUS}`}
          >
            <BookIcon size={18} />
            {t('replayStory')}
          </button>
        ) : null}
        {course.courseId ? <CapstoneCard courseId={course.courseId} /> : null}
        {course.accessEnd ? (
          <p className="num mt-1 rounded-xl bg-site-paper-2 px-3 py-2 text-center text-sm font-semibold text-site-text-2">
            {t('until', { date: format.dateTime(new Date(course.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) })}
          </p>
        ) : null}
      </div>
    </section>
  );
}
