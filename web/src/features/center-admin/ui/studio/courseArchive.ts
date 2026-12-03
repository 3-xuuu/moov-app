import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import { courseKey } from './courseTree';

/** Khoá của mọi danh sách khoá (`CoursesScreen.COURSES_KEY`): lưu trữ, khôi phục, xoá làm mới cả danh sách chính, mục "đã lưu trữ" và form chọn khoá. */
const COURSES_LIST_KEY = ['admin', 'courses'] as const;

/**
 * Lưu trữ, khôi phục và xoá hẳn khoá của trung tâm (chỉ chủ trung tâm; api trả 204). Lưu trữ và khôi phục tải lại cây khoá để màn Studio đổi
 * sang (hay khỏi) chế độ chỉ xem; xoá hẳn chỉ làm mới các danh sách (khoá không còn nữa).
 */
export function useCourseArchive(courseId: string) {
  const queryClient = useQueryClient();
  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: COURSES_LIST_KEY });
    void queryClient.invalidateQueries({ queryKey: ['admin', 'overview'] });
  };
  const archive = useMutation({
    mutationFn: () => api.post<void>(`/api/admin/courses/${courseId}/archive`),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
      refresh();
    },
  });
  const restore = useMutation({
    mutationFn: () => api.post<void>(`/api/admin/courses/${courseId}/restore`),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
      refresh();
    },
  });
  const remove = useMutation({
    mutationFn: () => api.del<void>(`/api/admin/courses/${courseId}`),
    // Chỉ làm mới các danh sách: cây của khoá vừa xoá không tải lại nữa (màn chuyển sang danh sách ngay sau đó).
    onSuccess: refresh,
  });
  return { archive, restore, remove };
}
