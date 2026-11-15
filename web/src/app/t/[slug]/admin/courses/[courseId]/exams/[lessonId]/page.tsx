import { ExamComposerScreen } from '@/features/center-admin/ui/studio/ExamComposerScreen';

type Props = { params: Promise<{ courseId: string; lessonId: string }>; searchParams: Promise<{ section?: string | string[] }> };

/**
 * <slug>.app.moovpark.com/admin/courses/<khoá>/exams/<bài học>?section=Reading: soạn đề thi (Figma V6-06): giờ làm bài, các phần,
 * câu của từng phần. `section` mở sẵn một phần (màn soạn câu quay về đúng phần vừa lưu).
 */
export default async function ExamComposerPage({ params, searchParams }: Props) {
  const { courseId, lessonId } = await params;
  const { section } = await searchParams;
  // Không có `section` thì mở phần đầu; `section=` rỗng là phần không tên.
  return <ExamComposerScreen courseId={courseId} lessonId={lessonId} initialSection={typeof section === 'string' ? section : null} />;
}
