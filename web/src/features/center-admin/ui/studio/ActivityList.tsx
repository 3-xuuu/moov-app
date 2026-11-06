'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState } from 'react';
import { ACTIVITY_TYPES, isGraded } from '@/features/activities/editor/model';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { StatusPill } from '@/shared/ui/StatusPill';
import { SortableItem, SortableList } from './SortableList';

export type ActivityNode = components['schemas']['ActivityNode'];

type Props = {
  courseId: string;
  lessonId: string;
  activities: ActivityNode[];
  pending: boolean;
  onDelete: (activityId: string) => void;
  onReorder: (ids: string[]) => void;
};

/**
 * Bài tập của một bài học (cấp 4 của cây khoá): kéo thả đổi thứ tự, sửa ở trang riêng, xoá hai bước (xoá mất cả nội dung và đáp
 * án), thêm theo loại. Cây chỉ có tóm tắt (loại, tên, điểm); nội dung đầy đủ lấy khi mở trang sửa.
 */
export function ActivityList({ courseId, lessonId, activities, pending, onDelete, onReorder }: Props) {
  const t = useTranslations('centerAdmin.studio');
  const tType = useTranslations('centerAdmin.activityType');
  const router = useRouter();
  const [newType, setNewType] = useState<string>('CONTENT');
  const [confirming, setConfirming] = useState<string | null>(null);

  return (
    <div className="ml-9 mt-1 mb-2 border-l-2 border-accent-track pl-3">
      {activities.length === 0 ? <p className="py-1 text-sm text-muted">{t('activitiesEmpty')}</p> : null}
      <SortableList ids={activities.map((activity) => activity.id ?? '')} onReorder={onReorder}>
        <ul className="flex flex-col">
          {activities.map((activity) => {
            const id = activity.id ?? '';
            return (
              <SortableItem key={id} id={id} title={activity.title ?? ''}>
                {(handle) => (
                  <div className="flex items-center gap-1 rounded-[var(--radius-control)] bg-surface">
                    {handle}
                    <StatusPill tone="neutral">{tType(activity.type ?? 'CONTENT')}</StatusPill>
                    <Link href={`/admin/courses/${courseId}/activities/${id}`} className="min-w-0 flex-1 truncate px-1 text-sm underline-offset-2 hover:underline">
                      {activity.title}
                    </Link>
                    {isGraded(ACTIVITY_TYPES.find((type) => type === activity.type) ?? 'CONTENT') ? <span className="num text-xs text-muted">{t('points', { n: activity.points ?? 0 })}</span> : null}
                    {confirming === id ? (
                      <>
                        <Button variant="danger" className="h-11" pending={pending} onClick={() => { setConfirming(null); onDelete(id); }}>
                          {t('confirmDeleteActivity')}
                        </Button>
                        <Button className="h-11" onClick={() => setConfirming(null)}>{t('cancel')}</Button>
                      </>
                    ) : (
                      <Button variant="ghost" className="h-11 text-negative" aria-label={t('deleteActivity', { title: activity.title ?? '' })} onClick={() => setConfirming(id)}>
                        {t('delete')}
                      </Button>
                    )}
                  </div>
                )}
              </SortableItem>
            );
          })}
        </ul>
      </SortableList>
      <div className="mt-1 flex flex-wrap items-center gap-2">
        <select aria-label={t('activityType')} value={newType} onChange={(event) => setNewType(event.target.value)} className="h-10 rounded-[var(--radius-control)] border border-control bg-surface px-2 text-base">
          {ACTIVITY_TYPES.map((type) => (
            <option key={type} value={type}>{tType(type)}</option>
          ))}
        </select>
        <Button onClick={() => router.push(`/admin/courses/${courseId}/lessons/${lessonId}/activities/new?type=${newType}`)}>{t('addActivity')}</Button>
      </div>
    </div>
  );
}
