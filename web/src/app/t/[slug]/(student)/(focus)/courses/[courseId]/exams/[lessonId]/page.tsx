import { ExamScreen } from '@/features/student/ui/exam/ExamScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }> };

/** <slug>.app.moovpark.com/courses/<id>/exams/<bài thi>: phòng thi (Figma V1-15 tới V1-17). Dữ liệu lấy ở trình duyệt. */
export default async function ExamPage({ params }: Props) {
  const { courseId, lessonId } = await params;
  return <ExamScreen courseId={courseId} lessonId={lessonId} />;
}
