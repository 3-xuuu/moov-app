import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { LeaderboardScreen } from '@/features/student/ui/hub/LeaderboardScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.leaderboard');
  return { title: t('title') };
}

/** Bảng xếp hạng tuần của app học sinh (Figma V2-02). Dữ liệu lấy ở trình duyệt. */
export default function StudentLeaderboardPage() {
  return <LeaderboardScreen />;
}
