'use client';

import { useTranslations } from 'next-intl';
import { isActivityType } from '@/features/activities/editor/model';
import type { ActivityNode } from '../courseTree';
import { GapPills } from '../practiceGaps';
import { SortableItem, SortableList } from '../SortableList';
import { BlockIcon } from './blockIcons';

/**
 * "Bài tập trong bài (N)" (Figma V6-03, cột trái): danh sách kéo thả đổi thứ tự, bài đang chọn tô sáng với vạch xanh bên trái.
 * Bấm một dòng để sửa bài đó ở cột phải và xem trước ở giữa.
 */
export function ActivityListPanel({
  courseId,
  lessonId,
  activities,
  selectedId,
  disabled,
  onSelect,
  onReorder,
}: {
  courseId: string;
  lessonId: string;
  activities: ActivityNode[];
  selectedId: string | null;
  disabled: boolean;
  onSelect: (id: string) => void;
  onReorder: (ids: string[]) => void;
}) {
  const t = useTranslations('centerAdmin.lessonEditor');
  const tType = useTranslations('centerAdmin.activityType');
  return (
    <section aria-labelledby="activities-title">
      <h2 id="activities-title" className="text-xs font-semibold tracking-[0.05em] text-muted uppercase">
        {t('activitiesIn', { count: activities.length })}
      </h2>
      {activities.length === 0 ? <p className="mt-2 rounded-[var(--radius-control)] border border-dashed border-control px-3 py-2 text-sm text-muted">{t('noActivities')}</p> : null}
      <SortableList ids={activities.map((activity) => activity.id ?? '')} onReorder={onReorder} disabled={disabled}>
        <ul className="mt-2 flex flex-col gap-1">
          {activities.map((activity) => {
            const id = activity.id ?? '';
            const selected = id === selectedId;
            return (
              <SortableItem key={id} id={id} title={activity.title ?? ''}>
                {(handle) => (
                  <div className={`flex items-center rounded-[var(--radius-control)] ${selected ? 'bg-accent-soft shadow-[inset_3px_0_0_var(--primary)]' : ''}`}>
                    {handle}
                    <button
                      type="button"
                      aria-current={selected ? 'true' : undefined}
                      onClick={() => onSelect(id)}
                      className="flex min-h-11 min-w-0 flex-1 items-center gap-2 rounded-[var(--radius-control)] py-1 pr-2 text-left hover:bg-raised/60 focus-visible:outline-2 focus-visible:outline-accent"
                    >
                      {isActivityType(activity.type) ? <BlockIcon type={activity.type} /> : null}
                      <span className="min-w-0 flex-1">
                        <span className="block truncate text-[13px] font-semibold">{tType(activity.type ?? 'CONTENT')}</span>
                        <span className="block truncate text-xs text-muted">{activity.section ? `${activity.section} · ${activity.title}` : activity.title}</span>
                        <span className="mt-1 flex empty:hidden">
                          <GapPills courseId={courseId} lessonId={lessonId} activityId={id} type={activity.type} />
                        </span>
                      </span>
                    </button>
                  </div>
                )}
              </SortableItem>
            );
          })}
        </ul>
      </SortableList>
    </section>
  );
}
