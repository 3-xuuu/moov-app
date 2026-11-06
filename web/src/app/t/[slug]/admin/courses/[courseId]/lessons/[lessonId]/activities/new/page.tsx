import { ActivityEditorScreen } from '@/features/activities/editor/ActivityEditorScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }>; searchParams: Promise<{ type?: string | string[] }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/lessons/<bài học>/activities/new?type=MCQ: thêm bài tập vào bài học. */
export default async function NewActivityPage({ params, searchParams }: Props) {
  const { courseId, lessonId } = await params;
  const { type } = await searchParams;
  return <ActivityEditorScreen mode="new" courseId={courseId} lessonId={lessonId} type={typeof type === 'string' ? type : ''} />;
}
