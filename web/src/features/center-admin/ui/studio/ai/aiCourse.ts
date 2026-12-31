import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { CourseLanguage } from '../languages';
import { ApiError, api } from '@/shared/api/http';
import { COURSES_KEY } from '../../CoursesScreen';
import type { CourseSubject } from '@/shared/courseSubjects';
import { type SourceCut, AI_TYPES, useInstructionLanguage, type AiType, type ContentLanguage } from './aiGenerate';
import type { RetryRequest } from './FailureActions';

/**
 * AI tạo cả khoá và dịch khoá (B19b, api `StudioCourseController`). Kiểu viết tay như `aiGenerate.ts`: schema.d.ts chưa sinh lại; khi sinh thì thay
 * các kiểu này bằng `components['schemas']`.
 */
export type JobStatus = 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';

/** Một mục kế hoạch của dàn bài: MỘT bài tập, `topic` là chủ đề riêng của bài đó. */
export type PlanEntry = { type: string; topic: string };
export type OutlineLesson = { title: string; objective: string | null; plan: PlanEntry[]; source_range?: { start: number; end: number } | null };
export type OutlineModule = { title: string; lessons: OutlineLesson[] };
export type Outline = { title: string; description: string | null; modules: OutlineModule[] };

/** Cây tên để nhóm các bài của job COURSE (`outline`) hay TRANSLATE (`tree`): chỉ dùng tên, phần còn lại của cây bỏ qua. */
export type JobStructure = { title?: string; modules: { title: string; lessons: { title: string }[] }[] };

/** `module`, `lesson` là số thứ tự (từ 0) trong `structure`; `title` là tên bài (chủ đề nếu chưa soạn xong). */
export type JobItem = { index: number; module: number; lesson: number; type: string; title: string; status: 'PENDING' | 'DONE' | 'KEPT' | 'FAILED'; errorCode: string | null; retryable?: boolean; retryTypes?: string[]; errorReason?: string | null; suggestedTypes?: string[]; suggestedTopics?: string[] };

export type CourseJob = {
  id: string;
  kind: 'OUTLINE' | 'COURSE' | 'TRANSLATE' | 'EXAM';
  status: JobStatus;
  outline: Outline | null;
  structure: JobStructure | null;
  total: number;
  done: number;
  failed: number;
  items: JobItem[];
  sourceCourseId: string | null;
  targetLanguage: string | null;
  /** Chỉ job dịch: số ô tên (tên khoá, mô tả, chương, bài học) cần dịch và số ô AI đã dịch. */
  titles: number;
  titlesDone: number;
  /** Khoá nháp đã tạo bằng `apply`; null nếu chưa. */
  courseId: string | null;
  errorCode: string | null;
  /** Giờ api nhận job (ISO); đồng hồ "đã chạy" tính từ đây. */
  createdAt?: string;
  /** Chỉ job EXAM đã áp dụng: bài học đề vừa tạo (`courseId` là khoá đích). */
  lessonId?: string | null;
  /** Chỉ OUTLINE và COURSE soạn tiếp vào khoá đã có: khoá đó, và chương nhận bài học (null là thêm chương mới). */
  targetCourseId?: string | null;
  targetModuleId?: string | null;
  /** Nguồn AI chỉ đọc được một phần (OUTLINE, COURSE, EXAM). */
  sourceCut?: SourceCut[];
};
export type AppliedCourse = { courseId: string; activities: number; skipped: number; titles: number; lessonId?: string | null };

/** Trần của api (`CourseOutlines`): số chương, bài học mỗi chương, bài tập mỗi bài học, và bài học cho cả một lượt soạn. */
export const MAX_PER_LEVEL = 30;
export const MAX_LESSONS = 500;
export const DEFAULT_COURSE_MAX_ACTIVITIES = 100;
export const TITLE_MAX = 200;
export const TOPIC_MAX = 300;
export const OBJECTIVE_MAX = 1000;

export const isTerminal = (job: CourseJob | undefined) => job?.status === 'DONE' || job?.status === 'FAILED';

const jobKey = (id: string | null) => ['admin', 'ai', 'course-job', id] as const;

