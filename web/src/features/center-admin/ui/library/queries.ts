'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { COURSES_KEY } from '../CoursesScreen';

export type LibraryCourse = components['schemas']['LibraryCourse'];
export type LibraryCourseDetail = components['schemas']['LibraryCourseDetail'];
export type DeliveredLesson = components['schemas']['DeliveredLesson'];
type LibraryPage = components['schemas']['PageResponseLibraryCourse'];

export const LIBRARY_KEY = ['admin', 'library'] as const;

/** Kho có ít khoá (Moov soạn): một trang 100 là đủ, không phân trang ở giao diện. */
export function useLibrary() {
  return useQuery({ queryKey: [...LIBRARY_KEY, 'list'], queryFn: () => api.get<LibraryPage>('/api/admin/library', { size: 100 }) });
}

export function useLibraryCourse(courseId: string) {
  return useQuery({ queryKey: [...LIBRARY_KEY, 'course', courseId], queryFn: () => api.get<LibraryCourseDetail>(`/api/admin/library/${courseId}`) });
}

/** Bài học xem trước: đã bỏ đáp án, như học sinh thấy (api `previewLesson`). */
export function useLibraryLesson(courseId: string, lessonId: string) {
  return useQuery({
    queryKey: [...LIBRARY_KEY, 'lesson', courseId, lessonId],
    queryFn: () => api.get<DeliveredLesson>(`/api/admin/library/${courseId}/lessons/${lessonId}`),
  });
}

/**
 * Thêm vào app và gỡ khỏi app (chỉ OWNER; api kiểm tra lại). Xong thì tải lại kho và danh sách khoá học (form tạo lô mã đọc
 * khoá kho đã thêm từ đó).
 */
export function useLibraryMembership(courseId: string) {
  const queryClient = useQueryClient();
  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: LIBRARY_KEY });
    void queryClient.invalidateQueries({ queryKey: COURSES_KEY });
  };
  const add = useMutation({ mutationFn: () => api.post<LibraryCourse>(`/api/admin/library/${courseId}/add`), onSuccess: refresh });
  const remove = useMutation({ mutationFn: () => api.del<void>(`/api/admin/library/${courseId}`), onSuccess: refresh });
  return { add, remove };
}
