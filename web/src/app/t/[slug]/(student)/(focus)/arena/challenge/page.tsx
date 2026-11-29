import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ArenaChallenge } from '@/features/student/ui/arena/ArenaChallenge';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.arena.challenge');
  return { title: t('title') };
}

/** Thách đấu một bạn bằng mã (Figma V2-18, nửa trái). Dữ liệu lấy ở trình duyệt. */
export default function StudentArenaChallengePage() {
  return <ArenaChallenge />;
}
