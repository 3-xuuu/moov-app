import { AiCourseScreen } from '@/features/center-admin/ui/studio/ai/AiCourseScreen';

type Props = { params: Promise<{ courseId: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/ai: AI soạn tiếp chương hay bài học vào khoá đã có (`?job=` là job đang xem). */
export default async function AiAppendPage({ params }: Props) {
  const { courseId } = await params;
  return <AiCourseScreen courseId={courseId} />;
}
