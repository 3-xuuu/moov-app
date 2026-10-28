import { notFound } from 'next/navigation';
import { StudentHome } from '@/features/student/ui/StudentHome';
import { getPublicCenter } from '@/shared/api/server';

type Props = { params: Promise<{ slug: string }> };

/** <slug>.app.moovpark.com — app học sinh (PWA). Tuần 2: khoá đã kích hoạt, nhập mã, thiết bị. */
export default async function StudentHomePage({ params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  return <StudentHome centerName={center.appName ?? center.name ?? slug} />;
}
