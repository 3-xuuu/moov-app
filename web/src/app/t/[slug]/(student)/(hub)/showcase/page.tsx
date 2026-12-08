import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ShowcaseScreen } from '@/features/student/ui/showcase/ShowcaseScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('showcase.student');
  return { title: t('title') };
}

/** Phòng trưng bày (Nhóm 10, G2): tác phẩm đã duyệt của trung tâm. Dữ liệu lấy ở trình duyệt. */
export default function StudentShowcasePage() {
  return <ShowcaseScreen />;
}
