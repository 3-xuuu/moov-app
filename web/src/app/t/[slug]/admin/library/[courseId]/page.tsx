import { LibraryCourseScreen } from '@/features/center-admin/ui/library/LibraryCourseScreen';

type Props = { params: Promise<{ courseId: string }> };

/** Một khoá trong kho: sườn bài, thêm vào app hay gỡ khỏi app. */
export default async function LibraryCoursePage({ params }: Props) {
  const { courseId } = await params;
  return <LibraryCourseScreen courseId={courseId} />;
}
