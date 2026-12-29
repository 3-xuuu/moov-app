import type { components } from '@/shared/api/schema';
import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { useLocale } from 'next-intl';
import { ApiError, api } from '@/shared/api/http';
import { subjectTypes } from '@/shared/courseSubjects';
import { courseKey, type CourseTree } from '../courseTree';

/**
 * AI sinh bài cho Studio (V6-04, api B19). Kiểu viết tay theo `StudioJobService`: schema.d.ts sinh lại cùng lúc api chạy (`npm run gen:api`),
 * khi đó thay các kiểu này bằng `components['schemas']`.
 */
export type AiStatus = { available: boolean; maxItems: number; sourceMaxChars: number; courseMaxActivities?: number; examMaxQuestions?: number; speakingGraded?: boolean };
export type AiDraft = { index: number; type: string; title: string; points: number | null; section: string | null; content: unknown };
/** `retryTypes`: các dạng đổi được khi soạn lại (rỗng khi không soạn lại được). `errorReason`, `suggested*`: lý do và gợi ý của AI (xem `FailureActions`). */
export type AiFailure = { index: number; type: string; errorCode: string; retryable?: boolean; retryTypes?: string[]; errorReason?: string | null; suggestedTypes?: string[]; suggestedTopics?: string[] };
/** Một nguồn chỉ đọc được một phần (`params.sourceCut`); `name` null là chữ giáo viên dán. */
export type SourceCut = Required<Omit<components['schemas']['SourceCut'], 'name'>> & { name: string | null };
export type AiJob = {
  id: string;
  courseId: string;
  lessonId: string;
  status: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  total: number;
  drafts: AiDraft[];
  failed: AiFailure[];
  errorCode: string | null;
  /** Giờ api nhận job (ISO); đồng hồ "đã chạy" tính từ đây. */
  createdAt?: string;
  sourceCut?: SourceCut[];
  /** Bản nháp đã lưu vào bài học: không cho lưu lần nữa. */
  saved?: boolean;
};

