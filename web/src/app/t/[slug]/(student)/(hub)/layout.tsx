import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { StudentChrome } from '@/features/student/ui/hub/StudentChrome';
import { getPublicCenter } from '@/shared/api/server';

type Props = { children: ReactNode; params: Promise<{ slug: string }> };

/** Các màn chính của app học sinh (trang chủ, Em): thanh trên kiểu V1-01 trên máy tính, thanh dưới kiểu V3-07 trên điện thoại. */
export default async function HubLayout({ children, params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  return (
    <StudentChrome slug={slug} name={center.appName ?? center.name ?? slug} logoUrl={center.logoUrl ?? null}>
      {children}
    </StudentChrome>
  );
}
