'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { StatChips } from '../../hub/HubTopBar';
import { ArrowLeftIcon } from '../../hub/icons';
import { FOCUS } from '../../hub/styles';
import { BookIcon } from '@/features/activities/story/icons';

const ICON = `grid h-12 min-w-12 shrink-0 touch-manipulation place-items-center rounded-2xl bg-white text-site-ink shadow-[0_4px_0_var(--site-lift)] active:translate-y-0.5 ${FOCUS}`;

/**
 * MỘT thanh trên cho bản đồ đường mòn (Nhóm 14): quay lại, chặng đang xem kèm số bài đã xong, nút mở bảng Khoá học. Trước đây thanh khoá học, banner chặng và nút "Khoá học" nổi là ba lớp cùng che bản đồ.
 */
export function TrailTopBar({ courseTitle, stage, title, done, total, onOpenCourse }: { courseTitle: string; stage: number; title: string; done: number; total: number; onOpenCourse: () => void }) {
  const t = useTranslations('student.map');
  return (
    <header className="pointer-events-none fixed inset-x-0 top-0 z-20 px-3 pt-[max(env(safe-area-inset-top),0.75rem)] sm:px-6">
      <h1 className="sr-only">{courseTitle}</h1>
      <div className="mx-auto flex max-w-[1440px] items-start gap-2 *:pointer-events-auto sm:gap-3">
        <Link href="/" aria-label={t('back')} className={ICON}>
          <ArrowLeftIcon size={22} />
        </Link>
        <p
          aria-live="polite"
          className="mx-auto min-w-0 flex-1 rounded-2xl border-2 border-[var(--map-main)] bg-[var(--map-edge)] px-3.5 py-1 font-display leading-tight font-bold text-white shadow-[0_4px_0_rgba(11,37,81,0.3)] sm:max-w-md sm:text-center"
        >
          <span className="block text-xs font-semibold">{t('trailStage', { n: stage, done, total })}</span>
          <span className="block truncate text-base sm:text-lg">{title}</span>
        </p>
        <div className="hidden items-center gap-2 rounded-2xl bg-white/85 p-1 lg:flex">
          <StatChips />
        </div>
        <button type="button" onClick={onOpenCourse} aria-label={t('trailBackpack')} className={ICON}>
          <span className="flex items-center gap-2 px-3 font-display text-sm font-bold">
            <BookIcon size={22} />
            <span className="hidden sm:inline">{t('trailBackpack')}</span>
          </span>
        </button>
      </div>
    </header>
  );
}
