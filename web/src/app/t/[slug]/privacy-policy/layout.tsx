import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { getPublicCenter } from '@/shared/api/server';

/** Kiểm trung tâm ở layout: `notFound()` ở đây ra `t/[slug]/not-found.tsx` ("không có trung tâm"), còn của trang thì ra `not-found.tsx` bên cạnh. */
export default async function PrivacyPolicyLayout({ children, params }: { children: ReactNode; params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  if (!(await getPublicCenter(slug))) notFound();
  return children;
}
