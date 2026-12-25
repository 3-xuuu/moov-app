'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { ArrowLeftIcon } from '../hub/icons';
import { CARD, FOCUS } from '../hub/styles';

const PLATE = 'rounded-2xl bg-white shadow-[0_3px_0_var(--site-lift)]';

/** Nền trời và thanh trên dùng chung cho phòng nói, màn thử micro và màn kết thúc (khung 00 đến 12): chữ luôn nằm trên tấm trắng, không đặt thẳng lên ảnh. */
export function RoomShell({
  courseId,
  title,
  subtitle,
  back,
  tag,
  children,
}: {
  courseId: string;
  title: ReactNode;
  subtitle?: ReactNode;
  /** Nút thêm cạnh "Thoát" (câu trước, xem kết quả). */
  back?: ReactNode;
  /** Nhãn góc phải: bản ghi đi đâu, hay đang ghi âm. */
  tag?: ReactNode;
  children: ReactNode;
}) {
  const t = useTranslations('student.speakingRoom');
  return (
    <div className="relative isolate flex min-h-dvh flex-col">
      <picture>
        <source media="(max-width: 767px)" srcSet="/site/scene/sky-sm.webp" />
        <img src="/site/scene/sky.webp" alt="" className="fixed inset-0 -z-10 size-full object-cover" />
      </picture>
      <header className="mx-auto flex w-full max-w-[1440px] flex-wrap items-center gap-2 px-3.5 pt-[max(env(safe-area-inset-top),0.75rem)] lg:gap-3 lg:px-7 lg:pt-4">
        <Link href={`/courses/${courseId}`} aria-label={t('exit')} className={`flex h-12 min-w-12 shrink-0 items-center justify-center gap-2 px-3 font-display font-bold text-site-ink lg:px-4 ${PLATE} ${FOCUS}`}>
          <ArrowLeftIcon size={20} />
          <span aria-hidden="true" className="hidden lg:inline">
            {t('exit')}
          </span>
        </Link>
        {back}
        <div className={`flex min-h-12 min-w-0 flex-[1_1_9rem] flex-col justify-center px-3 py-1 lg:flex-none lg:px-4 ${PLATE}`}>
          <p className="truncate font-display text-base leading-tight font-bold text-site-ink lg:text-lg">{title}</p>
          {subtitle ? <p className="num truncate text-[13px] leading-tight font-semibold text-site-text-2 lg:hidden">{subtitle}</p> : null}
        </div>
        {tag ? <div className="ml-auto">{tag}</div> : null}
      </header>
      {children}
    </div>
  );
}

/** Nhãn nhỏ trên tấm trắng. `status` để trình đọc màn hình biết khi đổi sang "Đang ghi âm". */
export function Tag({ icon, children, tone = 'bg-white text-site-ink' }: { icon: ReactNode; children: ReactNode; tone?: string }) {
  return (
    <span className={`inline-flex min-h-9 items-center gap-1.5 rounded-xl px-3 font-display text-[13px] font-bold shadow-[0_2px_0_var(--site-lift)] ${tone}`}>
      {icon}
      {children}
    </span>
  );
}

export const PANEL = `p-4 lg:p-6 ${CARD}`;
