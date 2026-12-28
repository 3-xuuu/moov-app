'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { lessonPath } from '../map/model';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import type { ReactNode } from 'react';
import { planetImage, worldMapImg, worldOfCourse, type WorldInfo } from '@/shared/worlds';
import { ArrowRightIcon, MapIcon, Slashes } from './icons';
import { preparingCourses, type Enrollment, type StudentHomeData } from './queries';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT } from './styles';

/**
 * Thẻ lớn nhất của trang chủ, trả lời "Hôm nay học tiếp gì?" (V1-01, V3-07): bài đầu tiên còn bài tập chưa làm trong khoá
 * em học gần nhất còn hạn (`resume` của api). Không có gì để học tiếp thì thẻ nói lý do và dẫn tới việc nên làm.
 */
export function ResumeHero({ home, enrollments }: { home: StudentHomeData; enrollments: Enrollment[] }) {
  const t = useTranslations('student.hub');
  const tw = useTranslations('student.worlds');
  const resume = home.resume;
  const courses = home.courses ?? [];

  if (!resume?.courseId || !resume.lessonId) {
    // Khoá đã kích hoạt còn hạn mà chưa có bài thì "sắp mở" đứng trước "hết hạn": không bảo em mua mã mới khi vẫn còn khoá.
    const preparingActive = preparingCourses(home, enrollments).some((item) => !item.expired);
    const allExpired = courses.every((c) => c.course?.expired);
    const state =
      enrollments.length === 0 ? 'none' : courses.length === 0 || (allExpired && preparingActive) ? 'preparing' : allExpired ? 'expired' : 'done';
    return (
      <HeroFrame planet={enrollments.length === 0 ? '/site/planet-sky.webp' : undefined}>
        <div className="pr-[30%] lg:pr-[42%]">
        <h2 className="max-w-[28rem] font-display text-[28px] leading-[1.15] font-bold tracking-[-0.01em] lg:text-[40px]">{t(`empty.${state}.title`)}</h2>
        <p className="mt-3 max-w-[30rem] text-base text-site-sky-text lg:text-lg">{t(`empty.${state}.text`)}</p>
        </div>
        <div className="mt-7">
          <Link href="/activate" className={BTN_ORANGE}>
            {t('enterCode')}
            <ArrowRightIcon size={20} stroke={2.5} />
          </Link>
        </div>
      </HeroFrame>
    );
  }

  const world = worldOfCourse(resume.courseId, resume.world);
  const exam = resume.lessonKind === 'EXAM';
  const done = resume.courseLessonsDone ?? 0;
  const total = resume.courseLessonsTotal ?? 0;
  const lessonHref = lessonPath(resume.courseId ?? '', resume.lessonId ?? '', exam);

  return (
    <HeroFrame world={world} planet={planetImage(world)}>
      <div className="pr-[33%] lg:pr-[42%]">
      <p className="flex items-center gap-2 font-display text-[15px] font-semibold text-site-sky-text lg:text-lg">
        <Slashes className="shrink-0 text-site-cyan" />
        <span className="truncate">
          {resume.courseTitle}
          <span className="hidden sm:inline"> · {tw(world.slug)}</span>
        </span>
      </p>
      <h2 className="mt-3 line-clamp-3 max-w-[30rem] lg:line-clamp-2 font-display text-[30px] leading-[1.12] font-bold tracking-[-0.01em] break-words lg:text-[48px]">
        {resume.lessonTitle}
      </h2>
      <p className="mt-2.5 text-[15px] text-site-sky-text lg:text-lg">
        {[resume.moduleTitle, exam ? t('examMinutes', { minutes: resume.timeLimitMinutes ?? 0 }) : t('activities', { count: resume.lessonActivitiesTotal ?? 0 })]
          .filter(Boolean)
          .join(' · ')}
      </p>
      </div>
      <div className="mt-6 flex max-w-[22rem] items-center gap-3.5">
        <ProgressBar done={done} total={total} label={t('courseProgress')} trackClass="h-3 flex-1 bg-white/20" fillClass="bg-site-cyan" />
        <span className="num font-display text-[15px] font-bold whitespace-nowrap">{t('lessonsCount', { done, total })}</span>
      </div>
      <div className="mt-7 flex flex-wrap gap-4">
        <Link href={lessonHref} className={`${BTN_ORANGE} max-sm:w-full`}>
          {exam ? t('openExam') : t('continue')}
          <ArrowRightIcon size={20} stroke={2.5} />
        </Link>
        <Link href={`/courses/${resume.courseId}`} className={`${BTN_OUTLINE_LIGHT} max-sm:hidden`}>
          <MapIcon size={20} />
          {t('viewMap')}
        </Link>
      </div>
    </HeroFrame>
  );
}

/** Nền navy phẳng có dải cyan xiên (hai vạch của chữ M) và hành tinh của thế giới bên phải, như frame V1-01. */
function HeroFrame({ planet, world, children }: { planet?: string; world?: WorldInfo; children: ReactNode }) {
  return (
    <section className="relative isolate overflow-hidden rounded-[calc(28px*var(--tenant-radius-scale,1))] bg-site-navy px-6 pt-7 pb-8 text-white lg:min-h-[340px] lg:px-10 lg:pt-11 lg:pb-12">
      {world && (
        <>
          <img {...worldMapImg(world)} sizes="900px" alt="" className="absolute inset-0 -z-20 size-full object-cover" />
          <div aria-hidden="true" className="absolute inset-0 -z-10 bg-[linear-gradient(110deg,rgba(5,23,55,0.96)_0%,rgba(5,23,55,0.88)_55%,rgba(5,23,55,0.24)_100%)]" />
        </>
      )}
      {planet ? (
        <img
          src={planet}
          alt=""
          width={320}
          height={320}
          className="pointer-events-none absolute -top-2 -right-6 -z-10 w-[40%] max-w-[340px] sm:w-[36%] lg:top-auto lg:right-[3%] lg:bottom-1/2 lg:w-[36%] lg:translate-y-1/2"
        />
      ) : null}
      <div className="relative">{children}</div>
    </section>
  );
}