/** Sinh lại bài lỗi của job sinh bài hay tạo khoá đã xong (`items` bỏ trống là mọi bài lỗi; `types`, `topics`, `dropSource` là phần đổi của từng bài); không tốn thêm lượt. Theo dõi tiếp bằng đúng job đó. */
export function useRetryJob(jobId: string | null) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: RetryRequest) => api.post<void>(`/api/admin/ai/jobs/${jobId}/retry`, input),
    // Thành công hay không đều tải lại: hết lượt hay đã có tab khác bấm thì trạng thái trên màn hình đã cũ.
    onSettled: () =>
      Promise.all([queryClient.invalidateQueries({ queryKey: jobKey(jobId) }), queryClient.invalidateQueries({ queryKey: ['admin', 'ai', 'job', jobId] })]),
  });
}

/** Theo dõi một job cả khoá: hỏi lại mỗi 3 giây tới khi xong hay hỏng; 4xx (job đã bị dọn, `?job=` sai) thì dừng ngay. */
export function useCourseJob(id: string | null) {
  return useQuery({
    queryKey: jobKey(id),
    queryFn: () => api.get<CourseJob>(`/api/admin/ai/course-jobs/${id}`),
    enabled: id != null,
    retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 3,
    refetchInterval: (query) => {
      if (isTerminal(query.state.data)) return false;
      const error = query.state.error;
      if (error instanceof ApiError && error.status >= 400 && error.status < 500) return false;
      return 3000;
    },
  });
}

export type OutlineInput = {
  /** Ba ô tuỳ chọn: để trống (hay null) là không gửi. */
  title: string;
  priorKnowledge: string;
  lessonMinutes: number | null;
  topic: string;
  objective: string;
  instructions: string;
  subject: CourseSubject;
  level: string;
  learnerAge: number | null;
  language: ContentLanguage;
  sourceText: string;
  sourceUrl: string;
  files: File[];
  /** Quy mô từng chương, theo thứ tự (số phần tử là số chương). */
  sizes: ModuleSize[];
  types: AiType[];
  /** Soạn tiếp vào khoá này (và, nếu có, vào chương `moduleId` của nó) thay vì tạo khoá mới. */
  courseId?: string;
  moduleId?: string;
};

/** Quy mô một chương: số bài học và số bài tập mỗi bài học (mỗi cái 1 đến `MAX_PER_LEVEL`). */
export type ModuleSize = { lessons: number; activitiesPerLesson: number };

export const sizeTotals = (sizes: ModuleSize[]) => ({
  lessons: sizes.reduce((sum, m) => sum + m.lessons, 0),
  activities: sizes.reduce((sum, m) => sum + m.lessons * m.activitiesPerLesson, 0),
});

/** Mọi chương cùng cỡ thì gửi ba số đều như trước; khác nhau thì gửi `moduleSizes`. */
function scaleBody(sizes: ModuleSize[]) {
  const [first] = sizes;
  if (first && sizes.every((m) => m.lessons === first.lessons && m.activitiesPerLesson === first.activitiesPerLesson)) {
    return { modules: sizes.length, lessonsPerModule: first.lessons, activitiesPerLesson: first.activitiesPerLesson };
  }
  return { moduleSizes: sizes };
}

export function useStartOutline() {
  const instructionLanguage = useInstructionLanguage();
  return useMutation({
    mutationFn: (input: OutlineInput) => {
      const body = {
        title: input.title.trim() || undefined,
        priorKnowledge: input.priorKnowledge.trim() || undefined,
        lessonMinutes: input.lessonMinutes ?? undefined,
        topic: input.topic.trim() || undefined,
        objective: input.objective.trim() || undefined,
        instructions: input.instructions.trim() || undefined,
        subject: input.subject,
        level: input.level.trim() || undefined,
        learnerAge: input.learnerAge ?? undefined,
        instructionLanguage,
        contentLanguage: input.language,
        sourceText: input.sourceText.trim() || undefined,
        sourceUrl: input.sourceUrl.trim() || undefined,
        ...scaleBody(input.sizes),
        // Luôn gửi rõ các dạng đã chọn: bỏ trống thì api chỉ dùng năm dạng cũ.
        activityTypes: input.types,
        courseId: input.courseId,
        moduleId: input.moduleId || undefined,
      };
      if (!input.files.length) return api.post<CourseJob>('/api/admin/ai/course/outline', body);
      // Có file: multipart, phần `request` là JSON và mỗi file một phần `file`.
      const form = new FormData();
      form.append('request', new Blob([JSON.stringify(body)], { type: 'application/json' }));
      for (const file of input.files) form.append('file', file);
      return api.postForm<CourseJob>('/api/admin/ai/course/outline', form);
    },
  });
}

