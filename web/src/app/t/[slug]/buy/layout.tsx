import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import type { CSSProperties, ReactNode } from 'react';
import { getPublicCenter, safeColor } from '@/shared/api/server';
import { brandVars, usableBackground } from '@/shared/brand';
import { BRAND_FONTS } from '@/shared/fonts';
import { tenantFont } from '@/shared/tenantFonts';

type Props = { children: ReactNode; params: Promise<{ slug: string }> };

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  const name = center?.appName ?? center?.name ?? 'Moov App';
  return { title: name, robots: { index: false, follow: false }, referrer: 'no-referrer' };
}

/**
 * Cửa hàng khoá cho phụ huynh (Nhóm 11, K3): nằm NGOÀI `(student)` có chủ ý, vì layout đó gắn service worker, chạy offline và dữ liệu của học sinh, còn trang này
 * dành cho người chưa đăng nhập. Cùng thương hiệu của trung tâm (màu, font, tên); không lập chỉ mục và không gửi Referer (URL đơn là id đơn mua).
 */
export default async function BuyLayout({ children, params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  const brand = safeColor(center.primaryColor);
  const font = tenantFont(center.font);
  const style: CSSProperties & Record<string, string> = {
    ...(brand ? { '--brand': brand } : {}),
    ...brandVars(center),
    ...(font ? { '--font-tenant': `var(${font.cssVar})` } : {}),
  };
  const background = usableBackground(center.backgroundColor);
  const name = center.appName ?? center.name ?? '';
  return (
    <div
      data-brand=""
      data-font={font ? center.font : undefined}
      data-tenant-bg={background ? '' : undefined}
      style={style}
      className={`${BRAND_FONTS} ${font?.className ?? ''} kid-scope min-h-dvh bg-[var(--tenant-bg,var(--site-paper))] pb-[env(safe-area-inset-bottom)] text-site-text`}
    >
      <header className="mx-auto flex max-w-[1100px] items-center gap-3 px-4 py-4 sm:px-6">
        {center.logoUrl ? (
          // eslint-disable-next-line @next/next/no-img-element -- logo đã xử lý ở api, URL công khai
          <img src={center.logoUrl} alt="" width={40} height={40} className="size-10 rounded-xl object-contain" />
        ) : null}
        <span className="font-display text-lg font-bold">{name}</span>
      </header>
      <main className="mx-auto max-w-[1100px] px-4 pt-4 pb-16 sm:px-6">{children}</main>
    </div>
  );
}
