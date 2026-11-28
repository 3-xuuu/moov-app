import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import { getTranslations } from 'next-intl/server';
import { MeScreen } from '@/features/student/ui/hub/MeScreen';
import { getPublicCenter } from '@/shared/api/server';

type Props = { params: Promise<{ slug: string }> };

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.me');
  return { title: t('title') };
}

/** Menu "Em" của app học sinh (V3-17). */
export default async function StudentMePage({ params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  return <MeScreen center={{ name: center.appName ?? center.name ?? slug, logoUrl: center.logoUrl ?? null }} />;
}
