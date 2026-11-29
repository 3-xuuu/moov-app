import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ReferScreen } from '@/features/student/ui/arena/ReferScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('student.refer');
  return { title: t('title') };
}

/** Rủ bạn cùng học (Figma V2-18, nửa phải): link mời và danh sách bạn đã mời. Dữ liệu lấy ở trình duyệt. */
export default function StudentReferPage() {
  return <ReferScreen />;
}
