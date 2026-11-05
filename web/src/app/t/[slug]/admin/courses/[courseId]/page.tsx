import { CourseStudioScreen } from '@/features/center-admin/ui/studio/CourseStudioScreen';

type Props = { params: Promise<{ courseId: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>: Studio, soạn cây Module > Bài học và xuất bản. */
export default async function CourseStudioPage({ params }: Props) {
  const { courseId } = await params;
  return <CourseStudioScreen courseId={courseId} />;
}
