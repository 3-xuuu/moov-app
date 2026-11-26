import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, api } from '@/shared/api/http';
import { courseKey, type CourseTree } from '../courseTree';

/**
 * AI sinh bài cho Studio (V6-04, api B19). Kiểu viết tay theo `StudioJobService`: schema.d.ts sinh lại cùng lúc api chạy (`npm run gen:api`),
 * khi đó thay các kiểu này bằng `components['schemas']`.
 */
export type AiStatus = { available: boolean; maxItems: number; sourceMaxChars: number; courseMaxActivities?: number };
export type AiDraft = { index: number; type: string; title: string; points: number | null; section: string | null; content: unknown };
export type AiFailure = { index: number; type: string; errorCode: string };
export type AiJob = {
  id: string;
  courseId: string;
  lessonId: string;
  status: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  total: number;
  drafts: AiDraft[];
  failed: AiFailure[];
  errorCode: string | null;
};

/** Loại bài AI sinh được (api `StudioJobService.TYPES`); khớp `activityType` trong messages. */
export const AI_TYPES = ['MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'FLASHCARD'] as const;
export type AiType = (typeof AI_TYPES)[number];

/** Loại file nhận (api đọc theo nội dung, đuôi chỉ để lọc ở ô chọn file): PDF, Word, PowerPoint, Excel (đời mới), văn bản. */
export const FILE_EXTENSIONS = ['.pdf', '.docx', '.pptx', '.xlsx', '.txt', '.md', '.csv', '.html', '.htm'] as const;
export const FILE_ACCEPT = FILE_EXTENSIONS.join(',');
export const FILE_MAX_BYTES = 20 * 1024 * 1024;

export function isSupportedFile(file: File): boolean {
  const name = file.name.toLowerCase();
  return file.size <= FILE_MAX_BYTES && FILE_EXTENSIONS.some((ext) => name.endsWith(ext));
}

/** Ngôn ngữ bài tập: `auto` theo chữ nguồn (api nhận dạng), không có chữ thì theo khoá. */
export type ContentLanguage = 'auto' | 'en' | 'vi';

export type GenerateInput = {
  courseId: string;
  lessonId: string;
  /** Mỗi phần tử là MỘT bài (lặp loại để lấy nhiều bài cùng loại). */
  types: AiType[];
  topic: string;
  instructions: string;
  sourceText: string;
  sourceUrl: string;
  section: string;
  language: ContentLanguage;
  file: File | null;
};

const statusKey = ['admin', 'ai', 'status'] as const;
const jobKey = (id: string | null) => ['admin', 'ai', 'job', id] as const;

/** Có hiện nút "Tạo bằng AI" không (AI bật và đã cấu hình). Hỏng thì coi như tắt: nút ẩn thay vì báo lỗi ở màn soạn bài. */
export function useAiStatus() {
  return useQuery({ queryKey: statusKey, queryFn: () => api.get<AiStatus>('/api/admin/ai/status'), staleTime: 60_000, retry: false });
}

/** Khoá của chính trung tâm (khoá kho Moov không sửa được) cho ô "Thêm vào" khi vào từ trang Khoá học. */
export function useOwnCourses(enabled: boolean) {
  return useQuery({
    queryKey: ['admin', 'ai', 'own-courses'],
    queryFn: () => api.get<{ items?: { id?: string; title?: string }[] }>('/api/admin/courses', { page: 0, size: 100, includeLibrary: false }),
    enabled,
  });
}

export function useStartGenerate() {
  return useMutation({
    mutationFn: (input: GenerateInput) => {
      const body = {
        courseId: input.courseId,
        lessonId: input.lessonId,
        types: input.types,
        topic: input.topic.trim() || undefined,
        instructions: input.instructions.trim() || undefined,
        sourceText: input.sourceText.trim() || undefined,
        sourceUrl: input.sourceUrl.trim() || undefined,
        section: input.section.trim() || undefined,
        contentLanguage: input.language,
      };
      if (!input.file) return api.post<AiJob>('/api/admin/ai/generate', body);
      // Có file: multipart, phần `request` là JSON (đúng Content-Type để api đọc được) và phần `file`.
      const form = new FormData();
      form.append('request', new Blob([JSON.stringify(body)], { type: 'application/json' }));
      form.append('file', input.file);
      return api.postForm<AiJob>('/api/admin/ai/generate', form);
    },
  });
}

/** Theo dõi một job: hỏi lại mỗi 3 giây tới khi xong hay hỏng. Lỗi mạng tạm thời không dừng vòng hỏi. */
export function useAiJob(id: string | null) {
  return useQuery({
    queryKey: jobKey(id),
    queryFn: () => api.get<AiJob>(`/api/admin/ai/jobs/${id}`),
    enabled: id != null,
    // Dừng khi xong/hỏng, và khi api từ chối hẳn (404 JOB_NOT_FOUND: job đã bị dọn hay `?job=` sai; 4xx khác): hỏi mãi chỉ tốn request.
    retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 3,
    refetchInterval: (query) => {
      const data = query.state.data;
      if (data && (data.status === 'DONE' || data.status === 'FAILED')) return false;
      const error = query.state.error;
      if (error instanceof ApiError && error.status >= 400 && error.status < 500) return false;
      return 3000;
    },
  });
}

/** Lưu các bản nháp đã chọn vào bài học một lần; trả cả cây mới nên ghi đè cache của khoá. */
export function useSaveDrafts(courseId: string, lessonId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (drafts: AiDraft[]) =>
      api.post<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}/activities/batch`, {
        activities: drafts.map((d) => ({ type: d.type, title: d.title, points: d.points ?? undefined, section: d.section ?? undefined, content: d.content })),
      }),
    onSuccess: (tree) => queryClient.setQueryData(courseKey(courseId), tree),
  });
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function firstText(value: unknown): string {
  if (!Array.isArray(value)) return '';
  const block = value.find((b) => isRecord(b) && typeof b.markdown === 'string');
  return isRecord(block) && typeof block.markdown === 'string' ? block.markdown : '';
}

/** Một dòng tóm tắt nội dung bản nháp (câu hỏi, câu điền, số cặp...) để giáo viên duyệt nhanh. Hình dạng lạ thì rỗng: tiêu đề vẫn hiện. */
export function summarize(type: string, content: unknown): string {
  if (!isRecord(content)) return '';
  switch (type) {
    case 'MCQ':
      return firstText(content.prompt);
    case 'FILL_BLANK':
      return typeof content.text === 'string' ? content.text.replace(/\{\{\d+\}\}/g, '___') : '';
    case 'MATCH':
      return Array.isArray(content.pairs) ? content.pairs.flatMap((p) => (isRecord(p) && typeof p.left === 'string' ? [p.left] : [])).join(' · ') : '';
    case 'ORDER':
      return Array.isArray(content.items) ? content.items.flatMap((i) => (isRecord(i) && typeof i.text === 'string' ? [i.text] : [])).join(' / ') : '';
    case 'FLASHCARD':
      return Array.isArray(content.cards) ? content.cards.flatMap((c) => (isRecord(c) && typeof c.front === 'string' ? [c.front] : [])).slice(0, 8).join(', ') : '';
    default:
      return '';
  }
}
