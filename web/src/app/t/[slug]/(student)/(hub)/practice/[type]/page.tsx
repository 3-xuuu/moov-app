import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import { Suspense } from 'react';
import { getTranslations } from 'next-intl/server';
import { PracticeScreen } from '@/features/student/ui/hub/PracticeScreen';
import { practiceTypeOf } from '@/features/student/ui/hub/practiceTypes';

type Props = { params: Promise<{ type: string }> };

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const type = practiceTypeOf((await params).type);
  if (!type) return {};
  const t = await getTranslations('student.practice');
  return { title: t(`${type}.title`) };
}

/** Luyện nói (`/practice/speaking`) và Luyện viết (`/practice/writing`) (C6). Loại khác thì 404. Dữ liệu lấy ở trình duyệt. */
export default async function StudentPracticePage({ params }: Props) {
  const type = practiceTypeOf((await params).type);
  if (!type) notFound();
  // `PracticeScreen` đọc `?system=` bằng `useSearchParams`, nên cần Suspense.
  return (
    <Suspense>
      <PracticeScreen type={type} />
    </Suspense>
  );
}
