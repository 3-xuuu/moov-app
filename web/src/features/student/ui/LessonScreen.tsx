'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { ActivityRunner } from '@/features/activities/ActivityRunner';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { LinkButton } from '@/shared/ui/LinkButton';
import { Notice } from '@/shared/ui/Notice';
import { ProgressBar } from './ProgressBar';
import { StudentError } from './StudentError';
import { useStudentMe } from './useStudentMe';

type LessonView = components['schemas']['LessonView'];

/** Khoá cache của một bài học: `ActivityRunner` cập nhật cờ `done` ở đây sau mỗi lần nộp. */
export const lessonKey = (courseId: string, lessonId: string) => ['student', 'lesson', courseId, lessonId] as const;

/**
 * Làm một bài học: từng bài tập một, nộp rồi mới sang bài kế. Bài học tải MỘT lần (không tự tải lại khi quay lại tab): tải lại
 * sẽ xáo lại ORDER và MATCH giữa chừng. URL ký của ảnh, audio sống 1 giờ nên cũng không cần tải lại trong một buổi làm bài.
 */
export function LessonScreen({ courseId, lessonId }: { courseId: string; lessonId: string }) {
  const t = useTranslations('student.learn');
  const me = useStudentMe();
  const lesson = useQuery({
    queryKey: lessonKey(courseId, lessonId),
    queryFn: () => api.get<LessonView>(`/api/student/courses/${courseId}/lessons/${lessonId}`),
    enabled: me.data != null,
    staleTime: 30 * 60_000,
    refetchOnWindowFocus: false,
  });

  if (me.isPending) return <p className="text-sm text-muted">…</p>;
  if (!me.data) return <Link href="/" className="text-sm font-medium text-accent-ink underline">{t('signIn')}</Link>;
  if (lesson.isError) return <StudentError error={lesson.error} onResolved={() => void lesson.refetch()} />;
  if (!lesson.data) return <p className="text-sm text-muted">…</p>;
  return <LessonPlayer courseId={courseId} lessonId={lessonId} lesson={lesson.data} />;
}

/**
 * Tách khỏi `LessonScreen` để bài tập bắt đầu được chọn MỘT lần lúc mount (bài đầu tiên chưa làm). Nếu tính lúc render từ
 * cờ `done` thì sau khi nộp, cờ đổi và màn hình nhảy sang bài kế ngay, mất phần kết quả.
 */
function LessonPlayer({ courseId, lessonId, lesson }: { courseId: string; lessonId: string; lesson: LessonView }) {
  const t = useTranslations('student.learn');
  const activities = lesson.activities ?? [];
  const [index, setIndex] = useState(() => Math.max(0, activities.findIndex((activity) => !activity.done)));
  const current = activities[index];

  return (
    <div className="flex flex-col gap-5">
      <div>
        <Link href={`/courses/${courseId}`} className="inline-flex min-h-11 items-center text-sm text-muted hover:text-ink">← {t('backToCourse')}</Link>
        <h1 className="mt-1 text-xl font-semibold tracking-[-0.01em]">{lesson.title}</h1>
      </div>

      {activities.length === 0 ? (
        <Notice tone="info">{t('emptyLesson')}</Notice>
      ) : (
        <div className="flex flex-col gap-1.5">
          <p className="num text-sm text-muted">{t('step', { n: Math.min(index + 1, activities.length), total: activities.length })}</p>
          <ProgressBar done={Math.min(index, activities.length)} total={activities.length} label={t('lessonProgress')} />
        </div>
      )}

      {activities.length > 0 && !current ? (
        <div className="flex flex-col gap-4 rounded-[var(--radius-card)] border border-border bg-surface p-5">
          <h2 className="text-xl font-semibold">{t('lessonDoneTitle')}</h2>
          <p className="text-base text-muted">{t('lessonDoneBody')}</p>
          <LinkButton href={`/courses/${courseId}`} className="self-start">
            {t('backToCourse')}
          </LinkButton>
        </div>
      ) : null}

      {current ? (
        <section aria-labelledby="activity-title" className="flex flex-col gap-4">
          <h2 id="activity-title" className="text-lg font-semibold">{current.title}</h2>
          <ActivityRunner key={current.id} courseId={courseId} lessonId={lessonId} activity={current} isLast={index === activities.length - 1} onNext={() => setIndex(index + 1)} />
        </section>
      ) : null}
    </div>
  );
}
