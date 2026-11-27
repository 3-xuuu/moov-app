import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ParentScreen } from '@/features/student/ui/hub/ParentScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.parent');
  return { title: t('title') };
}

/** Chế độ phụ huynh (Figma V4-01 đến V4-05): PIN, tổng quan học tập, cài đặt cho con. Dữ liệu lấy ở trình duyệt, sau khi mở khoá. */
export default function StudentParentPage() {
  return <ParentScreen />;
}
