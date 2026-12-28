'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocale } from 'next-intl';
import { viOrEn } from '@/i18n/config';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { AI_KEY } from '../hub/keys';
import { useStudentMe } from '../useStudentMe';

export type AiStatus = components['schemas']['AiStatusView'];
export type AiHint = components['schemas']['AiHintView'];
export type AiHintsGiven = components['schemas']['AiHintsGivenView'];
export type AiCodeDebug = components['schemas']['AiCodeDebugView'];
export type AiBuddy = components['schemas']['AiBuddyView'];
export type AiPronunciation = components['schemas']['AiPronunciationView'];
export type AiWritingPractice = components['schemas']['AiWritingPracticeView'];
export type AiSpeakingPractice = components['schemas']['AiSpeakingPracticeView'];
export type AiSpeakingReads = components['schemas']['AiSpeakingReadsView'];
export type AiCredit = components['schemas']['AiCreditView'];
export type AiPack = components['schemas']['Pack'];
export type PayLinkCreated = components['schemas']['PayLinkCreated'];

/**
 * Trạng thái AI của em ở trung tâm này: công tắc tổng và cổng sẵn sàng (`enabled`), công tắc riêng từng tính năng (`hintEnabled`, `pronunciationEnabled`, đã gồm
 * `enabled`), phụ huynh có cho dùng không, số AI Credit, giá một lượt. Mỗi nút AI dựa vào cờ của ĐÚNG tính năng của nó cùng `parentAllowed` (api cũng từ chối bằng
 * 503 `AI_UNAVAILABLE`); `enabled` một mình chỉ dùng cho chip AI Credit. Tính năng AI mới thì thêm cờ riêng ở api, đừng dựa vào `enabled`.
 * Chỉ cần đăng nhập, không qua cổng "máy đang học".
 */
export function useAiStatus() {
  const me = useStudentMe();
  return useQuery({ queryKey: [...AI_KEY, 'status'], queryFn: () => api.get<AiStatus>('/api/student/ai/status'), enabled: !!me.data, staleTime: 30_000, retry: false });
}

/** Ví AI Credit và các gói mua (`GET /api/student/ai-credit`): giá gói là setting của Moov. */
export function useAiCredit(enabled = true) {
  const me = useStudentMe();
  return useQuery({ queryKey: [...AI_KEY, 'credit'], queryFn: () => api.get<AiCredit>('/api/student/ai-credit'), enabled: enabled && !!me.data, staleTime: 15_000 });
}

/**
 * Các gợi ý em đã nhận cho bài này (server giữ, theo bài chứ không theo lần làm): làm lại bài hay mở lại bài vẫn thấy gợi ý đã trả tiền, và bước xin
 * tiếp theo luôn khớp với server.
 */
export function useAiHints(courseId: string, activityId: string, enabled: boolean) {
  const me = useStudentMe();
  return useQuery({
    queryKey: [...AI_KEY, 'hints', activityId],
    queryFn: () => api.get<AiHintsGiven>(`/api/student/courses/${courseId}/activities/${activityId}/hints`),
    enabled: enabled && !!me.data,
    staleTime: 30_000,
  });
}

/**
 * Xin một gợi ý cho bước `step` (1 là gợi ý đầu). `requestId` là mã MỚI mỗi lần bấm: gửi lại cùng mã (mạng lỗi) trả đúng kết quả cũ mà không
 * trừ credit hai lần; muốn thử lại sau lỗi thì app sinh mã mới.
 */
export function useAiHint(courseId: string, activityId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { step: number; requestId: string; acceptedCost?: number }) => api.post<AiHint>(`/api/student/courses/${courseId}/activities/${activityId}/hints`, input),
    // Dùng AI trừ credit (hoặc hoàn khi lỗi): số dư ở mọi nơi đổi.
    onSettled: () => queryClient.invalidateQueries({ queryKey: AI_KEY }),
  });
}

/**
 * AI Code Debugger (B27): giải thích lỗi trong mã của em và chỉ ra dòng lỗi. `requestId` MỚI mỗi lần bấm (gửi lại cùng mã khi mạng lỗi thì không trừ credit hai lần).
 * Mã của em chỉ đi tới AI, không lưu ở nhật ký.
 */
