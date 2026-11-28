import { notFound } from 'next/navigation';
import { StudentHome } from '@/features/student/ui/StudentHome';
import { getPublicCenter } from '@/shared/api/server';

type Props = { params: Promise<{ slug: string }> };

/** <slug>.app.moovpark.com — trang chủ app học sinh (PWA): học tiếp, thế giới của em, chuỗi ngày, nhập mã (Figma V1-01, V3-07). */
export default async function StudentHomePage({ params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  return <StudentHome slug={slug} centerName={center.appName ?? center.name ?? slug} logoUrl={center.logoUrl ?? null} />;
}
