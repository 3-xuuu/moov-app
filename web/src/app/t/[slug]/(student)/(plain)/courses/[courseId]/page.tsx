import { CourseScreen } from '@/features/student/ui/CourseScreen';

type Props = { params: Promise<{ courseId: string }> };

/** <slug>.app.moovpark.com/courses/<id>: sườn khoá học kèm tiến độ. Dữ liệu cần đăng nhập nên lấy ở trình duyệt (AGENTS.md, mục Dữ liệu). */
export default async function CoursePage({ params }: Props) {
  const { courseId } = await params;
  return <CourseScreen courseId={courseId} />;
}
