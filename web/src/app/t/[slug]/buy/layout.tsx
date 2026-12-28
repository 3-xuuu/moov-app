import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { getPublicCenter, legalLinks } from '@/shared/api/server';
import { CenterPublicShell } from '@/shared/ui/CenterPublicShell';
import { LegalLinksProvider } from '@/shared/ui/LegalLinks';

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
  const legal = await legalLinks(center);
  return (
    <CenterPublicShell center={center}>
      <LegalLinksProvider value={legal}>{children}</LegalLinksProvider>
    </CenterPublicShell>
  );
}
