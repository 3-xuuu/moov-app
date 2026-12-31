'use client';

import { useMutation, useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type StudentRow = components['schemas']['StudentRow'];
export type StudentCourseDetail = components['schemas']['StudentCourseDetail'];
export type ExamAttempt = components['schemas']['ExamAttempt'];
export type ExamAttemptDetail = components['schemas']['ExamAttemptDetail'];
export type ExportJob = components['schemas']['ExportJob'];
type StudentPage = components['schemas']['PageResponseStudentRow'];

export type StatusFilter = 'ALL' | 'ACTIVE' | 'EXPIRED';

const REPORTS_KEY = ['admin', 'reports'] as const;
export const PAGE_SIZE = 25;

/** Danh sách lượt học (một học sinh trong một khoá), hạn xa nhất trước (`GET /api/admin/reports/students`). */
export function useStudentRows(courseId: string | null, status: StatusFilter, page: number) {
  return useQuery({
    queryKey: [...REPORTS_KEY, 'students', courseId ?? 'all', status, page],
    queryFn: () => api.get<StudentPage>('/api/admin/reports/students', { ...(courseId ? { courseId } : {}), status, page, size: PAGE_SIZE }),
    placeholderData: (previous) => previous,
  });
}

export function useStudentCourse(studentId: string, courseId: string) {
  return useQuery({
    queryKey: [...REPORTS_KEY, 'student', studentId, courseId],
    queryFn: () => api.get<StudentCourseDetail>(`/api/admin/reports/students/${studentId}/courses/${courseId}`),
  });
}

/** Một lần thi đã nộp: kết quả từng bài và bài viết. Chỉ tải khi mở (bài viết có thể dài). */
export function useExamAttempt(attemptId: string, enabled: boolean) {
  return useQuery({
    queryKey: [...REPORTS_KEY, 'exam', attemptId],
    queryFn: () => api.get<ExamAttemptDetail>(`/api/admin/reports/exam-attempts/${attemptId}`),
    enabled,
  });
}

/**
 * Xuất Excel bằng job nền (api B6b): tạo job rồi hỏi lại mỗi 2 giây tới khi xong hay lỗi. Job DONE có `downloadUrl` ký sống 10
 * phút: đọc lại job là có URL mới.
 */
export function useExportJob(jobId: string | null) {
  return useQuery({
    queryKey: [...REPORTS_KEY, 'export', jobId],
    queryFn: () => api.get<ExportJob>(`/api/admin/reports/exports/${jobId}`),
    enabled: jobId !== null,
    refetchInterval: (query) => (query.state.data?.status === 'PENDING' || query.state.data?.status === 'RUNNING' ? 2000 : false),
  });
}

export function useRequestExport() {
  return useMutation({
    mutationFn: (body: { courseId: string | null; filter: StatusFilter }) => api.post<ExportJob>('/api/admin/reports/exports', body),
  });
}

/**
 * Reset thiết bị (TEACHER): xoá mọi máy đang dùng của học sinh, không tính vào lượt tự xoá của em (api B10). Không làm mới
 * báo cáo: reset không đổi tiến độ hay điểm, tải lại các câu báo cáo chỉ tốn CPU của VM.
 */
export function useResetDevices(studentId: string) {
  return useMutation({
    mutationFn: () => api.post<components['schemas']['ResetResult']>(`/api/admin/students/${studentId}/devices/reset`),
  });
}


/**
 * Đặt lại mật khẩu cho bé chưa có email bố mẹ (TEACHER, Nhóm 19). Mỗi lần gọi sinh mật khẩu tạm MỚI, nên mất câu trả lời rồi bấm lại là thấy số mới nhất. `gcTime: 0`: mật khẩu
 * tạm không nằm lại trong cache sau khi đóng hộp.
 */
export function useResetLogin(studentId: string) {
  return useMutation({
    mutationFn: () => api.post<components['schemas']['LoginReset']>(`/api/admin/students/${studentId}/login/reset`),
    gcTime: 0,
    networkMode: 'always',
  });
}
