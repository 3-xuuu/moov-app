import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ArenaMatch } from '@/features/student/ui/arena/ArenaMatch';

type Props = { params: Promise<{ id: string }> };

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.arena');
  return { title: t('title') };
}

/** Một trận Đấu trường (Figma V2-11 đến V2-13): luồng SSE, trong trận, kết quả. Id trận là của một trận em là người chơi; không thì api trả 404. */
export default async function StudentArenaMatchPage({ params }: Props) {
  const { id } = await params;
  return <ArenaMatch matchId={id} />;
}
