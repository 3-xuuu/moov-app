import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import type { Outline } from '@/features/center-admin/ui/studio/ai/aiCourse';

/** Mẫu khoá học của Moov admin (C2, api `MoovTemplateController`). Mọi key bắt đầu bằng `'moov-admin'`: một lần invalidate làm mới cả khu. */
export type TemplateSummary = components['schemas']['TemplateSummary'];
export type TemplateDetail = { summary: TemplateSummary; outline: Outline };
export type TemplateDraft = { title: string; description: string | null; world: string; teachingLanguage: string; subject?: string; levels: string[]; outline: Outline };
export type SourceCourse = components['schemas']['TemplateSourceCourse'];
export type World = components['schemas']['World'];

export const TEMPLATES_KEY = ['moov-admin', 'templates'] as const;

export function useTemplateList() {
  return useQuery({ queryKey: TEMPLATES_KEY, queryFn: () => api.get<TemplateSummary[]>('/api/moov-admin/templates'), staleTime: 0 });
}

export function useTemplateDetail(id: string | null) {
  return useQuery({ queryKey: [...TEMPLATES_KEY, id], queryFn: () => api.get<TemplateDetail>(`/api/moov-admin/templates/${id}`), enabled: id != null, staleTime: 0 });
}

export function useSourceCourses() {
  return useQuery({ queryKey: [...TEMPLATES_KEY, 'source-courses'], queryFn: () => api.get<SourceCourse[]>('/api/moov-admin/templates/source-courses'), staleTime: 0 });
}

/** Khung lấy từ một khoá của trung tâm MOOV, chưa lưu. */
export function useCourseDraft(courseId: string | null) {
  return useQuery({
    queryKey: [...TEMPLATES_KEY, 'from-course', courseId],
    queryFn: () => api.get<TemplateDraft>(`/api/moov-admin/templates/from-course/${courseId}`),
    enabled: courseId != null,
    staleTime: 0,
  });
}

export function useWorldList() {
  return useQuery({ queryKey: ['moov-admin', 'worlds'], queryFn: () => api.get<World[]>('/api/moov-admin/worlds'), staleTime: 0 });
}

export function useSaveTemplate(id: string | null) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: TemplateDraft) => (id ? api.put<TemplateDetail>(`/api/moov-admin/templates/${id}`, body) : api.post<TemplateDetail>('/api/moov-admin/templates', body)),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: ['moov-admin'] }),
  });
}

export function useTemplateAction(id: string) {
  const queryClient = useQueryClient();
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['moov-admin'] });
  return {
    publish: useMutation({ mutationFn: () => api.post<TemplateDetail>(`/api/moov-admin/templates/${id}/publish`), onSuccess: refresh }),
    unpublish: useMutation({ mutationFn: () => api.post<TemplateDetail>(`/api/moov-admin/templates/${id}/unpublish`), onSuccess: refresh }),
    remove: useMutation({ mutationFn: () => api.del<void>(`/api/moov-admin/templates/${id}`), onSuccess: refresh }),
  };
}
