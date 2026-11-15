'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState, type ReactNode } from 'react';
import { isActivityType, isGraded, typesFor } from '@/features/activities/editor/model';
import { isMaterial } from '@/features/activities/types';
import { Button } from '@/shared/ui/Button';
import { StatusPill } from '@/shared/ui/StatusPill';
import type { ActivityNode } from './courseTree';
import { SortableItem, SortableList } from './SortableList';

type Props = {
  courseId: string;
  lessonId: string;
  activities: ActivityNode[];
  pending: boolean;
  onDelete: (activityId: string) => void;
  onReorder: (ids: string[]) => void;
};

/**
 * Bài tập của một bài học thường (cấp 4 của cây khoá): kéo thả đổi thứ tự, sửa ở trang riêng, xoá hai bước (xoá mất cả nội dung và
 * đáp án), thêm theo loại. Cây chỉ có tóm tắt (loại, tên, điểm); nội dung đầy đủ lấy khi mở trang sửa. Đề thi soạn ở màn riêng.
 */
export function ActivityList({ courseId, lessonId, activities, pending, onDelete, onReorder }: Props) {
  const t = useTranslations('centerAdmin.studio');
  const tType = useTranslations('centerAdmin.activityType');
  const router = useRouter();
  const [newType, setNewType] = useState<string>('CONTENT');

  return (
    <div className="ml-9 mt-1 mb-2 border-l-2 border-accent-track pl-3">
      {activities.length === 0 ? <p className="py-1 text-sm text-muted">{t('activitiesEmpty')}</p> : null}
      <SortableList ids={activities.map((activity) => activity.id ?? '')} onReorder={onReorder} disabled={pending}>
        <ul className="flex flex-col">
          {activities.map((activity) => (
            <SortableItem key={activity.id} id={activity.id ?? ''} title={activity.title ?? ''}>
              {(handle) => <ActivityRow courseId={courseId} activity={activity} handle={handle} pending={pending} onDelete={onDelete} />}
            </SortableItem>
          ))}
        </ul>
      </SortableList>
      <div className="mt-1 flex flex-wrap items-center gap-2">
        <select aria-label={t('activityType')} value={newType} onChange={(event) => setNewType(event.target.value)} className="h-10 rounded-[var(--radius-control)] border border-control bg-surface px-2 text-base">
          {typesFor(false).map((type) => (
            <option key={type} value={type}>{tType(type)}</option>
          ))}
        </select>
        <Button onClick={() => router.push(`/admin/courses/${courseId}/lessons/${lessonId}/activities/new?type=${newType}`)}>{t('addActivity')}</Button>
      </div>
    </div>
  );
}

type RowProps = {
  courseId: string;
  activity: ActivityNode;
  handle: ReactNode;
  pending: boolean;
  onDelete: (activityId: string) => void;
  /** Đề thi ghi rõ dòng không có điểm: tài liệu hay bài viết không chấm. */
  exam?: boolean;
  className?: string;
};

/** Một bài tập trong danh sách (Studio và màn soạn đề): loại, tên mở trang sửa, điểm, xoá hai bước. */
export function ActivityRow({ courseId, activity, handle, pending, onDelete, exam = false, className = 'bg-surface' }: RowProps) {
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
        <Link href={`/admin/courses/${courseId}/activities/${id}`} className="max-w-full text-sm break-words underline-offset-2 hover:underline sm:min-w-0 sm:flex-1 sm:truncate">
          {activity.title}
        </Link>
      </div>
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
