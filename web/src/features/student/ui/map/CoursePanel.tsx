'use client';

/* eslint-disable @next/next/no-img-element -- hành tinh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import { useId, type CSSProperties } from 'react';
import { BookIcon } from '@/features/activities/story/icons';
import { planetImage, WORLD_MAP_THEME, worldOfCourse } from '@/shared/worlds';
import { CheckIcon, PlayIcon, StarIcon, TrophyIcon } from '../hub/icons';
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
  const format = useFormatter();
  // Bảng này có hai bản cùng lúc (điện thoại dưới con đường, máy tính ở cột phải): id phải khác nhau.
  const titleId = useId();
  const done = course.lessonsDone ?? 0;
  const total = course.lessonsTotal ?? 0;
  const remaining = Math.max(0, total - done);
  const percent = total > 0 ? Math.round((done / total) * 100) : 0;
  const world = worldOfCourse(course.courseId ?? '', course.world);
  const theme = WORLD_MAP_THEME[world.slug];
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
      <div className="relative overflow-hidden px-5 pt-5 pb-4 sm:px-6" style={{ backgroundColor: theme.bg }}>
        <span aria-hidden="true" className="absolute -top-10 -left-8 size-28 rounded-full bg-white/45" />
        <span aria-hidden="true" className="absolute right-24 -bottom-10 size-24 rounded-full bg-white/35" />
        <img
          src={planetImage(world)}
          alt=""
          width={190}
          height={190}
          className="site-float pointer-events-none absolute -right-3 -bottom-5 size-28 object-contain drop-shadow-[0_10px_14px_rgba(15,23,42,0.18)] sm:size-32"
        />
        <div className="relative max-w-[calc(100%-6.5rem)]">
          <p className="inline-flex items-center gap-1.5 rounded-full bg-white/85 px-3 py-1 font-display text-xs font-extrabold tracking-[0.08em] text-site-ink uppercase">
            <StarIcon size={14} className="text-site-orange-edge" />
            {t('panelKicker')}
          </p>
          <h2 id={titleId} className="mt-2 font-display text-[24px] leading-[1.15] font-extrabold text-site-ink sm:text-[26px]">
            {course.title}
          </h2>
          {course.description ? <p className="mt-1.5 line-clamp-3 text-[14px] leading-[1.55] text-site-text-2 sm:text-[15px]">{course.description}</p> : null}
        </div>
        <div className="relative mt-4 rounded-2xl bg-white/90 p-3 shadow-[0_3px_0_rgba(15,23,42,0.08)]">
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
                    <span className="font-display text-xs font-extrabold tracking-[0.04em] text-site-text-2 uppercase">{t('trailChapter', { n: index + 1 })}</span>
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
