import { CourseOverviewScreen } from '@/features/student/ui/intro/CourseOverview';

export default async function CourseOverviewPage({ params, searchParams }: {
  params: Promise<{ courseId: string }>;
  searchParams: Promise<{ from?: string }>;
}) {
  const [{ courseId }, { from }] = await Promise.all([params, searchParams]);
  return <CourseOverviewScreen courseId={courseId} fromParent={from === 'parent'} />;
}
