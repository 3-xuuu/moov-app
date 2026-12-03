'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { ChevronLeftIcon } from './icons';
import { StatChips } from './HubTopBar';
import { type GameTitle } from './gameRoutes';
import { FOCUS } from './styles';
import { useStudentProgress } from './queries';

/** Nền theo theme đã mua ở Cửa hàng (`progress.theme`): ảnh theme phủ nền, phủ lớp navy để chữ trắng vẫn đọc được. Chưa mua theme thì chỉ nền navy. */
const THEME_BACKGROUNDS: Record<string, string> = {
  'theme-ocean': '/site/shop/theme-ocean.webp',
  'theme-space': '/site/shop/theme-space.webp',
};

/**
 * Khung màn game (C6, Figma V2-01, V2-02): nền navy (đổi theo theme đã mua), ribbon tiêu đề màu xanh lá, và nội dung nằm trong một khung trắng nổi. Máy tính: ribbon nằm giữa phía trên khung (HUD ở thanh trên). Điện thoại:
 * hàng đầu có nút quay lại, ribbon và chip năng lượng; thanh tab dưới vẫn ở đáy. Màn con có `<h1>` riêng: trong khung game nó chỉ còn cho trình đọc màn hình (ribbon là hình ảnh của cùng tiêu đề), xem `.game-sheet` ở globals.css.
 */
export function GameFrame({ title, children }: { title: GameTitle; children: ReactNode }) {
  const t = useTranslations('student.game');
  const progress = useStudentProgress();
  const theme = progress.data?.theme ? THEME_BACKGROUNDS[progress.data.theme] : undefined;
  return (
    <div
      className="relative isolate min-h-dvh bg-site-navy bg-cover bg-center px-4 pt-[calc(1rem+env(safe-area-inset-top))] pb-[calc(6rem+env(safe-area-inset-bottom))] sm:px-7 lg:min-h-[calc(100dvh-76px)] lg:pt-8 lg:pb-12"
      style={theme ? { backgroundImage: `linear-gradient(rgba(11,31,68,0.72), rgba(11,31,68,0.82)), url(${theme})` } : undefined}
      data-testid="game-frame"
      data-theme-bg={progress.data?.theme ?? undefined}
    >
      <div className="mx-auto w-full max-w-[1200px]">
        <div className="mb-5 flex items-center gap-3 lg:mb-6 lg:justify-center">
          <Link href="/map" aria-label={t('back')} className={`grid size-11 shrink-0 place-items-center rounded-full bg-white text-site-navy shadow-[0_3px_0_rgba(0,0,0,0.25)] lg:absolute lg:top-8 lg:left-7 ${FOCUS}`}>
            <ChevronLeftIcon size={22} />
          </Link>
          <p aria-hidden="true" className="inline-flex min-w-0 items-center gap-2 rounded-2xl bg-[#17803f] px-4 py-2.5 font-display text-base font-bold text-white shadow-[0_4px_0_rgba(0,0,0,0.2)] lg:px-8 lg:py-3 lg:text-2xl">
            <span className="text-white/80">{"//"}</span>
            <span className="truncate">{t(`ribbon.${title}`)}</span>
          </p>
          <span className="ml-auto flex items-center gap-2 lg:hidden">
            <StatChips compact />
          </span>
        </div>
        <div className="game-sheet rounded-[calc(28px*var(--tenant-radius-scale,1))] border-[3px] border-white/60 bg-white p-4 shadow-[0_8px_0_rgba(0,0,0,0.25)] sm:p-6 lg:p-8">{children}</div>
      </div>
    </div>
  );
}
