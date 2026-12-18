import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { PracticeScreen } from '@/features/student/ui/arena/PracticeScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.arena.practice');
  return { title: t('title') };
}

/** Đấu thực hành: hai bạn cùng làm một bài dự án và đua tiêu chí. Dữ liệu lấy ở trình duyệt. */
export default function StudentArenaPracticePage() {
  return <PracticeScreen />;
}
