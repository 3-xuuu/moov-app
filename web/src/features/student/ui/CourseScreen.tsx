'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { CheckIcon } from '@/shared/ui/icons';
import { LinkButton } from '@/shared/ui/LinkButton';
import { ProgressBar } from './ProgressBar';
import { StudentError } from './StudentError';
import { useStudentMe } from './useStudentMe';

type CourseState = components['schemas']['CourseState'];
type LessonState = components['schemas']['LessonState'];

/** Sườn khoá học của học sinh: các module, bài học và tiến độ từng bài. Học sinh chưa đăng nhập thì về trang chủ (nơi có form đăng nhập). */
export function CourseScreen({ courseId }: { courseId: string }) {
  const t = useTranslations('student.course');
  const format = useFormatter();
  const me = useStudentMe();
  const course = useQuery({
    queryKey: ['student', 'course', courseId],
    queryFn: () => api.get<CourseState>(`/api/student/courses/${courseId}`),
    enabled: me.data != null,
  });

  if (me.isPending) return <p className="text-sm text-muted">…</p>;
  if (!me.data) return <Link href="/" className="text-sm font-medium text-accent-ink underline">{t('signIn')}</Link>;
  if (course.isError) return <StudentError error={course.error} onResolved={() => void course.refetch()} />;
  if (!course.data) return <p className="text-sm text-muted">…</p>;

  const data = course.data;
  const next = firstUnfinished(data);
  const total = data.activitiesTotal ?? 0;
  const done = data.activitiesDone ?? 0;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <Link href="/" className="inline-flex min-h-11 items-center text-sm text-muted hover:text-ink">← {t('back')}</Link>
        <h1 className="mt-1 text-2xl font-semibold tracking-[-0.01em]">{data.title}</h1>
        {data.description ? <p className="mt-1 text-base text-muted">{data.description}</p> : null}
      </div>

      <section aria-label={t('progress')} className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
        <div className="flex items-baseline justify-between gap-3">
          <p className="num text-3xl font-semibold">{total > 0 ? Math.round((done / total) * 100) : 0}%</p>
          <p className="num text-sm text-muted">{t('activities', { done, total })}</p>
        </div>
        <div className="mt-3"><ProgressBar done={done} total={total} label={t('progress')} /></div>
        <p className="num mt-3 text-sm text-muted">
          {t('until', { date: data.accessEnd ? format.dateTime(new Date(data.accessEnd), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—' })}
        </p>
        {next ? (
          <LinkButton href={`/courses/${courseId}/lessons/${next.id}`} className="mt-4 w-full sm:w-auto">
            {done > 0 ? t('continue') : t('start')}
          </LinkButton>
        ) : null}
      </section>

      {(data.modules ?? []).map((section) => (
        <section key={section.id} aria-labelledby={`module-${section.id}`} className="flex flex-col gap-2">
          <h2 id={`module-${section.id}`} className="text-lg font-semibold">{section.title}</h2>
          <ul className="flex flex-col gap-2">
            {(section.lessons ?? []).map((lesson) => (
              <li key={lesson.id}>
                <LessonRow courseId={courseId} lesson={lesson} />
              </li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  );
}

function LessonRow({ courseId, lesson }: { courseId: string; lesson: LessonState }) {
  const t = useTranslations('student.course');
  const total = lesson.activitiesTotal ?? 0;
  const done = lesson.activitiesDone ?? 0;
  const finished = total > 0 && done >= total;
  return (
    <Link
      href={`/courses/${courseId}/lessons/${lesson.id}`}
      className="flex min-h-14 items-center gap-3 rounded-[var(--radius-card)] border border-border bg-surface px-4 py-2.5 transition-colors duration-150 hover:bg-raised focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
    >
      <span className={`flex size-6 shrink-0 items-center justify-center rounded-full ${finished ? 'bg-accent text-white' : 'border-2 border-control text-transparent'}`}>
        {finished ? <CheckIcon /> : null}
      </span>
      <span className="min-w-0 flex-1">
        <span className="block truncate text-base font-medium">{lesson.title}</span>
        <span className="num block text-sm text-muted">{finished ? t('lessonDone') : t('lessonProgress', { done, total })}</span>
      </span>
    </Link>
  );
}

/** Bài học đầu tiên còn bài tập chưa làm; hết rồi thì không có nút "Tiếp tục". */
function firstUnfinished(course: CourseState): LessonState | null {
  for (const section of course.modules ?? []) {
    for (const lesson of section.lessons ?? []) {
      if ((lesson.activitiesDone ?? 0) < (lesson.activitiesTotal ?? 0)) return lesson;
    }
  }
  return null;
}