export function useAiCodeDebug(courseId: string, activityId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { requestId: string; code: string; error: string; failedTests?: { testId: string; output: string }[]; acceptedCost?: number }) => api.post<AiCodeDebug>(`/api/student/courses/${courseId}/activities/${activityId}/debug`, input),
    onSettled: () => queryClient.invalidateQueries({ queryKey: AI_KEY }),
  });
}

/**
 * "AI chấm bài" ở bài viết luyện tập: nút có hiện không (`available`), giá, số dư và kết quả lần chấm gần nhất. `requestId` MỚI mỗi lần bấm.
 */
export function useAiWriting(courseId: string, activityId: string) {
  const me = useStudentMe();
  const locale = useLocale();
  const queryClient = useQueryClient();
  const key = [...AI_KEY, 'writing', activityId];
  const path = `/api/student/courses/${courseId}/activities/${activityId}/writing-grade`;
  const state = useQuery({ queryKey: key, queryFn: () => api.get<AiWritingPractice>(path), enabled: !!me.data, staleTime: 30_000, retry: false });
  const grade = useMutation({
    mutationFn: (input: { requestId: string; text: string; acceptedCost?: number }) => api.post<AiWritingPractice>(path, { ...input, language: viOrEn(locale) }),
    onSuccess: (data) => queryClient.setQueryData(key, data),
    // Trừ (hay hoàn) Kim cương: số dư ở mọi nơi đổi.
    onSettled: () => queryClient.invalidateQueries({ queryKey: AI_KEY }),
  });
  return { state, grade };
}

/** Khoá mutation theo bài: sang câu khác rồi quay lại vẫn biết lượt chấm của câu đó đang chạy. */
export const speakingGradeKey = (activityId: string) => ['speaking-grade', activityId];

/**
 * "AI chấm bài nói" ở một câu nói tự do: nút có hiện không (`available`), giá, số dư và kết quả đã chấm gần nhất. Bản ghi chỉ rời máy em khi `grade` chạy (api không lưu âm thanh).
 * `enabled` false thì không hỏi api (câu đọc to, công tắc tắt).
 */
export function useAiSpeaking(courseId: string, activityId: string, enabled = true) {
  const me = useStudentMe();
  const locale = useLocale();
  const queryClient = useQueryClient();
  const key = [...AI_KEY, 'speaking', activityId];
  const path = `/api/student/courses/${courseId}/activities/${activityId}/speaking-grade`;
  const state = useQuery({ queryKey: key, queryFn: () => api.get<AiSpeakingPractice>(path), enabled: enabled && !!me.data, staleTime: 30_000, retry: false });
  const grade = useMutation({
    mutationKey: speakingGradeKey(activityId),
    mutationFn: ({ requestId, recording, acceptedCost }: { requestId: string; recording: { blob: Blob; durationMs: number }; acceptedCost?: number }) => {
      const query = new URLSearchParams({ requestId, durationMs: String(recording.durationMs), language: viOrEn(locale) });
      if (acceptedCost !== undefined) query.set('acceptedCost', String(acceptedCost));
      const form = new FormData();
      form.append('audio', recording.blob, recording.blob.type.includes('mp4') ? 'speech.m4a' : 'speech.webm');
      return api.postForm<AiSpeakingPractice>(`${path}?${query.toString()}`, form);
    },
    onSuccess: (data) => queryClient.setQueryData(key, data),
    // Trừ (hay hoàn) Kim cương: số dư ở mọi nơi đổi.
    onSettled: () => queryClient.invalidateQueries({ queryKey: AI_KEY }),
  });
  return { state, grade };
}

/** Phòng nói đề này có thể có nút "AI chấm bài nói" (công tắc, phụ huynh, hệ thi). Từng câu còn xét riêng ở `useAiSpeaking`. */
export function talkGradingOn(status: AiStatus | undefined, system: string): boolean {
  const ieltsToeic = system === 'IELTS' || system === 'TOEIC';
  return !!status?.parentAllowed && !!status.speakingPracticeEnabled && (!ieltsToeic || !!status.speakingPracticeIeltsToeicEnabled);
}

/** Thứ em gửi kèm câu hỏi Buddy: file làm ngoài app (`.sb3`, `.aia`) hay ảnh chụp màn hình. Không có thì Buddy đọc bản dự án em ĐÃ LƯU trong app. */
export type BuddyAttachment = { kind: 'file' | 'image'; file: File };

