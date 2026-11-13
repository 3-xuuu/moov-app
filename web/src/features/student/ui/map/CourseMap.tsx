'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { ProgressBar } from '../ProgressBar';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { planetImage, worldMapImg, worldOfCourse, type WorldInfo } from '@/shared/worlds';
import { StatChips } from '../hub/HubTopBar';
import { ArrowLeftIcon, HomeIcon, PlayIcon, Slashes } from '../hub/icons';
import { CARD, FOCUS } from '../hub/styles';
import { StudentError } from '../StudentError';
import { useStudentMe } from '../useStudentMe';
import { CoursePanel } from './CoursePanel';
import { LessonPath } from './LessonPath';
import { lessonHref, LessonPreview, startLabel } from './LessonPreview';
import { currentLesson, flattenLessons, type CourseState, type MapLesson } from './model';

/**
 * Bản đồ khoá học (Figma V1-03, V1-04 máy tính; V3-08 điện thoại), trả lời "Mình đang ở đâu trong khoá?": ảnh bản đồ của
 * thế giới làm nền, con đường các bài với bài đang học nổi bật. Máy tính: cột phải là "Khoá học của em" và xem trước bài
 * đang chọn. Điện thoại: thẻ dưới đáy là bài đang chọn với nút vào bài. API này qua cổng "máy đang học" (như trước), nên
 * lỗi máy khác đang học hay khoá hết hạn đi qua `StudentError`.
 */
