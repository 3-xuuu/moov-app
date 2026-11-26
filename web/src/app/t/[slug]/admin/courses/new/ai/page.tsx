import { AiCourseScreen } from '@/features/center-admin/ui/studio/ai/AiCourseScreen';

/**
 * <slug>.app.moovpark.com/admin/courses/new/ai: tạo cả khoá bằng AI (V6-01; `?job=` là job đang xem). Đoạn tĩnh `new` ưu tiên hơn `[courseId]`,
 * và nằm dưới /admin/courses để mục "Khoá học" của thanh bên vẫn sáng.
 */
export default function AiCoursePage() {
  return <AiCourseScreen />;
}
