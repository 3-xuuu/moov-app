import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ProfileScreen } from '@/features/student/ui/hub/ProfileScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.profile');
  return { title: t('title') };
}

/** Hồ sơ của em (Figma V2-03): biệt danh, số liệu, huy hiệu. Dữ liệu lấy ở trình duyệt. */
export default function StudentProfilePage() {
  return <ProfileScreen />;
}
