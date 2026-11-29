import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ExamsScreen } from '@/features/student/ui/hub/ExamsScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.exams');
  return { title: t('title') };
}

/** Phòng thi: danh sách đề của em, nhóm Cambridge và IELTS·TOEIC (Figma V1-15, U16). Dữ liệu lấy ở trình duyệt. */
export default function StudentExamsPage() {
  return <ExamsScreen />;
}