/** Sinh bài tập cho dàn bài đã sửa. Mỗi dàn bài chỉ dùng được MỘT lần (409 OUTLINE_USED). */
export function useStartContent(outlineJobId: string) {
  return useMutation({
    mutationFn: ({ outline, chapterExamQuestions }: { outline: Outline; chapterExamQuestions?: number | null }) =>
      api.post<CourseJob>(`/api/admin/ai/course/${outlineJobId}/generate`, { outline, chapterExamQuestions: chapterExamQuestions ?? undefined }),
  });
}

/** "Nhờ AI điền theo mẫu" (C2): job COURSE thẳng từ khung của mẫu, không qua bước dàn bài. */
export function useStartFromTemplate(templateId: string) {
  return useMutation({ mutationFn: () => api.post<CourseJob>('/api/admin/ai/course/from-template', { templateId }) });
}

/** Luật thi của đề AI tạo (khớp `StudioCourseController.ExamRulesRequest`); bỏ trống là đề không có luật. */
export type ExamRulesInput = {
  passScore: number;
  maxAttempts: number | null;
  waitHours: number;
  passMode: 'PERCENT' | 'CORRECT_COUNT';
  passCount: number | null;
  shuffleQuestions: boolean;
  shuffleOptions: boolean;
  showAnswers: 'AFTER_SUBMIT' | 'AFTER_PASS' | 'AFTER_LAST_ATTEMPT' | 'NEVER';
  scoreCounts: 'BEST' | 'LAST';
};

/** Yêu cầu AI tạo trọn một đề thi (api `POST /api/admin/ai/exam`, Nhóm 12 lát X). */
export type ExamInput = {
  courseId: string;
  /** Chương đặt đề. */
  moduleId: string;
  /** Chương lấy nội dung để hỏi; rỗng là chỉ dùng chủ đề và nguồn đã nhập. */
  moduleIds: string[];
  certificate: boolean;
  title: string;
  topic: string;
  instructions: string;
  sourceText: string;
  sourceUrl: string;
  files: File[];
  language: ContentLanguage;
  perAttempt: number;
  bankFactor: number;
  easyPercent: number;
  mediumPercent: number;
  hardPercent: number;
  types: AiType[];
  minutes: number;
  rules: ExamRulesInput | null;
  /** Chia đề theo phần; rỗng là đề không chia (lúc đó `perAttempt`, `types` mới được dùng). */
  parts: { name: string; types: AiType[]; questions: number; minutes: number | null; writingTask: string | null }[];
};

/** Ngân hàng câu = số câu mỗi lần thi nhân hệ số; trần là `examMaxQuestions` của api (cả đề nằm trong một bài học: `content.max_activities_per_lesson`), khoá gần đầy thì api còn trả trần thấp hơn. */
export const bankSize = (input: Pick<ExamInput, 'perAttempt' | 'bankFactor'>) => input.perAttempt * input.bankFactor;

export function useStartExam() {
  const instructionLanguage = useInstructionLanguage();
  return useMutation({
    mutationFn: (input: ExamInput) => {
      const body = {
        courseId: input.courseId,
        moduleId: input.moduleId,
        moduleIds: input.moduleIds.length ? input.moduleIds : undefined,
        certificate: input.certificate || undefined,
        title: input.title.trim(),
        topic: input.topic.trim() || undefined,
        instructions: input.instructions.trim() || undefined,
        sourceText: input.sourceText.trim() || undefined,
        sourceUrl: input.sourceUrl.trim() || undefined,
        instructionLanguage,
        contentLanguage: input.language,
        perAttempt: input.perAttempt,
        bankFactor: input.bankFactor,
        easyPercent: input.easyPercent,
        mediumPercent: input.mediumPercent,
        hardPercent: input.hardPercent,
        activityTypes: input.types,
        minutes: input.minutes,
        rules: input.rules ?? undefined,
        parts: input.parts.length ? input.parts : undefined,
      };
      if (!input.files.length) return api.post<CourseJob>('/api/admin/ai/exam', body);
      const form = new FormData();
      form.append('request', new Blob([JSON.stringify(body)], { type: 'application/json' }));
      for (const file of input.files) form.append('file', file);
      return api.postForm<CourseJob>('/api/admin/ai/exam', form);
    },
  });
}

