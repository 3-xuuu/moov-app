'use client';

/* eslint-disable @next/next/no-img-element -- ảnh hành tinh tĩnh trong public/site */
import { useQuery } from '@tanstack/react-query';
import { CourseLanguageSwitch } from '../CourseLanguage';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import { planetImage, WORLD_MAP_THEME, worldOfCourse } from '@/shared/worlds';
import { ActivityTypeIcon, ArrowLeftIcon, ArrowRightIcon } from '../hub/icons';
import { BTN_ORANGE, CARD, FOCUS } from '../hub/styles';
import { flattenLessons, isExam, type CourseState } from '../map/model';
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
  return (
    <CourseOverview courseId={courseId} course={course} destination={destination} onContinue={() => {
      writeIntroSeen(key);
      window.scrollTo({ top: 0, behavior: 'instant' });
      setAccepted(true);
    }} />
  );
}

export function CourseOverviewScreen({ courseId, fromParent }: { courseId: string; fromParent: boolean }) {
  const t = useTranslations('student.courseOverview');
  const course = useQuery({
    queryKey: ['student', 'course-overview', courseId],
    queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}/overview`),
  });
  if (course.data) return <CourseOverview courseId={courseId} course={course.data} fromParent={fromParent} />;
  return (
    <main className="mx-auto max-w-2xl px-4 py-8">
      <BackLink href={fromParent ? '/parent' : `/courses/${courseId}`} label={t(fromParent ? 'backParent' : 'backMap')} />
      {course.isError ? <StudentError error={course.error} onResolved={() => void course.refetch()} /> : <p role="status">{t('loading')}</p>}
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
  const world = worldOfCourse(courseId, course.world);
  const modules = course.modules ?? [];
  const lessons = flattenLessons(course);
  const types = new Set(lessons.filter(({ lesson }) => !isExam(lesson)).flatMap(({ lesson }) => (lesson.activities ?? []).map((activity) => activity.type)));
  const formats = [
    { key: 'explore', icon: 'CONTENT', show: types.has('CONTENT') || types.has('PASSAGE') },
    { key: 'practice', icon: 'MCQ', show: ['FLASHCARD', 'MCQ', 'FILL_BLANK', 'NUMERIC', 'MATCH', 'ORDER', 'DIALOGUE', 'WRITING', 'SPEAKING'].some((type) => types.has(type)) },
    { key: 'build', icon: 'CODE_TEXT', show: ['CODE_TEXT', 'CODE_GRID', 'BLOCK_JR', 'BLOCK_STAGE', 'APP_BUILDER'].some((type) => types.has(type)) },
    { key: 'exam', icon: 'ORDER', show: lessons.some(({ lesson }) => isExam(lesson)) },
  ].filter((format) => format.show);
  const ageMin = course.ageMin ?? 0;
  const ageMax = course.ageMax ?? 0;
  const facts = [
    modules.length ? t('modules', { n: modules.length }) : null,
    lessons.length ? t('lessons', { n: lessons.length }) : null,
    course.durationWeeks ? t('weeks', { n: course.durationWeeks }) : null,
    ageMin && ageMax ? t('ages', { min: ageMin, max: ageMax }) : ageMin ? t('ageFrom', { n: ageMin }) : ageMax ? t('ageTo', { n: ageMax }) : null,
  ].filter((fact) => fact !== null);
  return (
    <main className="min-h-dvh bg-site-paper-2 px-4 pb-8 pt-[max(0.5rem,env(safe-area-inset-top))] text-site-ink sm:px-7">
      <div className="mx-auto max-w-5xl">
        <BackLink href={fromParent ? '/parent' : onContinue ? '/' : `/courses/${courseId}`} label={t(fromParent ? 'backParent' : onContinue ? 'backHome' : 'backMap')} />
        <header className="mt-2 grid items-center gap-4 rounded-[28px] p-5 sm:grid-cols-[minmax(0,1fr)_auto] sm:gap-8 sm:p-8" style={{ backgroundColor: WORLD_MAP_THEME[world.slug].bg }}>
          <div className="min-w-0">
            <h1 className="font-display text-3xl font-extrabold leading-tight break-words sm:text-4xl">{course.title || t('eyebrow')}</h1>
            {course.description?.trim() ? <p className="mt-3 max-w-prose whitespace-pre-line break-words text-base leading-relaxed text-site-text-2">{course.description}</p> : null}
            {facts.length ? <ul className="mt-4 flex flex-wrap gap-2">{facts.map((fact) => <li key={fact} className="rounded-xl bg-white px-3 py-1.5 text-sm font-semibold">{fact}</li>)}</ul> : null}
            {/* Chỗ duy nhất đổi ngôn ngữ học sau lần chọn đầu (bản đồ không còn nút đổi). Phụ huynh xem khoá của con thì không đổi. */}
            {!fromParent && (course.languages?.length ?? 0) >= 2 && course.language ? (
              <div className="mt-4 max-w-sm rounded-2xl bg-white p-3">
                <CourseLanguageSwitch courseId={courseId} languages={course.languages ?? []} language={course.language} />
              </div>
            ) : null}
          </div>
          <img src={planetImage(world)} alt="" width={180} height={180} className="hidden size-32 object-contain sm:block lg:size-44" />
        </header>

        <div className="mt-5 grid items-start gap-5 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
          <section className={`min-w-0 p-5 sm:p-6 ${CARD}`} aria-labelledby="course-topics">
            <h2 id="course-topics" className="font-display text-xl font-bold">{t('topics')}</h2>
            {modules.length ? (
              <ol className="mt-3 divide-y divide-site-line">
                {modules.map((module, index) => (
                  <li key={module.id ?? index}>
                    <details open={index === 0}>
                      <summary className={`min-h-12 cursor-pointer rounded-lg px-2 py-3 font-display font-bold break-words ${FOCUS}`}>
                        {module.title?.trim() || t('module', { n: index + 1 })}
                        <span className="ml-2 text-sm font-normal text-site-text-2">{t('lessons', { n: module.lessons?.length ?? 0 })}</span>
                      </summary>
                      <ul className="space-y-2 pb-4 pl-6 text-site-text-2">
                        {(module.lessons ?? []).map((lesson, lessonIndex) => (
                          <li key={lesson.id ?? lessonIndex} className="list-disc break-words">{lesson.title?.trim() || t('lesson', { n: lessonIndex + 1 })}</li>
                        ))}
                      </ul>
                    </details>
                  </li>
                ))}
              </ol>
            ) : <p className="mt-3 text-site-text-2">{t('noTopics')}</p>}
          </section>

          <section className={`p-5 sm:p-6 ${CARD}`} aria-labelledby="course-method">
            <h2 id="course-method" className="font-display text-xl font-bold">{t('method')}</h2>
            <p className="mt-2 text-site-text-2">{t('methodLead')}</p>
            {formats.length ? (
              <ul className="mt-4 space-y-4">
                {formats.map(({ key, icon }) => (
                  <li key={key} className="flex items-start gap-3">
                    <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-site-paper-2" aria-hidden="true"><ActivityTypeIcon type={icon} size={20} /></span>
                    <div>
                      <h3 className="font-display font-bold">{t(`formats.${key}.title`)}</h3>
                      <p className="text-sm leading-relaxed text-site-text-2">{t(`formats.${key}.description`)}</p>
                    </div>
                  </li>
                ))}
              </ul>
            ) : null}
          </section>
        </div>
        {onContinue ? (
          <div className="sticky bottom-0 z-10 mt-5 flex justify-end bg-site-paper-2 py-3 pb-[max(0.75rem,env(safe-area-inset-bottom))]">
            <button type="button" onClick={onContinue} className={`${BTN_ORANGE} w-full sm:w-auto`}>
              {t(destination === 'lesson' ? 'startLesson' : 'openMap')}
              <ArrowRightIcon size={20} />
            </button>
          </div>
        ) : null}
      </div>
    </main>
  );
}
