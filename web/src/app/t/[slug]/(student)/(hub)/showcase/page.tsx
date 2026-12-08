import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { ShowcaseScreen } from '@/features/student/ui/showcase/ShowcaseScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('showcase.student');
  return { title: t('title') };
}

/** Phòng trưng bày (Nhóm 10, G2): tác phẩm đã duyệt của trung tâm. Dữ liệu lấy ở trình duyệt. `?tab=free` mở thẳng tab "Dự án tự do" (G3: quay về từ một dự án tự do). */
export default async function StudentShowcasePage({ searchParams }: { searchParams: Promise<{ tab?: string }> }) {
  const { tab } = await searchParams;
  return <ShowcaseScreen initialView={tab === 'free' ? 'free' : 'all'} />;
}
