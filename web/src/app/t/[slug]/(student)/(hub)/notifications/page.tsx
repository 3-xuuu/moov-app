import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { NotificationsScreen } from '@/features/student/ui/hub/NotificationsScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.notifications');
  return { title: t('title') };
}

/** Thông báo và lịch sử học (Figma V2-06). Dữ liệu lấy ở trình duyệt. */
export default function StudentNotificationsPage() {
  return <NotificationsScreen />;
}
