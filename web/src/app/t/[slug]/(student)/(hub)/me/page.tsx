import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { MeScreen } from '@/features/student/ui/hub/MeScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.me');
  return { title: t('title') };
}

/** Menu "Em" của app học sinh (V3-17). */
export default function StudentMePage() {
  return <MeScreen />;
}
