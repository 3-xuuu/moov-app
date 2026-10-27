import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { notFound } from 'next/navigation';
import type { CSSProperties, ReactNode } from 'react';
import { AdminGate } from '@/features/center-admin/ui/AdminGate';
import { getPublicCenter, safeColor } from '@/shared/api/server';

type Props = { children: ReactNode; params: Promise<{ slug: string }> };

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  const t = await getTranslations('centerAdmin');
  return { title: center ? t('metaTitle', { name: center.appName ?? slug }) : 'Moov App', robots: { index: false } };
}

/**
 * Khu quản trị của trung tâm. Màu chính của trung tâm đặt bằng CSS variable --brand (AGENTS.md, mục Giao diện); cả
 * thang màu của giao diện tính lại từ nó ở phần tử có data-brand (globals.css).
 */
export default async function CenterAdminLayout({ children, params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();

  const brand = safeColor(center.primaryColor);
  const style: CSSProperties & { '--brand'?: string } = brand ? { '--brand': brand } : {};

  return (
    <div data-brand="" style={style}>
      <AdminGate center={{ slug, name: center.appName ?? center.name ?? slug, logoUrl: center.logoUrl }}>{children}</AdminGate>
    </div>
  );
}
