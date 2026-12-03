'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { ArrowLeftIcon } from '../hub/icons';
import { FOCUS_LIGHT } from '../hub/styles';
import type { ArenaTier } from './arena';

/**
 * Nền của mọi màn Đấu trường (Figma V2-10 đến V2-13): ảnh đấu trường phủ kín, một lớp navy phẳng cho chữ trắng đọc được (cùng ý với lớp phủ
 * của frame, không chuyển màu), vùng nội dung bên trên. Chừa safe-area của iPhone.
 *
 * Ảnh nền là `arena-bg.webp` (1536x864, cắt từ ảnh gốc ở docs/design/assets), KHÔNG dùng `arena-wide.webp` (800x450, cho thẻ nhỏ ở trang công
 * khai): kéo bản 800px phủ màn 1920px làm nền bị mờ rõ. Đổi tên file khi thay ảnh để trình duyệt và service worker không giữ bản cũ.
 */
export function ArenaShell({ children }: { children: ReactNode }) {
  return (
    <div className="relative isolate flex min-h-dvh flex-col overflow-x-clip bg-site-night pt-[env(safe-area-inset-top)] pb-[env(safe-area-inset-bottom)] text-white">
      <img src="/site/arena-bg.webp" alt="" className="absolute inset-0 -z-20 size-full object-cover" />
      <div aria-hidden="true" className="absolute inset-0 -z-10 bg-site-night/60" />
      {children}
    </div>
  );
}

/** Thanh trên của sảnh (V2-10): nút về, tiêu đề, và chỗ cho số dư bên phải. */
export function ArenaHud({ backHref, backLabel, title, right }: { backHref: string; backLabel?: string; title: string; right?: ReactNode }) {
  const t = useTranslations('student.arena');
  return (
    <header className="mx-auto flex w-full max-w-[1200px] items-center gap-3 px-4 pt-4 sm:px-7 sm:pt-6">
      <Link
        href={backHref}
        aria-label={backLabel ?? t('back')}
        className={`grid size-12 shrink-0 touch-manipulation place-items-center rounded-full bg-white/15 text-white transition-colors hover:bg-white/25 ${FOCUS_LIGHT}`}
      >
        <ArrowLeftIcon size={24} stroke={3} />
      </Link>
      <h1 className="min-w-0 flex-1 truncate font-display text-xl font-bold text-white sm:text-2xl">{title}</h1>
      {right}
    </header>
  );
}

/** Thẻ tối mờ trên nền đấu trường (khung "season" của Figma): chữ trắng, nền navy đặc 70%, không viền mảnh. */
export function ArenaPanel({ children, className = '' }: { children: ReactNode; className?: string }) {
  return <section className={`rounded-[calc(20px*var(--tenant-radius-scale,1))] bg-site-night/80 p-4 sm:p-5 ${className}`}>{children}</section>;
}

const ROMAN = ['I', 'II', 'III'];

/** Tên bậc theo khoá của api (Đồng, Bạc, Vàng, Kim cương) kèm bậc con La Mã: "Bạc II". */
export function useTierName() {
  const t = useTranslations('student.arena.tier');
  return (tier: ArenaTier | undefined): string => {
    if (!tier?.key) return '';
    const name = t.has(tier.key) ? t(tier.key) : tier.key;
    return `${name} ${ROMAN[Math.min(ROMAN.length, Math.max(1, tier.division ?? 1)) - 1]}`;
  };
}
