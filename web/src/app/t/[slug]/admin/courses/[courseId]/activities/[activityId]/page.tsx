import { ActivityEditorScreen } from '@/features/activities/editor/ActivityEditorScreen';

type Props = { params: Promise<{ courseId: string; activityId: string }> };

/** <slug>.app.moovpark.com/admin/courses/<khoá>/activities/<bài tập>: sửa một bài tập. */
export default async function EditActivityPage({ params }: Props) {
  const { courseId, activityId } = await params;
  return <ActivityEditorScreen mode="edit" courseId={courseId} activityId={activityId} />;
}
