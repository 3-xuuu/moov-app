import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { QuestsScreen } from '@/features/student/ui/hub/QuestsScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.quests');
  return { title: t('title') };
}

/** Nhiệm vụ hằng ngày và rương (Figma V2-01). Dữ liệu lấy ở trình duyệt. */
export default function StudentQuestsPage() {
  return <QuestsScreen />;
}
