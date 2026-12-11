import { AiExamScreen } from '@/features/center-admin/ui/studio/ai/AiExamScreen';

type Props = { params: Promise<{ courseId: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/ai-exam: AI tạo trọn một đề thi vào khoá (`?job=` là job đang xem). */
export default async function AiExamPage({ params }: Props) {
  const { courseId } = await params;
  return <AiExamScreen courseId={courseId} />;
}
