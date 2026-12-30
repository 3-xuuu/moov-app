import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { Suspense } from 'react';
import { ExamsScreen } from '@/features/student/ui/hub/ExamsScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.exams');
  return { title: t('title') };
}

/** Phòng thi: danh sách đề của em, chia theo thử thách chặng, thi thử, thi chứng chỉ. Dữ liệu lấy ở trình duyệt; Suspense vì màn đọc {@code ?type=}. */
export default function StudentExamsPage() {
  return (
    <Suspense>
      <ExamsScreen />
    </Suspense>
  );
}
