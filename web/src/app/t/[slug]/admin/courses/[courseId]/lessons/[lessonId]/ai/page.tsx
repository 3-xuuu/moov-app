import { AiGenerateScreen } from '@/features/center-admin/ui/studio/ai/AiGenerateScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/lessons/<bài học>/ai: tạo bài học bằng AI (V6-04; `?job=` là job đang xem). */
export default async function AiGeneratePage({ params }: Props) {
  const { courseId, lessonId } = await params;
  return <AiGenerateScreen courseId={courseId} lessonId={lessonId} />;
}
