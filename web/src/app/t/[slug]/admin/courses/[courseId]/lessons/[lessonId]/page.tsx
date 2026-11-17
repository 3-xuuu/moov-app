import { LessonEditorScreen } from '@/features/center-admin/ui/studio/lesson/LessonEditorScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/lessons/<bài học>: trình soạn bài học 3 cột (`?activity=` chọn bài tập). */
export default async function LessonEditorPage({ params }: Props) {
  const { courseId, lessonId } = await params;
  return <LessonEditorScreen courseId={courseId} lessonId={lessonId} />;
}