export function useStartTranslate(courseId: string) {
  return useMutation({ mutationFn: (targetLanguage: CourseLanguage) => api.post<CourseJob>('/api/admin/ai/translate', { courseId, targetLanguage }) });
}

/**
 * Dừng một job AI (mọi loại) khi giáo viên rời trang. `keepalive` để lời gọi còn đi được khi trang đang đóng; chỉ cố gắng hết sức (lỗi mạng, phiên hết hạn: job chạy tiếp và tự xong,
 * kết quả vẫn mở được bằng `?job=`).
 */
export function cancelAiJob(id: string): void {
  void fetch(`/api/admin/ai/jobs/${id}/cancel`, { method: 'POST', keepalive: true, credentials: 'same-origin' }).catch(() => undefined);
}

/** Nút Dừng: dừng job đang chạy rồi tải lại trạng thái (job thành FAILED với `CANCELLED`). */
export function useCancelJob(jobId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.post<void>(`/api/admin/ai/jobs/${jobId}/cancel`),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: jobKey(jobId) }),
  });
}

/** Tạo khoá nháp từ job đã xong. Gọi lại trả đúng khoá cũ nên bấm đúp không tạo hai khoá. Danh sách khoá phải tải lại để thấy khoá mới. */
export function useApplyCourse(jobId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.post<AppliedCourse>(`/api/admin/ai/course-jobs/${jobId}/apply`),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: COURSES_KEY });
      // Áp dụng bản dịch đổi chữ của khoá: bỏ hẳn bản cache của màn dịch để form ở đó không dựng từ chữ cũ.
      queryClient.removeQueries({ queryKey: ['admin', 'course'], predicate: (query) => query.queryKey[3] === 'texts' });
      // Job EXAM thêm một đề vào khoá đã có: cây của khoá phải tải lại để thấy đề mới.
      void queryClient.invalidateQueries({ queryKey: ['admin', 'course'] });
      void queryClient.invalidateQueries({ queryKey: jobKey(jobId) });
    },
  });
}

// ── Dàn bài đang sửa ──────────────────────────────────────────────────────────

/** Dàn bài trên màn hình: mỗi mục có `k` (khoá React ổn định khi xoá hay thêm); `k` bỏ đi trước khi gửi (api từ chối trường lạ không, nhưng không cần). */
export type DraftPlan = PlanEntry & { k: string };
export type DraftLesson = { k: string; title: string; objective: string; plan: DraftPlan[]; sourceRange?: { start: number; end: number } };
export type DraftModule = { k: string; title: string; lessons: DraftLesson[] };
export type DraftOutline = { title: string; description: string; modules: DraftModule[] };

let seq = 0;
export const nextKey = () => `d${++seq}`;

export function toDraft(outline: Outline): DraftOutline {
  return {
    title: outline.title,
    description: outline.description ?? '',
    modules: outline.modules.map((module) => ({
      k: nextKey(),
      title: module.title,
      lessons: module.lessons.map((lesson) => ({
        k: nextKey(),
        title: lesson.title,
        objective: lesson.objective ?? '',
        plan: lesson.plan.map((entry) => ({ k: nextKey(), type: entry.type, topic: entry.topic })),
        ...(lesson.source_range ? { sourceRange: lesson.source_range } : {}),
      })),
    })),
  };
}

export function fromDraft(draft: DraftOutline): Outline {
  return {
    title: draft.title.trim(),
    description: draft.description.trim() || null,
    modules: draft.modules.map((module) => ({
      title: module.title.trim(),
      lessons: module.lessons.map((lesson) => ({
        title: lesson.title.trim(),
        objective: lesson.objective.trim() || null,
        plan: lesson.plan.map((entry) => ({ type: entry.type, topic: entry.topic.trim() })),
        ...(lesson.sourceRange ? { source_range: lesson.sourceRange } : {}),
      })),
    })),
  };
}

