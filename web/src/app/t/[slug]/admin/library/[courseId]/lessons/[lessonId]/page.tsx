import { LibraryLessonScreen } from '@/features/center-admin/ui/library/LibraryLessonScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }> };

/** Xem trước một bài của kho như học sinh thấy (đã bỏ đáp án). */
export default async function LibraryLessonPage({ params }: Props) {
  const { courseId, lessonId } = await params;
  return <LibraryLessonScreen courseId={courseId} lessonId={lessonId} />;
}
