import { CourseIntroScreen } from '@/features/center-admin/ui/studio/CourseIntroScreen';

export default async function CourseIntroPage({ params }: { params: Promise<{ courseId: string }> }) {
  const { courseId } = await params;
  return <CourseIntroScreen courseId={courseId} />;
}
