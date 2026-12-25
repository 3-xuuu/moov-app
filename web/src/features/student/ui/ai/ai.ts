'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocale } from 'next-intl';
import { api, apiRequest } from '@/shared/api/http';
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
    mutationFn: (input: { step: number; requestId: string }) => api.post<AiHint>(`/api/student/courses/${courseId}/activities/${activityId}/hints`, input),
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
    mutationFn: (input: { requestId: string; code: string; error: string; failedTests?: { testId: string; output: string }[] }) => api.post<AiCodeDebug>(`/api/student/courses/${courseId}/activities/${activityId}/debug`, input),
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
    mutationFn: (input: { requestId: string; text: string }) => api.post<AiWritingPractice>(path, { ...input, language: locale }),
    onSuccess: (data) => queryClient.setQueryData(key, data),
    // Trừ (hay hoàn) Kim cương: số dư ở mọi nơi đổi.
    onSettled: () => queryClient.invalidateQueries({ queryKey: AI_KEY }),
  });
  return { state, grade };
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
    mutationFn: ({ requestId, question, attachment }: { requestId: string; question: string; attachment?: BuddyAttachment }) => {
      const base = `/api/student/courses/${courseId}/activities/${activityId}/buddy`;
      if (!attachment) return api.post<AiBuddy>(base, { requestId, question });
      const form = new FormData();
      form.append(attachment.kind === 'image' ? 'image' : 'file', attachment.file, attachment.file.name);
      // encodeURIComponent (dấu cách là %20), không URLSearchParams (dấu cách là +): hai bên cùng hiểu, và câu hỏi không dính liền bằng dấu cộng.
      const query = `requestId=${encodeURIComponent(requestId)}&question=${encodeURIComponent(question)}`;
      return api.postForm<AiBuddy>(`${base}/${attachment.kind === 'image' ? 'image' : 'upload'}?${query}`, form);
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: AI_KEY }),
  });
}

/** Bài luyện nói đang chấm: khoá học, bài, và lần thi nếu câu nằm trong đề (điểm của đề lưu riêng khỏi điểm luyện). */
export type SpeakingContext = { courseId: string; activityId: string; examAttemptId?: string };

/**
 * Chấm một câu đọc: gửi file thu âm lên (multipart, tham số ở query; api không lưu âm thanh). Mỗi lượt là mã mới: lượt chấm trừ AI Credit, hoàn
 * khi AI lỗi. Điểm tốt nhất của câu do api giữ (`best`); nộp bài đọc điểm đó, không tin client.
 */
export function useAiPronunciation(context: SpeakingContext) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ itemId, recording }: { itemId: string; recording: { blob: Blob; durationMs: number } }) => {
      const query = new URLSearchParams({ requestId: crypto.randomUUID(), courseId: context.courseId, activityId: context.activityId, itemId, durationMs: String(recording.durationMs) });
      if (context.examAttemptId) query.set('examAttemptId', context.examAttemptId);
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

/** Giọng mẫu Google của một câu (api dựng ở lần bấm đầu tiên rồi lưu lại). Quá giờ thì bỏ chờ và dùng giọng của máy: api vẫn dựng xong, lần bấm sau có ngay. */
const SAMPLE_TIMEOUT_MS = 10_000;

export async function loadSpeakingSample(context: SpeakingContext, itemId: string): Promise<Blob> {
  const signal = AbortSignal.timeout(SAMPLE_TIMEOUT_MS);
  const { audioUrl } = await apiRequest<components['schemas']['AiSpeakingSampleView']>('/api/student/ai/speaking/sample', { method: 'POST', json: { ...context, itemId }, signal });
  const response = await fetch(audioUrl!, { credentials: 'same-origin', signal });
  if (!response.ok) throw new Error(`audio ${response.status}`);
  return response.blob();
}

/** Em nhờ bố mẹ nạp: api tạo link trả tiền công khai (và gửi email nếu phụ huynh có email); app cho em sao chép link gửi bố mẹ. */
export function useCreatePayLink() {
  const locale = useLocale();
  return useMutation({ mutationFn: (credits: number) => api.post<PayLinkCreated>('/api/student/ai-credit/pay-links', { credits, locale }) });
}
