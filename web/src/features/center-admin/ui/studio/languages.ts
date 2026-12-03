import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import { courseKey, type CourseTree } from './courseTree';

/** Ngôn ngữ một khoá có thể có (api: `en|vi`). Ngôn ngữ đầu của `CourseTree.languages` là ngôn ngữ gốc. */
export type CourseLanguage = 'vi' | 'en';
export const COURSE_LANGUAGES: CourseLanguage[] = ['vi', 'en'];

export type NodeText = { id: string; baseTitle: string; title: string | null };
export type ActivityStatus = { id: string; lessonId: string; type: string; baseTitle: string; title: string | null; status: 'MISSING' | 'STALE' | 'TRANSLATED' };
/** Chữ của khoá ở một ngôn ngữ thêm (`GET /texts/{lang}`): `title`/`description` null là chưa dịch, app phát chữ gốc. */
export type TextsView = {
  language: string;
  baseLanguage: string;
  baseTitle: string;
  baseDescription: string | null;
  title: string | null;
  description: string | null;
  modules: NodeText[];
  lessons: NodeText[];
  activities: ActivityStatus[];
};
export type ActivityText = { id: string; type: string; title: string; content: unknown; status: ActivityStatus['status']; baseTitle: string };

export const textsKey = (courseId: string, lang: string) => ['admin', 'course', courseId, 'texts', lang] as const;
export const activityTextKey = (courseId: string, activityId: string, lang: string) => ['admin', 'course', courseId, 'texts', lang, 'activity', activityId] as const;

export function useTexts(courseId: string, lang: string) {
  return useQuery({ queryKey: textsKey(courseId, lang), queryFn: () => api.get<TextsView>(`/api/admin/courses/${courseId}/texts/${lang}`) });
}

export function usePutTitles(courseId: string, lang: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: { title: string; description: string; modules: { id: string; title: string }[]; lessons: { id: string; title: string }[] }) =>
      api.put<TextsView>(`/api/admin/courses/${courseId}/texts/${lang}`, body),
    onSuccess: (view) => {
      queryClient.setQueryData(textsKey(courseId, lang), view);
      void queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
    },
  });
}

/** Bản của một bài ở ngôn ngữ thêm: bản dịch nếu có, không thì bản sao bài gốc (MISSING) để dịch tại chỗ. `staleTime: 0`: luôn đọc lại khi mở bài. */
export function useActivityText(courseId: string, activityId: string, lang: string) {
  return useQuery({
    queryKey: activityTextKey(courseId, activityId, lang),
    queryFn: () => api.get<ActivityText>(`/api/admin/courses/${courseId}/activities/${activityId}/texts/${lang}`),
    staleTime: 0,
    gcTime: 0,
  });
}

export function usePutActivityText(courseId: string, activityId: string, lang: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: { title: string; content: Record<string, unknown> }) => api.put<ActivityText>(`/api/admin/courses/${courseId}/activities/${activityId}/texts/${lang}`, body),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: textsKey(courseId, lang) });
      void queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
    },
  });
}

/** "AI dịch tên": dịch ngay các ô tên còn trống (tên khoá, mô tả, chương, bài học); không đụng ô giáo viên đã dịch. `remaining` là số ô còn trống sau lần dịch. */
export type TitlesTranslated = { translated: number; remaining: number };
export function useTranslateTitles(courseId: string, lang: string) {
  const queryClient = useQueryClient();
  return useMutation({
    // Đọc lại chữ ngay sau khi AI ghi và trả kèm `view`: form điền ô trống từ bản MỚI này, không phải đợi refetch (bản trong cache lúc đó còn cũ).
    mutationFn: async () => {
      const result = await api.post<TitlesTranslated>('/api/admin/ai/translate-titles', { courseId, language: lang });
      const view = await api.get<TextsView>(`/api/admin/courses/${courseId}/texts/${lang}`);
      queryClient.setQueryData(textsKey(courseId, lang), view);
      void queryClient.invalidateQueries({ queryKey: courseKey(courseId) });
      return { ...result, view };
    },
  });
}

export function useRemoveLanguage(courseId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (lang: string) => api.del<CourseTree>(`/api/admin/courses/${courseId}/languages/${lang}`),
    onSuccess: (tree, lang) => {
      queryClient.setQueryData(courseKey(courseId), tree);
      queryClient.removeQueries({ queryKey: textsKey(courseId, lang) });
    },
  });
}

/** Thêm ngôn ngữ trống (giáo viên tự dịch tay); thêm bằng AI đi qua job dịch. */
export function useAddLanguage(courseId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (language: CourseLanguage) => api.post<CourseTree>(`/api/admin/courses/${courseId}/languages`, { language }),
    onSuccess: (tree) => queryClient.setQueryData(courseKey(courseId), tree),
  });
}
