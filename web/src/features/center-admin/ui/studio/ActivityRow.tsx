'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { isActivityType, isGraded } from '@/features/activities/editor/model';
import { isMaterial } from '@/features/activities/types';
import { Button } from '@/shared/ui/Button';
import { StatusPill } from '@/shared/ui/StatusPill';
import type { ActivityNode } from './courseTree';
import { GapPills } from './practiceGaps';

type RowProps = {
  courseId: string;
  lessonId: string;
  activity: ActivityNode;
  handle: ReactNode;
  pending: boolean;
  onDelete: (activityId: string) => void;
  /** Đề thi ghi rõ dòng không có điểm: tài liệu hay bài viết không chấm. */
  exam?: boolean;
  className?: string;
};

/** Một bài tập trong danh sách (màn soạn đề): loại, tên mở trình soạn bài học ở đúng bài đó, điểm, xoá hai bước. */
export function ActivityRow({ courseId, lessonId, activity, handle, pending, onDelete, exam = false, className = 'bg-surface' }: RowProps) {
  const t = useTranslations('centerAdmin.studio');
  const tExam = useTranslations('centerAdmin.exam');
  const tType = useTranslations('centerAdmin.activityType');
  const [confirming, setConfirming] = useState(false);
  const id = activity.id ?? '';
  const graded = isActivityType(activity.type) && isGraded(activity.type);
  const meta = graded ? t('points', { n: activity.points ?? 0 }) : !exam ? null : isMaterial(activity.type) ? tExam('material') : tExam('notGraded');

  return (
    <div className={`flex items-center gap-x-2 rounded-[var(--radius-control)] py-1 pr-1 ${className}`}>
      {handle}
      {/* Điện thoại: loại bài trên, tên dưới (tên dài không bị cắt còn vài chữ); màn rộng: cùng một dòng. */}
      <div className="flex min-w-0 flex-1 flex-col items-start gap-1 py-1 sm:flex-row sm:items-center sm:gap-2">
        <StatusPill tone="neutral">{tType(activity.type ?? 'CONTENT')}</StatusPill>
        <Link href={`/admin/courses/${courseId}/lessons/${lessonId}?${new URLSearchParams({ activity: id }).toString()}`} className="max-w-full text-sm break-words underline-offset-2 hover:underline sm:min-w-0 sm:flex-1 sm:truncate">
          {activity.title}
        </Link>
      </div>
      <GapPills courseId={courseId} lessonId={lessonId} activityId={id} type={activity.type} />
      {meta ? <span className="num shrink-0 text-xs text-muted">{meta}</span> : null}
      {confirming ? (
        <span className="flex shrink-0 gap-1">
          <Button
            variant="danger"
            className="h-11"
            pending={pending}
            onClick={() => {
              setConfirming(false);
              onDelete(id);
            }}
          >
            {t('confirmDeleteActivity')}
          </Button>
          <Button className="h-11" onClick={() => setConfirming(false)}>
            {t('cancel')}
          </Button>
        </span>
      ) : (
        <Button variant="ghost" className="h-11 shrink-0 text-negative" aria-label={t('deleteActivity', { title: activity.title ?? '' })} onClick={() => setConfirming(true)}>
          {t('delete')}
        </Button>
      )}
    </div>
  );
}
