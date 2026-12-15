import { LessonReviewScreen } from '@/features/student/ui/review/LessonReviewScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }> };

/** <slug>.app.moovpark.com/courses/<id>/lessons/<id>/review: xem lại bài đã làm. Dữ liệu lấy ở trình duyệt, SSR chỉ dựng vỏ. */
export default async function LessonReviewPage({ params }: Props) {
  const { courseId, lessonId } = await params;
  return <LessonReviewScreen courseId={courseId} lessonId={lessonId} />;
}
