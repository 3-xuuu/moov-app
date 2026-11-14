import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { AdminGate } from '@/features/center-admin/ui/AdminGate';
import { getPublicCenter } from '@/shared/api/server';
import { ADMIN_FONTS } from '@/shared/fontInter';

type Props = { children: ReactNode; params: Promise<{ slug: string }> };

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  const t = await getTranslations('centerAdmin');
  return { title: center ? t('metaTitle', { name: center.appName ?? slug }) : 'Moov App', robots: { index: false } };
}

/**
 * Khu quản trị của trung tâm. Dùng màu Moov như Figma v3 (`admin-scope`), không dùng màu chính của trung tâm: màu đó chỉ
 * hiện ở logo và ở khung xem trước của màn Thương hiệu (tự đặt `--brand` của nó).
 */
export default async function CenterAdminLayout({ children, params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();

  return (
    // `.admin-scope` (globals.css) đổi token sang bộ Figma v3 của quản trị; font Inter của bộ đó (ADMIN_FONTS).
    <div className={`${ADMIN_FONTS} admin-scope font-body`}>
      <AdminGate center={{ slug, name: center.appName ?? center.name ?? slug, logoUrl: center.logoUrl }}>{children}</AdminGate>
    </div>
  );
}
