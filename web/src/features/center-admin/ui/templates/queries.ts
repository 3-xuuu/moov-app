import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { COURSES_KEY } from '../CoursesScreen';
import type { Outline } from '../studio/ai/aiCourse';

/** Mẫu khoá học (C2, api `TemplateController`): khung trống do Moov soạn, trung tâm dùng để dựng khoá nháp. */
export type TemplateSummary = components['schemas']['TemplateSummary'];
export type TemplateDetail = { summary: TemplateSummary; outline: Outline };

export const TEMPLATES_KEY = ['admin', 'templates'] as const;

export function useTemplates() {
  return useQuery({ queryKey: TEMPLATES_KEY, queryFn: () => api.get<TemplateSummary[]>('/api/admin/templates') });
}

export function useTemplate(id: string) {
  return useQuery({ queryKey: [...TEMPLATES_KEY, id], queryFn: () => api.get<TemplateDetail>(`/api/admin/templates/${id}`) });
}

/** Dựng khoá nháp từ mẫu. Danh sách khoá phải tải lại để thấy khoá mới. */
export function useUseTemplate(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.post<{ courseId: string }>(`/api/admin/templates/${id}/use`),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: COURSES_KEY }),
  });
}
