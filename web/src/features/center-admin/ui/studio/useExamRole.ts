'use client';

import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import { examConfigKey } from './ExamConfigPanel';

/**
 * Đề của bài học có phải đề thi CHỨNG CHỈ không (Nhóm 11, K5c phần B): chỉ đề đó nhận bài dự án (phần thực hành). Dùng chung khoá truy vấn với `ExamRulesPanel` nên đổi vai trò ở đó cập nhật ngay
 * bảng loại bài. Bài học thường (`enabled` false) không hỏi api.
 */
export function useIsCertExam(courseId: string, lessonId: string, enabled: boolean): boolean {
  const config = useQuery({
    queryKey: examConfigKey(courseId, lessonId),
    queryFn: () => api.get<{ role?: string | null }>(`/api/admin/courses/${courseId}/lessons/${lessonId}/exam-config`),
    enabled,
  });
  return enabled && config.data?.role === 'CERT';
}
