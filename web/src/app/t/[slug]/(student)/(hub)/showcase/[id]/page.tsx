import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import { getTranslations } from 'next-intl/server';
import { ShowcasePlayScreen } from '@/features/student/ui/showcase/ShowcasePlayScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('showcase.student');
  return { title: t('title') };
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Xem và chơi một tác phẩm của phòng trưng bày. Id không phải UUID là 404 ngay (id đi thẳng vào đường dẫn api). */
export default async function StudentShowcaseItemPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  if (!UUID.test(id)) notFound();
  return <ShowcasePlayScreen id={id} />;
}
