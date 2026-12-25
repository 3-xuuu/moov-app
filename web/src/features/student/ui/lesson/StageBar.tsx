'use client';

import { useTranslations } from 'next-intl';
import { Fragment, type ReactNode } from 'react';
import { BookIcon, CheckIcon, CompassIcon, HandIcon, SparklesIcon, TargetIcon } from '@/features/activities/story/icons';
import { STAGES, type Stage } from '@/features/activities/story/scenes';

const ICON: Record<Stage, (p: { size?: number }) => ReactNode> = {
  OPEN: BookIcon,
  EXPLORE: CompassIcon,
  TRY: HandIcon,
  TASK: TargetIcon,
  CLOSE: SparklesIcon,
};

/**
 * Thanh 5 chặng của bài học dẫn chuyện: Mở chuyện, Khám phá, Thử tay, Nhiệm vụ, Kết chuyện. Chỉ để xem (không bấm), nên không cần vùng chạm 48px. Chặng đã qua tô màu thế giới kèm dấu tích, chặng
 * hiện tại màu cam kèm tên (điện thoại: tên chặng hiện tại dưới thanh; máy rộng: tên cả năm cạnh icon), chặng chưa tới xám nhạt. Trạng thái nói bằng icon lẫn chữ (kể cả chữ cho trình đọc màn hình),
 * không chỉ bằng màu. Thanh hẹp hơn 14rem (điện thoại, có nút lùi và Kim cương): chặng khác chặng hiện tại thu thành chấm, để năm chặng không tràn xuống dưới các nút bên cạnh. `finished` là đã xong bài (đang ở màn hoàn thành): cả năm chặng đã qua.
 */
export function StageBar({ stage, finished }: { stage: Stage; finished: boolean }) {
  const t = useTranslations('student.learn');
  const current = STAGES.indexOf(stage);
  const name = t(`stages.${STAGES[finished ? STAGES.length - 1 : current] ?? 'TASK'}`);
  return (
    <div className="@container">
      <ol aria-label={t('stagesLabel')} className="flex items-center gap-0.5 @[14rem]:gap-1">
        {STAGES.map((item, i) => {
          const state = finished || i < current ? 'done' : i === current ? 'current' : 'todo';
          const Icon = ICON[item];
          return (
            <Fragment key={item}>
              {i > 0 ? <li aria-hidden="true" className={`h-1 min-w-1 flex-1 @[14rem]:min-w-2 rounded-full ${state === 'todo' ? 'bg-site-lift' : 'bg-[var(--map-main,var(--site-cyan-ink))]'}`} /> : null}
              <li aria-current={state === 'current' ? 'step' : undefined} className="flex shrink-0 items-center gap-1.5">
                <span
                  aria-hidden="true"
                  className={`grid place-items-center rounded-full ${state === 'current' ? 'size-8' : 'size-4 @[14rem]:size-8 @max-[14rem]:[&>svg]:hidden'} ${
                    state === 'done' ? 'bg-[var(--map-main,var(--site-cyan-ink))] text-white' : state === 'current' ? 'bg-site-orange text-site-night shadow-[0_2px_0_var(--site-orange-edge)]' : 'bg-site-lift text-site-text-2'
                  }`}
                >
                  {state === 'done' ? <CheckIcon size={16} /> : <Icon size={16} />}
                </span>
                <span className={state === 'current' ? 'sr-only lg:not-sr-only lg:font-display lg:text-sm lg:font-bold lg:text-site-ink' : 'sr-only lg:not-sr-only lg:font-display lg:text-sm lg:font-semibold lg:text-site-text-2'}>{t(`stages.${item}`)}</span>
              </li>
            </Fragment>
          );
        })}
      </ol>
      {/* Điện thoại không đủ chỗ cho tên cạnh icon: tên chặng hiện tại nằm dưới thanh (trình đọc màn hình đã nghe tên ở mục `aria-current`). */}
      <p aria-hidden="true" className="mt-0.5 font-display text-[13px] leading-4 font-bold text-site-ink lg:hidden">
        {name}
      </p>
    </div>
  );
}
