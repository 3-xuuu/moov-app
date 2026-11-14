import { StudentCourseScreen } from '@/features/center-admin/ui/students/StudentCourseScreen';

type Props = { params: Promise<{ studentId: string; courseId: string }> };

/** Một học sinh trong một khoá (Figma V5-11): tiến độ, điểm đề thi, reset thiết bị. */
export default async function StudentCoursePage({ params }: Props) {
  const { studentId, courseId } = await params;
  return <StudentCourseScreen studentId={studentId} courseId={courseId} />;
}