export type OutlineTotals = { modules: number; lessons: number; activities: number };

export const outlineTotals = (draft: DraftOutline): OutlineTotals => {
  const lessons = draft.modules.flatMap((module) => module.lessons);
  return { modules: draft.modules.length, lessons: lessons.length, activities: lessons.reduce((sum, lesson) => sum + lesson.plan.length, 0) };
};

export type OutlineProblem = 'emptyTitle' | 'emptyTopic' | 'noActivities' | 'tooManyLessons' | 'tooManyActivities';

/** Cùng luật với api (`CourseOutlines.normalize`): chặn nút "Tạo bài tập" thay vì để api trả 400. `allowEmpty`: khung mẫu khoá học không cần gợi ý bài tập. */
export function outlineProblem(draft: DraftOutline, maxActivities: number, allowEmpty = false): OutlineProblem | null {
  const totals = outlineTotals(draft);
  const modules = draft.modules;
  if (draft.title.trim() === '' || modules.some((m) => m.title.trim() === '' || m.lessons.some((l) => l.title.trim() === ''))) return 'emptyTitle';
  if (modules.some((m) => m.lessons.some((l) => l.plan.some((entry) => entry.topic.trim() === '')))) return 'emptyTopic';
  if (totals.lessons > MAX_LESSONS) return 'tooManyLessons';
  if (totals.activities > maxActivities) return 'tooManyActivities';
  if (totals.activities === 0 && !allowEmpty) return 'noActivities';
  return null;
}

/** Các loại bài có trong dàn bài AI lập (đã qua luật của lượt yêu cầu đầu): giáo viên chỉ đổi giữa các loại này, nên api không từ chối loại nào. */
export function typesOf(outline: Outline): AiType[] {
  const present = new Set(outline.modules.flatMap((m) => m.lessons.flatMap((l) => l.plan.map((p) => p.type))));
  return AI_TYPES.filter((type) => present.has(type));
}

export const setOutlineTitle = (d: DraftOutline, title: string): DraftOutline => ({ ...d, title });

const mapModule = (d: DraftOutline, mk: string, fn: (m: DraftModule) => DraftModule): DraftOutline => ({ ...d, modules: d.modules.map((m) => (m.k === mk ? fn(m) : m)) });
const mapLesson = (d: DraftOutline, mk: string, lk: string, fn: (l: DraftLesson) => DraftLesson): DraftOutline =>
  mapModule(d, mk, (m) => ({ ...m, lessons: m.lessons.map((l) => (l.k === lk ? fn(l) : l)) }));

export const setModuleTitle = (d: DraftOutline, mk: string, title: string) => mapModule(d, mk, (m) => ({ ...m, title }));
export const removeModule = (d: DraftOutline, mk: string): DraftOutline => ({ ...d, modules: d.modules.filter((m) => m.k !== mk) });
export const setLesson = (d: DraftOutline, mk: string, lk: string, patch: Partial<Pick<DraftLesson, 'title' | 'objective'>>) => mapLesson(d, mk, lk, (l) => ({ ...l, ...patch }));
export const removeLesson = (d: DraftOutline, mk: string, lk: string) => mapModule(d, mk, (m) => ({ ...m, lessons: m.lessons.filter((l) => l.k !== lk) }));
export const addPlan = (d: DraftOutline, mk: string, lk: string, type: string) => mapLesson(d, mk, lk, (l) => ({ ...l, plan: [...l.plan, { k: nextKey(), type, topic: '' }] }));
export const setPlan = (d: DraftOutline, mk: string, lk: string, pk: string, patch: Partial<PlanEntry>) =>
  mapLesson(d, mk, lk, (l) => ({ ...l, plan: l.plan.map((p) => (p.k === pk ? { ...p, ...patch } : p)) }));
export const removePlan = (d: DraftOutline, mk: string, lk: string, pk: string) => mapLesson(d, mk, lk, (l) => ({ ...l, plan: l.plan.filter((p) => p.k !== pk) }));
