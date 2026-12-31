import type { Metadata, Viewport } from 'next';
import { notFound } from 'next/navigation';
import type { CSSProperties, ReactNode } from 'react';
import { getPublicCenter, legalLinks, safeColor } from '@/shared/api/server';
import { LegalLinksProvider } from '@/shared/ui/LegalLinks';
import { SfxRuntime } from '@/features/student/ui/fx/SfxRuntime';
import { PwaRuntime } from '@/features/student/ui/pwa/PwaRuntime';
import { OfflineRuntime } from '@/features/student/offline/OfflineRuntime';
import { ReferralClaimer } from '@/features/student/ui/ReferralClaimer';
import { StudentBrandProvider } from '@/features/student/ui/brandContext';
import { PasswordGate } from '@/features/student/ui/child/PasswordGate';
import { layoutOf } from '@/shared/appLayout';
import { brandVars, parseNodeShape, usableBackground } from '@/shared/brand';
import { BRAND_FONTS } from '@/shared/fonts';
import { tenantFont } from '@/shared/tenantFonts';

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

/**
 * Màu thanh trình duyệt và thanh trạng thái theo thương hiệu (C4): màu chính của trung tâm nếu có, không thì xanh nhạt của Moov. Cùng nguồn với `theme_color` của
 * manifest (`app/manifest.webmanifest/route.ts`).
 */
export async function generateViewport({ params }: Props): Promise<Viewport> {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  return { themeColor: safeColor(center?.primaryColor) ?? '#f2f6fb' };
}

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
  const font = tenantFont(center.font);
  // Màu, bo góc và font trung tâm chọn đi vào CSS variable `--tenant-*`; `.kid-scope` (globals.css) đọc chúng và lấy màu Moov khi thiếu. `--brand` còn cho các phần dùng thang accent cũ.
  const style: CSSProperties & Record<string, string> = {
    ...(brand ? { '--brand': brand } : {}),
    ...brandVars(center),
    ...(font ? { '--font-tenant': `var(${font.cssVar})` } : {}),
  };
  const background = usableBackground(center.backgroundColor);
  const legal = await legalLinks(center);

  return (
    <div
      data-brand=""
      data-font={font ? center.font : undefined}
      data-tenant-bg={background ? '' : undefined}
      style={style}
      className={`${BRAND_FONTS} ${font?.className ?? ''} kid-scope min-h-dvh overscroll-y-contain bg-[var(--tenant-bg,var(--site-paper))] pb-[env(safe-area-inset-bottom)] font-body text-site-text`}
    >
      <StudentBrandProvider value={{ centerName: center.appName ?? center.name ?? slug, coverUrl: center.coverUrl ?? null, greeting: center.greeting ?? null, mascot: center.mascot ?? null, hideMoovBadge: center.hideMoovBadge === true, nodeShape: parseNodeShape(center.mapNodeShape), nodeColor: safeColor(center.mapNodeColor) ?? null, layout: layoutOf(center.appLayout) }}>
        <PwaRuntime />
        <SfxRuntime />
        <ReferralClaimer />
        <OfflineRuntime />
        {/* Mật khẩu tạm của thầy cô: chặn mọi màn học sinh cho tới khi em đặt mật khẩu mới (Nhóm 19). */}
        <LegalLinksProvider value={legal}>
          <PasswordGate center={{ name: center.appName ?? center.name ?? slug, logoUrl: center.logoUrl ?? null }}>{children}</PasswordGate>
        </LegalLinksProvider>
      </StudentBrandProvider>
    </div>
  );
}
