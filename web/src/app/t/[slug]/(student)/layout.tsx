import type { Metadata, Viewport } from 'next';
import { notFound } from 'next/navigation';
import type { CSSProperties, ReactNode } from 'react';
import { getPublicCenter, safeColor } from '@/shared/api/server';
import { SfxRuntime } from '@/features/student/ui/fx/SfxRuntime';
import { PwaRuntime } from '@/features/student/ui/pwa/PwaRuntime';
import { OfflineRuntime } from '@/features/student/offline/OfflineRuntime';
import { ReferralClaimer } from '@/features/student/ui/ReferralClaimer';
import { BRAND_FONTS } from '@/shared/fonts';

type Props = { children: ReactNode; params: Promise<{ slug: string }> };

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  const name = center?.appName ?? center?.name ?? 'Moov App';
  return {
    title: name,
    // Manifest theo trung tâm (app/manifest.webmanifest/route.ts đọc host). iOS không lấy icon từ manifest: cần
    // apple-touch-icon riêng và appleWebApp (AGENTS.md, mục PWA).
    manifest: '/manifest.webmanifest',
    appleWebApp: { capable: true, title: name, statusBarStyle: 'default' },
    // Metadata của Next gộp theo khoá cấp một: đặt `icons` ở đây là thay cả bộ icon của layout gốc, nên khai đủ cả favicon
    // (icon 192 cắt từ logo) lẫn apple-touch. Trung tâm chưa có logo thì để trống, dùng icon Moov của layout gốc.
    icons:
      center?.icons?.icon192 || center?.icons?.appleTouch180
        ? {
            // Thiếu một trong hai thì giữ icon Moov cho phần đó, không để trống.
            icon: center.icons.icon192 ? [{ url: center.icons.icon192, sizes: '192x192', type: 'image/png' }] : [{ url: '/icon-192.png', sizes: '192x192', type: 'image/png' }],
            apple: { url: center.icons.appleTouch180 ?? '/apple-touch-icon.png', sizes: '180x180' },
          }
        : undefined,
  };
}

export const viewport: Viewport = { themeColor: '#f2f6fb' };

/**
 * Vỏ chung của app học sinh: font Lexend/Inter và màu của bộ Figma v3 (`site-*`, màu logo Moov), màu chính của trung tâm
 * đặt bằng CSS variable --brand (AGENTS.md, mục Giao diện) cho các phần còn dùng thang accent. Chừa safe-area của iPhone
 * (viewportFit cover), chiều cao dùng dvh, và không để kéo màn hình reload giữa lúc làm bài. Thanh trên do từng nhóm route
 * đặt: `(hub)` có thanh điều hướng, `(plain)` (kích hoạt, khoá học, bài học) có thanh gọn.
 */
export default async function StudentLayout({ children, params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();

  const brand = safeColor(center.primaryColor);
  const style: CSSProperties & { '--brand'?: string } = brand ? { '--brand': brand } : {};

  return (
    <div
      data-brand=""
      style={style}
      className={`${BRAND_FONTS} kid-scope min-h-dvh overscroll-y-contain bg-site-paper pb-[env(safe-area-inset-bottom)] font-body text-site-text`}
    >
      <PwaRuntime />
      <SfxRuntime />
      <ReferralClaimer />
      <OfflineRuntime />
      {children}
    </div>
  );
}
