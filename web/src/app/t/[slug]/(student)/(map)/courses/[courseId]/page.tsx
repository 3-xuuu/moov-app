import { CourseMap } from '@/features/student/ui/map/CourseMap';

type Props = { params: Promise<{ courseId: string }> };

/**
 * <slug>.app.moovpark.com/courses/<id>: bản đồ khoá học (Figma V1-03, V3-08), tràn màn hình nên nằm ở nhóm `(map)`, không có
 * thanh gọn của `(plain)`. Dữ liệu cần đăng nhập nên lấy ở trình duyệt (AGENTS.md, mục Dữ liệu).
 */
export default async function CoursePage({ params }: Props) {
  const { courseId } = await params;
  return <CourseMap courseId={courseId} />;
}
