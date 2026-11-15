import { ActivityEditorScreen } from '@/features/activities/editor/ActivityEditorScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }>; searchParams: Promise<{ type?: string | string[]; section?: string | string[] }> };

/**
 * <slug>.app.moovpark.com/admin/courses/<khoá>/lessons/<bài học>/activities/new?type=MCQ: thêm bài tập vào bài học. Đề thi gửi kèm
 * `section` (phần đang mở ở màn soạn đề) để điền sẵn ô Phần.
 */
export default async function NewActivityPage({ params, searchParams }: Props) {
  const { courseId, lessonId } = await params;
  const { type, section } = await searchParams;
  return (
    <ActivityEditorScreen
      mode="new"
      courseId={courseId}
      lessonId={lessonId}
      type={typeof type === 'string' ? type : ''}
      section={typeof section === 'string' ? section : ''}
    />
  );
}
