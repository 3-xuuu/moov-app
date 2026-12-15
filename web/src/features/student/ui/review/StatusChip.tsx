'use client';

import { useTranslations } from 'next-intl';
import { PartialIcon, RightIcon, SeenIcon, TodoIcon, WrongIcon } from './icons';
import type { ReviewStatus } from './model';

const TONE: Record<ReviewStatus, string> = {
  right: 'border-positive bg-pill-positive-bg text-pill-positive-ink',
  partial: 'border-site-orange bg-site-orange-soft text-site-orange-ink',
  wrong: 'border-negative bg-pill-negative-bg text-pill-negative-ink',
  seen: 'border-site-cyan bg-site-cyan-soft text-site-cyan-ink',
  todo: 'border-site-lift bg-site-paper-2 text-site-text-2',
};

const ICON = { right: RightIcon, partial: PartialIcon, wrong: WrongIcon, seen: SeenIcon, todo: TodoIcon } as const;

/**
 * Trạng thái một bài tập: icon + chữ (không dựa mỗi màu). `iconOnly` dùng trong danh sách đã có chữ ở bên cạnh: icon trang trí, chữ cho trình đọc màn hình.
 */
export function StatusChip({ status, iconOnly = false, count }: { status: ReviewStatus; iconOnly?: boolean; /** Số bài ở trạng thái này (dòng tóm tắt đầu danh sách): hiện trước chữ. */ count?: number }) {
  const t = useTranslations('student.review.status');
  const Icon = ICON[status];
  if (iconOnly) {
    return (
      <>
        <Icon size={18} className="shrink-0" />
        <span className="sr-only">{t(status)}</span>
      </>
    );
  }
  return (
    <span className={`inline-flex min-h-8 items-center gap-1.5 rounded-full border-2 px-3 font-display text-sm font-bold ${TONE[status]}`}>
      <Icon size={16} />
      {count !== undefined ? <span className="num">{count} </span> : null}
      {t(status)}
    </span>
  );
}
