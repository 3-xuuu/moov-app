import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { getPublicCenter } from '@/shared/api/server';
import { CenterPublicShell } from '@/shared/ui/CenterPublicShell';

/** Không có trung tâm thì `notFound()` ở layout để `t/[slug]/not-found.tsx` nói đúng việc đó; có thì giữ thương hiệu của trung tâm. */
export default async function MissingLayout({ children, params }: { children: ReactNode; params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  return <CenterPublicShell center={center}>{children}</CenterPublicShell>;
}
