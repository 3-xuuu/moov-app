'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { planetImage, worldMapImg, worldOfCourse } from '@/shared/worlds';
import { useNow } from '@/shared/useNow';
import { daysLeft, preparingCourses, type Enrollment, type StudentHomeData } from './queries';
import { CARD, FOCUS, H2 } from './styles';

/**
 * "Thế giới của em" (V1-01, V3-07): mỗi khoá đã kích hoạt ở trung tâm này là một thế giới. Máy tính lưới 3 cột, tablet 2 cột (từ 640 px: hàng vuốt ngang làm thẻ thứ 3 bị cắt mép, 15/12), điện thoại cuộn ngang. Khoá hết hạn vẫn hiện (cuối danh sách, api đã xếp) để em biết mà nhập mã gia hạn.
 */
export function WorldCards({ home, enrollments, centerName }: { home: StudentHomeData; enrollments: Enrollment[]; centerName: string }) {
  const t = useTranslations('student.hub');
  const courses = home.courses ?? [];
  const preparing = preparingCourses(home, enrollments);
  if (courses.length + preparing.length === 0) return null;

  return (
    <section aria-labelledby="worlds-title" className="mt-7 lg:mt-9">
      <div className="mb-3.5 flex items-baseline justify-between gap-3 lg:justify-start">
        <h2 id="worlds-title" className={H2}>
          {t('worldsTitle')}
        </h2>
        <p className="hidden text-[15px] text-site-muted lg:block">{t('worldsCount', { count: courses.length + preparing.length, center: centerName })}</p>
        <Link href="/activate" className={`rounded-lg font-display text-[15px] font-bold text-site-navy lg:hidden ${FOCUS}`}>
          {t('newCode')}
        </Link>
      </div>
      <ul className="-mx-4 flex snap-x snap-mandatory gap-3.5 overflow-x-auto px-4 pt-1 pb-3 sm:mx-0 sm:grid sm:grid-cols-2 sm:gap-4 sm:overflow-visible sm:px-0 lg:grid-cols-3 lg:gap-5">
        {courses.map((item) =>
          item.course?.courseId ? (
            <li key={item.course.courseId} className="w-[68%] max-w-[17rem] shrink-0 snap-start sm:w-auto sm:max-w-none">
              <WorldCard course={item.course} current={item.course.courseId === home.resume?.courseId} />
            </li>
          ) : null,
        )}
        {preparing.map((item) => (
          <li key={item.courseId} className="w-[68%] max-w-[17rem] shrink-0 snap-start sm:w-auto sm:max-w-none">
            <PreparingCard enrollment={item} />
          </li>
        ))}
      </ul>
    </section>
  );
}

type Course = NonNullable<NonNullable<StudentHomeData['courses']>[number]['course']>;

function WorldCard({ course, current }: { course: Course; current: boolean }) {
  const t = useTranslations('student.hub');
  const tw = useTranslations('student.worlds');
  const format = useFormatter();
  const now = useNow();
  const world = worldOfCourse(course.courseId ?? '', course.world);
  const done = course.lessonsDone ?? 0;
  const total = course.lessonsTotal ?? 0;
  const left = daysLeft(course.accessEnd, now);
  const started = (course.activitiesDone ?? 0) > 0;

  let status: string;
  if (course.expired) status = course.accessEnd ? t('expiredOn', { date: format.dateTime(new Date(course.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) }) : t('expired');
  else if (!started) status = t('notStarted');
  else status = left === null ? '' : t('daysLeft', { count: left });

  return (
    <Link
      href={`/courses/${course.courseId}`}
      className={`group flex h-full flex-col overflow-hidden transition-transform duration-150 hover:-translate-y-0.5 motion-reduce:transition-none ${CARD} ${
        current ? 'border-site-cyan shadow-[0_4px_0_var(--site-cyan)]' : ''
      } ${FOCUS}`}
    >
      <div className={`relative grid overflow-hidden aspect-[16/11] place-items-center ${course.expired ? 'bg-site-paper-2' : 'bg-site-cyan-soft'}`}>
        <img {...worldMapImg(world)} sizes="320px" alt="" loading="lazy" className="absolute inset-0 size-full object-cover opacity-60 blur-sm" />
        {current || course.expired ? (
          <span
            className={`absolute top-3 left-3 z-10 rounded-lg px-2.5 py-1 font-display text-[13px] font-bold ${course.expired ? 'bg-site-text-2 text-white' : 'bg-site-navy text-white'}`}
          >
            {course.expired ? t('expiredPill') : t('learningPill')}
          </span>
        ) : null}
        <img
          src={planetImage(world)}
          alt=""
          width={200}
          height={200}
          className={`relative w-[62%] max-w-[200px] transition-transform duration-200 group-hover:scale-[1.03] motion-reduce:transition-none ${course.expired ? 'opacity-60 grayscale' : ''}`}
        />
      </div>
      <div className="flex flex-1 flex-col px-4 pt-3.5 pb-4 lg:px-5">
        <h3 className="line-clamp-2 font-display text-base font-bold text-site-ink lg:text-lg">{course.title}</h3>
        <p className="mt-0.5 text-sm text-site-muted">{t('worldName', { world: tw(world.slug) })}</p>
        <div className="mt-auto pt-3">
          <ProgressBar done={done} total={total} label={t('courseProgressOf', { course: course.title ?? '' })} trackClass="h-2.5 bg-site-lift" fillClass="bg-site-cyan-edge" />
          <p className="mt-2 flex justify-between gap-2 font-display text-[13px] font-semibold text-site-text-2">
            <span className="num">{t('lessonsCount', { done, total })}</span>
            <span>{status}</span>
          </p>
        </div>
      </div>
    </Link>
  );
}

/** Khoá đã kích hoạt mà thầy cô chưa xuất bản bài: chưa mở được, chỉ báo đang chuẩn bị. */
function PreparingCard({ enrollment }: { enrollment: Enrollment }) {
  const t = useTranslations('student.hub');
  const world = worldOfCourse(enrollment.courseId ?? '', null);
  return (
    <div className={`flex h-full flex-col overflow-hidden ${CARD}`}>
      <div className="relative grid overflow-hidden aspect-[16/11] place-items-center bg-site-paper-2">
        <img {...worldMapImg(world)} sizes="320px" alt="" loading="lazy" className="absolute inset-0 size-full object-cover opacity-60 blur-sm" />
        <span className="absolute top-3 left-3 z-10 rounded-lg bg-site-text-2 px-2.5 py-1 font-display text-[13px] font-bold text-white">
          {enrollment.expired ? t('expiredPill') : t('preparingPill')}
        </span>
        <img src={planetImage(world)} alt="" width={200} height={200} className="relative w-[62%] max-w-[200px] opacity-60" />
      </div>
      <div className="flex flex-1 flex-col px-4 pt-3.5 pb-4 lg:px-5">
        <h3 className="line-clamp-2 font-display text-base font-bold text-site-ink lg:text-lg">{enrollment.courseTitle}</h3>
        <p className="mt-0.5 text-sm text-site-muted">{t('preparingText')}</p>
      </div>
    </div>
  );
}
