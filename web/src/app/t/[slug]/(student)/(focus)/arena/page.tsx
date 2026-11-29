import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { Suspense } from 'react';
import { ArenaLobby } from '@/features/student/ui/arena/ArenaLobby';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.arena');
  return { title: t('title') };
}

/** Sảnh Đấu trường (Figma V2-10). Dữ liệu lấy ở trình duyệt. Suspense vì sảnh đọc `?again=1` (useSearchParams). */
export default function StudentArenaPage() {
  return (
    <Suspense>
      <ArenaLobby />
    </Suspense>
  );
}