export function CourseMap({ courseId }: { courseId: string }) {
  const t = useTranslations('student.map');
  const me = useStudentMe();
  const course = useQuery({
    queryKey: ['student', 'course', courseId],
    queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}`),
    enabled: me.data != null,
  });

  if (me.isPending || (me.data && course.isPending)) return <PlainFrame><p className="text-site-muted">…</p></PlainFrame>;
  if (!me.data) {
    return (
      <PlainFrame>
        <Link href="/" className={`font-display font-bold text-site-navy underline ${FOCUS}`}>
          {t('signIn')}
        </Link>
      </PlainFrame>
    );
  }
  if (course.isError) {
    return (
      <PlainFrame>
        <StudentError error={course.error} onResolved={() => void course.refetch()} />
      </PlainFrame>
    );
  }
  if (!course.data) return null;
  return <MapView courseId={courseId} course={course.data} />;
}

function MapView({ courseId, course }: { courseId: string; course: CourseState }) {
  const world = worldOfCourse(course.courseId ?? courseId, course.world);
  const lessons = flattenLessons(course);
  const current = currentLesson(lessons);
  const [picked, setPicked] = useState<string | null>(null);
  const selected = lessons.find((item) => item.lesson.id === picked) ?? current ?? lessons[0] ?? null;

  return (
    <div className="relative isolate min-h-dvh">
      <img {...worldMapImg(world)} alt="" className="fixed inset-0 -z-10 h-full w-full object-cover" />
      <MapTopBar course={course} world={world} current={current} />
      <div className="mx-auto w-full max-w-[1440px] px-4 pb-44 sm:px-7 lg:grid lg:grid-cols-[minmax(0,1fr)_400px] lg:gap-8 lg:pb-12">
        <div>
          <LessonPath lessons={lessons} currentId={current?.lesson.id ?? null} selectedId={selected?.lesson.id ?? null} onSelect={setPicked} />
          {/* Điện thoại: chặng, mô tả và hạn học nằm dưới con đường (máy tính có ở cột phải). */}
          <div className="lg:hidden">
            <CoursePanel course={course} lessons={lessons} currentModule={current?.moduleIndex ?? -1} compact />
          </div>
        </div>
        <aside className="hidden lg:block">
          <div className="sticky top-28 flex flex-col gap-5 py-10">
            {selected ? <LessonPreview courseId={courseId} item={selected} /> : null}
            <CoursePanel course={course} lessons={lessons} currentModule={current?.moduleIndex ?? -1} />
          </div>
        </aside>
      </div>
      {selected ? <MobileLessonBar courseId={courseId} item={selected} world={world} current={selected === current} /> : null}
    </div>
  );
}

/**
 * Thanh trên của bản đồ. Máy tính (V1-03): nút "Thế giới" về trang chủ, bảng tên thế giới ở giữa, chuỗi ngày và XP bên
 * phải. Điện thoại (V3-08): thẻ trắng có nút quay lại, tên khoá và tiến độ.
 */
function MapTopBar({ course, world, current }: { course: CourseState; world: WorldInfo; current: MapLesson | null }) {
  const t = useTranslations('student.map');
  const tw = useTranslations('student.worlds');
  const done = course.lessonsDone ?? 0;
  const total = course.lessonsTotal ?? 0;
  return (
    <header className="sticky top-0 z-20 px-3 pt-[max(env(safe-area-inset-top),0.75rem)] sm:px-7 lg:pt-4">
      <div className="mx-auto hidden max-w-[1440px] items-start justify-between gap-4 lg:flex">
        <Link href="/" className={`flex h-14 items-center gap-2.5 pr-5 pl-2 font-display text-base font-bold text-site-ink ${CARD} ${FOCUS}`}>
          <span className="grid size-10 place-items-center rounded-xl bg-site-navy text-white">
            <HomeIcon size={20} />
          </span>
          {t('worlds')}
        </Link>
        <div className="flex min-w-0 items-center gap-3 rounded-[20px] bg-site-navy px-6 py-3 text-white shadow-[0_5px_0_var(--site-navy-deep)]">
          <Slashes className="shrink-0 text-site-cyan" />
          <div className="min-w-0">
            <p className="font-display text-[26px] leading-tight font-bold">{tw(world.slug)}</p>
            <h1 className="truncate font-display text-[15px] font-semibold text-site-sky-text">
              {course.title}
              {current ? <span className="font-normal"> · {t('module', { n: current.moduleIndex + 1, title: current.module.title ?? '' })}</span> : null}
            </h1>
          </div>
        </div>
        <div className="flex items-center gap-2 rounded-2xl bg-white/85 p-1.5">
          <StatChips />
        </div>
      </div>
      <div className={`flex items-center gap-3 px-3 py-3 lg:hidden ${CARD}`}>
        <Link href="/" aria-label={t('back')} className={`grid size-11 shrink-0 place-items-center rounded-xl bg-site-paper-2 text-site-ink ${FOCUS}`}>
          <ArrowLeftIcon size={22} />
        </Link>
        <div className="min-w-0 flex-1">
          <h1 className="truncate font-display text-base font-bold text-site-ink">{course.title}</h1>
          <ProgressBar done={done} total={total} label={t('courseProgress')} trackClass="mt-1.5 h-2.5 bg-site-lift" fillClass="bg-site-cyan-edge" />
        </div>
        <span className="num font-display text-[15px] font-bold text-site-ink">
          {done}/{total}
        </span>
      </div>
    </header>
  );
}

/** Thẻ đáy trên điện thoại (V3-08): bài đang chọn, tiến độ bài, nút vào bài. */
function MobileLessonBar({ courseId, item, world, current }: { courseId: string; item: MapLesson; world: WorldInfo; current: boolean }) {
  const t = useTranslations('student.map');
  const href = lessonHref(courseId, item);
  return (
    <div className="fixed inset-x-0 bottom-0 z-20 px-3 pb-[max(env(safe-area-inset-bottom),0.75rem)] lg:hidden">
      <section aria-label={t('selectedLesson')} className={`mx-auto flex max-w-xl items-center gap-3 px-3 py-3 ${CARD}`}>
        <img src={planetImage(world)} alt="" width={56} height={56} className="hidden size-14 shrink-0 min-[400px]:block" />
        <div className="min-w-0 flex-1">
          <p className="truncate font-display text-[13px] font-semibold text-site-orange-edge">
            {current ? t('learningNow') : t('lessonNumber', { n: item.number })} ·{' '}
            {t('activitiesProgress', { done: item.lesson.activitiesDone ?? 0, total: item.lesson.activitiesTotal ?? 0 })}
          </p>
          <p className="line-clamp-2 font-display text-base leading-snug font-bold text-site-ink">{item.lesson.title}</p>
        </div>
        {href ? (
          <Link
            href={href}
            className={`inline-flex h-12 shrink-0 touch-manipulation items-center gap-1.5 rounded-2xl bg-site-orange px-3.5 font-display text-[15px] font-bold text-site-night shadow-[0_4px_0_var(--site-orange-edge)] active:translate-y-0.5 active:shadow-[0_2px_0_var(--site-orange-edge)] ${FOCUS}`}
          >
            {startLabel(item, t)}
            <PlayIcon size={14} />
          </Link>
        ) : (
          <span className="max-w-[7rem] text-right text-[13px] text-site-muted">{t('examSoon')}</span>
        )}
      </section>
    </div>
  );
}

/** Khung khi chưa có bản đồ để vẽ (đang tải, chưa đăng nhập, lỗi): thanh gọn về trang chủ trên nền sáng. */
function PlainFrame({ children }: { children: React.ReactNode }) {
  const t = useTranslations('student.map');
  return (
    <div className="mx-auto flex min-h-dvh max-w-xl flex-col gap-5 px-4 pt-[max(env(safe-area-inset-top),1rem)]">
      <Link href="/" className={`inline-flex min-h-11 items-center gap-2 self-start font-display font-bold text-site-ink ${FOCUS}`}>
        <ArrowLeftIcon size={20} />
        {t('back')}
      </Link>
      <div className={`p-5 ${CARD}`}>{children}</div>
    </div>
  );
}
