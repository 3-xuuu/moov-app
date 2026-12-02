'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { ArrowLeftIcon } from '../hub/icons';
import { FOCUS_LIGHT } from '../hub/styles';
import { useStudentBrand } from '../brandContext';
import { mascotArt, ROBOT_ART } from '../mascot';

/** Robot Moov vẫy tay: hình mặc định của màn cửa vào. */
export const WAVE_ART = ROBOT_ART;

/**
 * Khung các màn "cửa vào" của app học sinh (Figma V3-01 tới V3-06, V3-15): nền navy phẳng có hai vạch xiên của logo, trên là
 * trung tâm (hoặc nút quay lại và tên màn), giữa là hình (robot, hành tinh) kèm lời nói, dưới là thẻ trắng chứa form. Điện
 * thoại: thẻ dính đáy; máy tính: một cột giữa rộng 480px. Phủ cả màn hình (`fixed`), kể cả khi nằm trong khung có thanh
 * điều hướng: trước khi đăng nhập không có gì để điều hướng.
 */
export function NightShell({
  center,
  title,
  backHref,
  backLabel,
  art,
  bubble,
  hero,
  children,
}: {
  center: { name: string; logoUrl: string | null };
  title?: string;
  backHref?: string;
  backLabel?: string;
  /** Hình giữa màn; mặc định robot vẫy tay. */
  art?: { src: string; width: number; height: number; className?: string };
  bubble?: ReactNode;
  /** Chữ lớn trên nền navy dưới hình (V3-06 "Mở khoá thành công!"). */
  hero?: ReactNode;
  children: ReactNode;
}) {
  const t = useTranslations('student.hub');
  const brand = useStudentBrand();
  // Linh vật của trung tâm (C4) thay robot Moov khi màn không tự đặt hình riêng (V3-06 "Mở khoá thành công" có hình riêng).
  const shown = art ?? mascotArt(brand.mascot) ?? WAVE_ART;
  return (
    <div className="fixed inset-0 z-40 overflow-y-auto overscroll-contain bg-site-navy text-white">
      <div aria-hidden="true" className="pointer-events-none fixed inset-y-0 right-[8%] w-24 -skew-x-[22deg] bg-white/5" />
      <div aria-hidden="true" className="pointer-events-none fixed inset-y-0 right-[22%] w-10 -skew-x-[22deg] bg-white/5" />
      <div className="relative mx-auto flex min-h-full w-full max-w-[480px] flex-col px-4 pt-[max(env(safe-area-inset-top),1rem)]">
        <div className="flex items-center gap-3">
          {backHref ? (
            <Link href={backHref} aria-label={backLabel} className={`grid size-11 shrink-0 place-items-center rounded-xl bg-white/12 ${FOCUS_LIGHT}`}>
              <ArrowLeftIcon size={22} />
            </Link>
          ) : null}
          {title ? (
            <p className="font-display text-xl font-bold">{title}</p>
          ) : (
            <div className="flex min-w-0 items-center gap-3">
              <CenterAvatar name={center.name} logoUrl={center.logoUrl} size={48} />
              <div className="min-w-0">
                <p className="truncate font-display text-lg font-bold">{center.name}</p>
                {brand.hideMoovBadge ? null : <p className="text-sm text-site-sky-text">{t('runsOnMoov')}</p>}
              </div>
            </div>
          )}
        </div>
        <div className="relative flex min-h-[180px] flex-1 items-end justify-center py-4">
          <img src={shown.src} alt="" width={shown.width} height={shown.height} className={shown.className ?? 'h-[170px] w-auto'} />
          {bubble ? (
            <div className="absolute top-4 right-0 max-w-[60%] rounded-2xl bg-white px-4 py-3 font-display text-[15px] leading-snug font-semibold text-site-ink shadow-[var(--site-drop)]">
              {bubble}
            </div>
          ) : null}
        </div>
        {hero ? <div className="pb-5 text-center">{hero}</div> : null}
        <div className="-mx-4 rounded-t-[calc(28px*var(--tenant-radius-scale,1))] bg-white px-5 pt-6 pb-[max(env(safe-area-inset-bottom),1.5rem)] text-site-ink sm:mx-0 sm:mb-8 sm:rounded-[calc(28px*var(--tenant-radius-scale,1))]">
          {children}
        </div>
      </div>
    </div>
  );
}