/** Loại bài AI sinh được (api `StudioJobService.TYPES`, đủ 18 dạng); khớp `activityType` trong messages. */
export const AI_TYPES = ['MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'FLASHCARD', 'CONTENT', 'NUMERIC', 'PASSAGE', 'LISTENING', 'DIALOGUE', 'WRITING', 'SPEAKING', 'TALK', 'CODE_GRID', 'CODE_TEXT', 'APP_BUILDER', 'BLOCK_STAGE', 'BLOCK_JR'] as const;
export type AiType = (typeof AI_TYPES)[number];

/** Loại bài dự án: AI chỉ dịch hướng dẫn (api `ProjectTexts.TYPES`). */
export const PROJECT_TYPES: readonly string[] = ['BLOCK_STAGE', 'BLOCK_JR', 'APP_BUILDER'];

/**
 * Dạng ai-service dịch được (api `StudioJobService.TRANSLATE_TYPES`, đổi một nơi thì đổi cả hai). Ba loại dự án (K9b) chỉ dịch HƯỚNG DẪN (đề bài và lời giải thích; dự án mẫu, tiêu chí giữ nguyên).
 * Dạng khác (Robot, code chữ) chưa có bản dịch: học sinh thấy chữ gốc.
 */
export const TRANSLATE_TYPES: readonly string[] = ['MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'FLASHCARD', 'CONTENT', 'PASSAGE', 'LISTENING', 'DIALOGUE', 'NUMERIC', 'WRITING', 'SPEAKING', 'BLOCK_STAGE', 'BLOCK_JR', 'APP_BUILDER'];

/** Bài học EXAM chỉ nhận 8 loại này (ai-service PR #43, #131), bài học thường nhận mọi loại: khớp `StudioJobService.allowedFor`. */
const EXAM_TYPES: readonly AiType[] = ['MCQ', 'FILL_BLANK', 'NUMERIC', 'MATCH', 'ORDER', 'PASSAGE', 'LISTENING', 'WRITING'];
/** Dàn bài cả khoá của ai-service chưa nhận các loại này: chỉ soạn ở từng bài học (api `StudioJobService.NOT_IN_OUTLINE`). */
const NOT_IN_COURSE_OUTLINE: readonly AiType[] = ['LISTENING', 'TALK', 'WRITING'];
/** Luôn soạn bằng tiếng Anh dù chọn ngôn ngữ nào: máy chấm nói chỉ chấm tiếng Anh (api `StudioJobService.ENGLISH_ONLY`). */
export const ENGLISH_ONLY_TYPES: readonly AiType[] = ['SPEAKING', 'TALK'];

/**
 * Dạng AI sinh được ở bài học loại `kind` (EXAM hay STANDARD) của khoá môn `subject` (api V82: AI chỉ sinh dạng của môn; bỏ trống `subject` là không lọc theo môn).
 * Khớp `StudioJobService.allowedFor` cộng `CourseSubjects.typesFor`.
 */
export function aiTypesFor(kind: string | undefined, subject?: string): AiType[] {
  const suggested = subject === undefined ? null : subjectTypes(subject);
  return AI_TYPES.filter((type) => (kind !== 'EXAM' || EXAM_TYPES.includes(type)) && (suggested === null || suggested.includes(type)));
}

/** Dạng cho AI tạo cả khoá môn `subject` (mọi bài học của khoá đều STANDARD). */
export function courseTypesFor(subject: string): AiType[] {
  return aiTypesFor('STANDARD', subject).filter((type) => !NOT_IN_COURSE_OUTLINE.includes(type));
}

/** Dạng chọn sẵn khi AI tạo cả khoá: môn GENERAL dùng bộ mặc định, môn khác chọn hết dạng của môn trừ SPEAKING (em chỉ có điểm khi Moov bật chấm phát âm: giáo viên tự chọn). */
export function defaultCourseTypesFor(subject: string): AiType[] {
  return subject === 'GENERAL' ? DEFAULT_COURSE_TYPES.slice() : courseTypesFor(subject).filter((type) => type !== 'SPEAKING');
}

/** Dạng chọn sẵn của môn GENERAL: năm dạng cũ cùng CONTENT, NUMERIC, PASSAGE, DIALOGUE. */
export const DEFAULT_COURSE_TYPES: readonly AiType[] = ['MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'FLASHCARD', 'CONTENT', 'NUMERIC', 'PASSAGE', 'DIALOGUE'];

/** Loại file nhận (api đọc theo nội dung, đuôi chỉ để lọc ở ô chọn file): PDF, Word, PowerPoint, Excel (đời mới), văn bản. */
export const FILE_EXTENSIONS = ['.pdf', '.docx', '.pptx', '.xlsx', '.txt', '.md', '.csv', '.html', '.htm'] as const;
export const FILE_ACCEPT = FILE_EXTENSIONS.join(',');
export const FILE_MAX_BYTES = 400 * 1024 * 1024;
/** Trên mức này ai-service chỉ đọc PDF có chữ (moov-ai-be#21): Word, PowerPoint... thì chặn trước khi tải lên. PDF scan thì api báo. */
export const NON_PDF_MAX_BYTES = 30 * 1024 * 1024;

/** Vì sao không nhận file này; null là nhận. Quá dung lượng thì giáo viên sửa được (nén PDF), nên báo riêng với sai loại. */
export function fileProblem(file: File): 'type' | 'size' | 'notPdf' | null {
  const name = file.name.toLowerCase();
  return !FILE_EXTENSIONS.some((ext) => name.endsWith(ext)) ? 'type' : file.size > FILE_MAX_BYTES ? 'size' : file.size > NON_PDF_MAX_BYTES && !name.endsWith('.pdf') ? 'notPdf' : null;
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
  /** Dạng đề thi của các bài viết (`RUBRIC/TASK_TYPE`), rỗng là bài viết thường. */
  writingTask: string;
  /** Dạng đề thi của các bài nói tự do, bỏ trống là AI tự chọn theo trình độ. */
  talkTask?: string;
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

/** Ngôn ngữ giao diện của giáo viên, để AI viết tiêu đề và lời giải bằng tiếng đó (api chỉ nhận en hoặc vi). */
export function useInstructionLanguage(): 'en' | 'vi' {
  return useLocale() === 'vi' ? 'vi' : 'en';
}

export function useStartGenerate() {
  const instructionLanguage = useInstructionLanguage();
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
        writingTask: input.writingTask || undefined,
        talkTask: input.talkTask || undefined,
        instructionLanguage,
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

/** Báo api job này đã lưu vào bài học, để không soạn lại bài lỗi rồi lưu lần nữa (nhân đôi bài). Hỏng thì thôi: bản nháp đã lưu xong. */
export async function markJobSaved(client: QueryClient, jobId: string): Promise<void> {
  // Bản trong cache còn mới thì màn duyệt không hỏi lại api: mở lại job từ chuông ngay sau khi lưu vẫn phải thấy là đã lưu.
  client.setQueryData<AiJob>(jobKey(jobId), (job) => (job ? { ...job, saved: true } : job));
  await api.post<void>(`/api/admin/ai/jobs/${jobId}/saved`).catch(() => undefined);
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
    case 'WRITING':
      return firstText(content.prompt);
    case 'SPEAKING':
      return Array.isArray(content.sentences) ? content.sentences.flatMap((s) => (isRecord(s) && typeof s.text === 'string' ? [s.text] : [])).join(' ').slice(0, 160) : '';
    case 'TALK':
      // Khối đầu là câu dẫn giống nhau ở mọi bài, khối cuối mới là câu hỏi.
      return Array.isArray(content.prompt) ? firstText(content.prompt.slice(-1)) : '';
    case 'FILL_BLANK':
      return typeof content.text === 'string' ? content.text.replace(/\{\{\d+\}\}/g, '___') : '';
    case 'MATCH':
      return Array.isArray(content.pairs) ? content.pairs.flatMap((p) => (isRecord(p) && typeof p.left === 'string' ? [p.left] : [])).join(' · ') : '';
    case 'ORDER':
      return Array.isArray(content.items) ? content.items.flatMap((i) => (isRecord(i) && typeof i.text === 'string' ? [i.text] : [])).join(' / ') : '';
    case 'FLASHCARD':
      return Array.isArray(content.cards) ? content.cards.flatMap((c) => (isRecord(c) && typeof c.front === 'string' ? [c.front] : [])).slice(0, 8).join(', ') : '';
    case 'LISTENING':
      return Array.isArray(content.script) ? content.script.flatMap((line) => (isRecord(line) && typeof line.text === 'string' ? [line.text] : [])).join(' ').slice(0, 160) : '';
    default:
      return '';
  }
}
