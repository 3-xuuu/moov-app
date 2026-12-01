'use client';

import { useTranslations } from 'next-intl';
import { isActivityType } from '@/features/activities/editor/model';
import type { ActivityNode, LessonNode } from '../courseTree';
import { BlockIcon } from './blockIcons';

type PlanEntry = NonNullable<LessonNode['plan']>[number];

/** Gợi ý đã làm khi bài học đã có một bài tập cùng loại và cùng tên với chủ đề (tên điền sẵn khi bấm gợi ý; giáo viên đổi tên thì gợi ý hiện lại). */
export const isPlanDone = (entry: PlanEntry, activities: ActivityNode[]) => activities.some((a) => a.type === entry.type && a.title === entry.topic);

/**
 * "Làm theo mẫu" (C2, cột trái của trình soạn bài học): gợi ý loại bài tập và chủ đề mà mẫu khoá học để lại cho bài học này (`lessons.plan`; chỉ Studio thấy, học sinh không).
 * Bấm một dòng thì mở trình soạn đúng loại bài, điền sẵn tên bằng chủ đề. Chưa có frame Figma (plan mục 4.7).
 */
export function TemplatePlanPanel({ plan, activities, disabled, onPick }: { plan: PlanEntry[]; activities: ActivityNode[]; disabled: boolean; onPick: (entry: { type: string; topic: string }) => void }) {
  const t = useTranslations('centerAdmin.lessonEditor.templatePlan');
  const tType = useTranslations('centerAdmin.activityType');
  if (plan.length === 0) return null;
  const done = plan.filter((entry) => isPlanDone(entry, activities)).length;
  return (
    <section aria-labelledby="template-plan-title" className="rounded-[var(--radius-card)] border border-dashed border-control p-3">
      <h2 id="template-plan-title" className="text-xs font-semibold tracking-[0.05em] text-muted uppercase">
        {t('title', { done, total: plan.length })}
      </h2>
      <p className="mt-1 text-xs text-muted">{t('hint')}</p>
      <ul className="mt-2 flex flex-col gap-1">
        {plan.map((entry, index) => {
          const finished = isPlanDone(entry, activities);
          const type = entry.type ?? '';
          const topic = entry.topic ?? '';
          const known = isActivityType(type);
          return (
            <li key={`${index}:${type}:${topic}`}>
              <button
                type="button"
                disabled={disabled || !known}
                onClick={() => onPick({ type, topic })}
                aria-label={t('pick', { type: tType.has(type) ? tType(type) : type, topic })}
                className="flex min-h-11 w-full items-center gap-2 rounded-[var(--radius-control)] px-2 py-1 text-left hover:bg-raised/60 focus-visible:outline-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-60"
              >
                {known ? <BlockIcon type={type} /> : null}
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-[13px] font-semibold">{tType.has(type) ? tType(type) : type}</span>
                  <span className="block truncate text-xs text-muted">{topic}</span>
                </span>
                {finished ? <span className="flex-none rounded-full bg-pill-positive-bg px-2 py-0.5 text-[11px] font-semibold text-pill-positive-ink">{t('done')}</span> : null}
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
