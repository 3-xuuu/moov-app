import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import { getTranslations } from 'next-intl/server';
import { FreeProjectScreen } from '@/features/student/ui/showcase/FreeProjectScreen';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('showcase.student');
  return { title: t('tabFree') };
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Xem và chạy thử một dự án tự do (bản remix) của em. Id không phải UUID là 404 ngay (id đi thẳng vào đường dẫn api). */
export default async function StudentFreeProjectPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  if (!UUID.test(id)) notFound();
  return <FreeProjectScreen id={id} />;
}
