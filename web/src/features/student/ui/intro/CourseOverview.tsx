'use client';

import { useQuery } from '@tanstack/react-query';
import { CourseLanguageSwitch } from '../CourseLanguage';
import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import { CourseIntro, type IntroAction } from '@/features/course-intro/CourseIntro';
import { currentStageIndex, introFromCourse, stageName } from '@/features/course-intro/model';
import { worldOfCourse } from '@/shared/worlds';
import { ArrowLeftIcon } from '../hub/icons';
import { FOCUS } from '../hub/styles';
import { lessonHref } from '../map/lessonLink';
import { currentLesson, flattenLessons, type CourseState } from '../map/model';
import { StudentError } from '../StudentError';
import { readIntroSeen, writeIntroSeen } from './frames';

export function courseOverviewKey(studentId: string, courseId: string) {
  return `moov:course-overview:${studentId}:${courseId}`;
}

/** Chỉ giới thiệu bắt buộc trước lần học đầu, theo học sinh và khoá trên thiết bị này. */
export function CourseWelcome({ courseId, course, studentId, destination, children }: {
  courseId: string;
  course: CourseState | undefined;
  studentId: string | undefined;
  destination: 'map' | 'lesson';
  children: ReactNode;
}) {
  const [accepted, setAccepted] = useState(false);
  if (!course || !studentId) return children;
  const key = courseOverviewKey(studentId, courseId);
  if (accepted || readIntroSeen(key) || (course.activitiesDone ?? 0) > 0 || (course.lessonsDone ?? 0) > 0) return children;
  // Bản đồ không mang phần giới thiệu (nặng hơn mỗi lần tải lại): chỉ lần đầu này mới tải từ trang giới thiệu.
  return (
    <WelcomeOverview courseId={courseId} destination={destination} fallback={children} onContinue={() => {
      writeIntroSeen(key);
      window.scrollTo({ top: 0, behavior: 'instant' });
      setAccepted(true);
    }} />
  );
}

function useCourseOverview(courseId: string) {
  return useQuery({
    queryKey: ['student', 'course-overview', courseId],
    queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}/overview`),
    // Tiến độ đổi sau mỗi bài: không dùng bản cache cũ khi mở lại trang.
    refetchOnMount: 'always',
  });
}

/** Lỗi tải giới thiệu (mạng yếu, ngoại tuyến) không được chặn bé vào học: bỏ qua lời chào lần này, lần sau sẽ chào lại. */
function WelcomeOverview({ courseId, destination, fallback, onContinue }: { courseId: string; destination: 'map' | 'lesson'; fallback: ReactNode; onContinue: () => void }) {
  const t = useTranslations('student.courseOverview');
  const course = useCourseOverview(courseId);
  if (course.data) return <CourseOverview courseId={courseId} course={course.data} destination={destination} onContinue={onContinue} />;
  if (course.isError) return fallback;
  return (
    <main className="mx-auto max-w-2xl px-4 py-8">
      <BackLink href="/" label={t('backHome')} />
      <p role="status">{t('loading')}</p>
    </main>
  );
}

export function CourseOverviewScreen({ courseId, fromParent }: { courseId: string; fromParent: boolean }) {
  const t = useTranslations('student.courseOverview');
  const course = useCourseOverview(courseId);
  if (course.data) return <CourseOverview courseId={courseId} course={course.data} fromParent={fromParent} />;
  return (
    <main className="mx-auto max-w-2xl px-4 py-8">
      <BackLink href={fromParent ? '/parent' : `/courses/${courseId}`} label={t(fromParent ? 'backParent' : 'backMap')} />
      {course.isError ? <StudentError error={course.error} onResolved={() => void course.refetch()} onRetry={() => void course.refetch()} /> : <p role="status">{t('loading')}</p>}
    </main>
  );
}

function BackLink({ href, label }: { href: string; label: string }) {
  return (
    <Link href={href} className={`inline-flex min-h-12 items-center gap-2 rounded-xl px-2 font-display font-bold text-site-ink ${FOCUS}`}>
      <ArrowLeftIcon size={20} />
      {label}
    </Link>
  );
}

function CourseOverview({ courseId, course, fromParent = false, destination, onContinue }: {
  courseId: string;
  course: CourseState;
  fromParent?: boolean;
  destination?: 'map' | 'lesson';
  onContinue?: () => void;
}) {
  const t = useTranslations('student.courseOverview');
  const tIntro = useTranslations('courseIntro');
  const locale = useLocale();
  const world = worldOfCourse(courseId, course.world);
  const data = introFromCourse(course);
  const next = currentLesson(flattenLessons(course));
  // Lần đầu (CourseWelcome): nút đi tiếp là chấp nhận lời giới thiệu. Còn lại: "Học tiếp" tới bài kế tiếp, học hết thì về bản đồ.
  const action: IntroAction = onContinue
    ? { label: t(destination === 'lesson' ? 'startLesson' : 'openMap'), onClick: onContinue }
    : next ? { label: tIntro('learner.continue'), href: lessonHref(courseId, next) } : { label: t('openMap'), href: `/courses/${courseId}` };
  return (
    <main className="min-h-dvh bg-white pb-[env(safe-area-inset-bottom)]">
      <CourseIntro
        key={currentStageIndex(course)}
        mode="learner"
        data={data}
        world={world}
        locale={locale}
        back={{ href: fromParent ? '/parent' : onContinue ? '/' : `/courses/${courseId}`, label: t(fromParent ? 'backParent' : onContinue ? 'backHome' : 'backMap') }}
        // Phụ huynh xem khoá của con thì không đổi ngôn ngữ học.
        languageBlock={!fromParent && data.languages.length >= 2 && data.language ? (
          <>
            <CourseLanguageSwitch courseId={courseId} languages={data.languages} language={data.language} />
            <p className="mt-2 text-xs text-site-muted">{tIntro('learner.languageNote')}</p>
          </>
        ) : undefined}
        learner={{ done: course.lessonsDone ?? 0, total: course.lessonsTotal ?? data.lessonsTotal, stageIndex: currentStageIndex(course), stageTitle: next ? stageName(next.module.title) : null, action, bottomAction: onContinue ? undefined : { ...action, label: tIntro('cta.keepGoing') } }}
      />
    </main>
  );
}
