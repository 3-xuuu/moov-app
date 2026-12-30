'use client';

import { useQuery, useQueryClient } from '@tanstack/react-query';
import { usePathname } from 'next/navigation';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import { useState } from 'react';
import Link from 'next/link';
import { useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { ActivityRunner } from '@/features/activities/ActivityRunner';
import { BlockView } from '@/features/activities/BlockView';
import type { Block } from '@/features/activities/types';
import { LoadError } from '@/shared/ui/LoadError';

type Entry = { courseId: string; lessonId: string; language: string; activity: components['schemas']['ActivityView']; picture?: Block | null };

export default function PracticeSession() {
  const t = useTranslations('student.practice');
  const cache = useQueryClient();
  const me = useStudentMe();
  const daily = usePathname().endsWith('/daily');
  const mode = daily ? 'daily' : 'mistakes';
  const [index, setIndex] = useState(0);
  const session = useQuery({
    // Khoá KHÔNG bắt đầu bằng 'student': danh sách đã phát không được tải lại giữa lượt (câu vừa làm đúng rời danh sách nên chỉ số sẽ nhảy cóc).
    queryKey: ['practice-session', mode, me.data?.student?.id],
    queryFn: () => api.get<Entry[]>(`/api/student/practice/${mode}/session`),
    enabled: !!me.data,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    gcTime: 0,
    retry: false,
  });
  if (session.isError) return <LoadError error={session.error} onRetry={() => session.refetch()} />;
  if (!me.isPending && !me.data) return <Link href="/">{t('signIn')}</Link>;
  if (!session.data) return <div aria-busy="true" className="h-40 animate-pulse rounded-3xl bg-white" />;
  const entry = session.data[index];
  return (
    <main className="mx-auto w-full max-w-3xl p-5 pb-[calc(var(--action-bar,0px)+1.25rem)]">
      <Link href="/practice">{t('title')}</Link>
      <h1 className="my-4 font-display text-2xl font-bold">{t(daily ? 'daily' : 'review')}</h1>
      {entry ? (
        <>
          <progress className="w-full" aria-label={t(daily ? 'daily' : 'review')} value={index + 1} max={session.data.length} />
          {entry.picture ? <BlockView blocks={[entry.picture]} noAutoplay /> : null}
          <ActivityRunner
            key={entry.activity.id}
            courseId={entry.courseId}
            lessonId={entry.lessonId}
            language={entry.language}
            activity={entry.activity}
            isLast={index + 1 === session.data.length}
            onNext={() => {
              if (index + 1 === session.data.length) {
                void cache.invalidateQueries({ queryKey: ['student', 'practice', 'summary'] });
              }
              setIndex(index + 1);
            }}
          />
        </>
      ) : <p>{t('finished')}</p>}
    </main>
  );
}