/**
 * Hỏi Buddy (K12) về dự án ở bài này. `requestId` do người gọi giữ: gửi lại CÙNG mã khi mạng lỗi trả đúng câu trả lời cũ (không tính lượt hai lần), còn mã mới cho mọi câu hỏi khác. File và ảnh đi theo multipart
 * (tham số ở query như chấm phát âm: api đọc tay để không ghi đĩa trước các cổng); api không lưu chúng.
 */
export function useAiBuddy(courseId: string, activityId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ requestId, question, attachment, acceptedCost }: { requestId: string; question: string; attachment?: BuddyAttachment; acceptedCost?: number }) => {
      const base = `/api/student/courses/${courseId}/activities/${activityId}/buddy`;
      if (!attachment) return api.post<AiBuddy>(base, { requestId, question, acceptedCost });
      const form = new FormData();
      form.append(attachment.kind === 'image' ? 'image' : 'file', attachment.file, attachment.file.name);
      // encodeURIComponent (dấu cách là %20), không URLSearchParams (dấu cách là +): hai bên cùng hiểu, và câu hỏi không dính liền bằng dấu cộng.
      const query = `requestId=${encodeURIComponent(requestId)}&question=${encodeURIComponent(question)}${acceptedCost === undefined ? '' : `&acceptedCost=${acceptedCost}`}`;
      return api.postForm<AiBuddy>(`${base}/${attachment.kind === 'image' ? 'image' : 'upload'}?${query}`, form);
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: AI_KEY }),
  });
}

/** Bài luyện nói đang chấm: khoá học, bài, và lần thi nếu câu nằm trong đề (điểm của đề lưu riêng khỏi điểm luyện). */
export type SpeakingContext = { courseId: string; activityId: string; examAttemptId?: string };

/** Các câu đã có điểm trong ngữ cảnh này (bài luyện, hay đúng lần thi đó): đọc nữa là "đọc lại", không còn là lần đầu miễn phí. */
export function useSpeakingReads(context: SpeakingContext | undefined, enabled: boolean) {
  const me = useStudentMe();
  return useQuery({
    queryKey: [...AI_KEY, 'reads', context?.activityId, context?.examAttemptId ?? null],
    queryFn: () => api.get<AiSpeakingReads>(`/api/student/courses/${context?.courseId}/activities/${context?.activityId}/speaking-reads`, { attemptId: context?.examAttemptId }),
    enabled: enabled && !!context && !!me.data,
    staleTime: 30_000,
  });
}

/**
 * Chấm một câu đọc: gửi file thu âm lên (multipart, tham số ở query; api không lưu âm thanh). `requestId` do người gọi giữ: api đòi trả Kim cương thì gửi lại CÙNG mã cùng bản ghi. Lượt lỗi được hoàn. Điểm tốt nhất của câu do api giữ (`best`); nộp bài đọc điểm đó, không tin client.
 */
export function useAiPronunciation(context: SpeakingContext) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ itemId, recording, requestId, acceptedCost }: { itemId: string; recording: { blob: Blob; durationMs: number }; requestId: string; acceptedCost?: number }) => {
      const query = new URLSearchParams({ requestId, courseId: context.courseId, activityId: context.activityId, itemId, durationMs: String(recording.durationMs) });
      if (context.examAttemptId) query.set('examAttemptId', context.examAttemptId);
      if (acceptedCost !== undefined) query.set('acceptedCost', String(acceptedCost));
      const form = new FormData();
      form.append('audio', recording.blob, recording.blob.type.includes('mp4') ? 'speech.m4a' : 'speech.webm');
      return api.postForm<AiPronunciation>(`/api/student/ai/pronunciation?${query.toString()}`, form);
    },
    // Số dư đổi (hoặc hoàn); điểm đạt ngưỡng cộng nhiệm vụ luyện nói.
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: ['student', 'quests'] });
      void queryClient.invalidateQueries({ queryKey: AI_KEY });
    },
  });
}

/** Em nhờ bố mẹ nạp: api tạo link trả tiền công khai (và gửi email nếu phụ huynh có email); app cho em sao chép link gửi bố mẹ. */
export function useCreatePayLink() {
  const locale = useLocale();
  return useMutation({ mutationFn: (credits: number) => api.post<PayLinkCreated>('/api/student/ai-credit/pay-links', { credits, locale }) });
}
