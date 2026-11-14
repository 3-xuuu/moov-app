'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { ActivityPlayer } from '@/features/activities/ActivityPlayer';
import { parseActivity } from '@/features/activities/types';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useLibraryLesson } from './queries';

const noop = () => {};

/**
 * Xem trước một bài của kho như học sinh thấy: bài ĐÃ BỎ ĐÁP ÁN (quy tắc bất biến 6), player chạm được nhưng không nộp và
 * không chấm. Giáo viên trung tâm khác xem để chọn khoá, không cần đáp án của Moov.
 */
export function LibraryLessonScreen({ courseId, lessonId }: { courseId: string; lessonId: string }) {
  const t = useTranslations('centerAdmin.library');
  const tType = useTranslations('centerAdmin.activityType');
  const errorText = useErrorMessage();
  const lesson = useLibraryLesson(courseId, lessonId);

  return (
    <div className="flex max-w-[880px] flex-col gap-5">
      <Link href={`/admin/library/${courseId}`} className="text-sm text-muted underline-offset-2 hover:underline">
        {t('backToCourse')}
      </Link>
      {lesson.isPending ? <p className="text-sm text-muted">…</p> : null}
      {lesson.isError ? <Notice tone="error">{errorText(lesson.error)}</Notice> : null}
      {lesson.isSuccess ? (
        <>
          <div>
            <h1 className="text-2xl leading-8 font-bold">{lesson.data.title}</h1>
            <p className="mt-1 text-sm text-muted">{t('previewHint')}</p>
          </div>
          {(lesson.data.activities ?? []).map((activity) => {
            const parsed = parseActivity(activity.type, activity.content);
            return (
              <section key={activity.id} aria-label={activity.title} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
                <p className="text-xs font-semibold text-muted">{tType.has(activity.type ?? '') ? tType(activity.type ?? '') : activity.type}</p>
                <h2 className="mb-4 text-base font-semibold">{activity.title}</h2>
                {parsed ? <ActivityPlayer activity={parsed} initial={null} onChange={noop} /> : <Notice tone="error">{t('unsupported')}</Notice>}
              </section>
            );
          })}
        </>
      ) : null}
    </div>
  );
}
