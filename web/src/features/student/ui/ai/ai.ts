'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocale } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { AI_KEY } from '../hub/keys';
import { useStudentMe } from '../useStudentMe';

export type AiStatus = components['schemas']['AiStatusView'];
export type AiHint = components['schemas']['AiHintView'];
export type AiHintsGiven = components['schemas']['AiHintsGivenView'];
export type AiCredit = components['schemas']['AiCreditView'];
export type AiPack = components['schemas']['Pack'];
export type PayLinkCreated = components['schemas']['PayLinkCreated'];

/**
 * Trạng thái AI của em ở trung tâm này: bật chưa (cờ nền tảng và cổng sẵn sàng), phụ huynh có cho dùng không, số AI Credit, giá một lượt.
 * App ẨN mọi nút AI khi `enabled` hoặc `parentAllowed` là false (api cũng từ chối). Chỉ cần đăng nhập, không qua cổng "máy đang học".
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

/** Em nhờ bố mẹ nạp: api tạo link trả tiền công khai (và gửi email nếu phụ huynh có email); app cho em sao chép link gửi bố mẹ. */
export function useCreatePayLink() {
  const locale = useLocale();
  return useMutation({ mutationFn: (credits: number) => api.post<PayLinkCreated>('/api/student/ai-credit/pay-links', { credits, locale }) });
}
