import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { VocabScreen } from '@/features/student/ui/hub/VocabScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.vocab');
  return { title: t('title') };
}

/** Sổ tay từ vựng (Figma V2-05). Dữ liệu lấy ở trình duyệt. */
export default function StudentVocabPage() {
  return <VocabScreen />;
}
