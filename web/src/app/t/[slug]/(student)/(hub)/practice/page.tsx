'use client';

import Link from 'next/link';
import { useTranslations } from 'next-intl';
import { useQuery } from '@tanstack/react-query';
import type { components } from '@/shared/api/schema';
import { api } from '@/shared/api/http';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import { PRACTICE_TYPES } from '@/features/student/ui/hub/practiceTypes';
import { useStudentBrand } from '@/features/student/ui/brandContext';
import { LoadError } from '@/shared/ui/LoadError';

type PracticeSummary = components['schemas']['PracticeSummary'];

export default function PracticeHubScreen() {
  const t = useTranslations('student.practice');
  const me = useStudentMe();
  const { layout } = useStudentBrand();
  const summary = useQuery({
    queryKey: ['student', 'practice', 'summary', me.data?.student?.id],
    queryFn: () => api.get<PracticeSummary>('/api/student/practice/summary'),
    enabled: !!me.data,
  });

  if (!me.data && !me.isPending) return <Link href="/">{t('signIn')}</Link>;
  return (
    <main className="mx-auto w-full max-w-5xl p-4 md:p-8">
      <h1 className="mb-6 font-display text-3xl font-bold text-site-navy">{t('title')}</h1>
      {summary.isPending && me.data && <div aria-busy="true" className="h-32 animate-pulse rounded-3xl bg-white" />}
      {summary.isError && <LoadError error={summary.error} onRetry={() => summary.refetch()} />}
      {summary.data?.daily && (
        <Link href="/practice/daily" className="mb-6 flex items-center justify-between rounded-3xl bg-indigo-700 p-6 font-display text-2xl font-bold text-white">
          {t('daily')} <span>{summary.data.daily.done}/{summary.data.daily.target}</span>
        </Link>
      )}
      {summary.data?.resume?.skill && (
        <Link className="mb-5 block rounded-2xl bg-amber-300 p-4 font-bold text-site-navy" href={`/courses/${summary.data.resume.courseId}/lessons/${summary.data.resume.lessonId}?only=${summary.data.resume.skill}`}>
          {t('resume')} · {summary.data.resume.lessonTitle}
        </Link>
      )}
      <div className="grid gap-4 sm:grid-cols-2">
        {PRACTICE_TYPES.map((type) => {
          const count = summary.data?.counts?.[type];
          if (!count) return null;
          return (
            <Link
              key={type}
              href={`/practice/${type.toLowerCase()}`}
              className="flex min-h-28 items-center gap-4 rounded-3xl border-b-4 border-site-lift bg-white p-5 font-display text-xl font-bold text-site-navy hover:bg-sky-50 focus-visible:outline-4"
            >
              <img width="72" height="72" alt="" src={`/site/${type === 'READING' ? 'badge-book.webp' : type === 'LISTENING' ? 'icon-listening.svg' : 'icon-' + type.toLowerCase() + '.webp'}`} />
              {t(`${type}.title`)}
              <span className="ml-auto">{count}</span>
            </Link>
          );
        })}
        {summary.data && !layout.menu.hidden.includes('vocab') && (
          <Link href="/vocab" className="flex items-center gap-4 rounded-3xl border-b-4 border-site-lift bg-white p-5 font-display text-xl font-bold text-site-navy">
            <img src="/site/icon-vocab.webp" width={72} height={72} alt="" />
            {t('vocab')}
          </Link>
        )}
        {summary.data && (summary.data.mistakes ?? 0) > 0 && (
          <Link href="/practice/review" className="flex items-center justify-between rounded-3xl bg-white p-5 font-display text-xl font-bold text-site-navy">
            {t('review')} <span>{summary.data.mistakes}</span>
          </Link>
        )}
      </div>
    </main>
  );
}
