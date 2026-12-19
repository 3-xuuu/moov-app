'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentMe } from '../useStudentMe';
import { QUESTS_KEY, VOCAB_KEY } from './keys';

export type VocabBook = components['schemas']['VocabBook'];
export type VocabItem = components['schemas']['VocabItem'];
export type VocabCourse = components['schemas']['VocabCourse'];

export type VocabFilter = 'ALL' | 'WRONG' | 'MASTERED';
export const VOCAB_FILTERS: VocabFilter[] = ['ALL', 'WRONG', 'MASTERED'];
export const VOCAB_PAGE_SIZE = 20;

/**
 * Sổ tay từ vựng (`GET /api/student/vocab`): tóm tắt theo khoá và một trang từ theo bộ lọc. Chỉ cần đăng nhập, không qua cổng "máy
 * đang học". `courseId` bỏ trống là mọi khoá ở trung tâm này. Giữ trang cũ trong lúc tải trang mới (đổi tab không nháy trắng).
 */
export function useVocab(params: { courseId: string | null; filter: VocabFilter; q: string; page: number }) {
  const me = useStudentMe();
  return useQuery({
    queryKey: [...VOCAB_KEY, params],
    queryFn: () =>
      api.get<VocabBook>('/api/student/vocab', {
        courseId: params.courseId ?? undefined,
        filter: params.filter,
        q: params.q || undefined,
        page: params.page,
        size: VOCAB_PAGE_SIZE,
      }),
    enabled: !!me.data,
    placeholderData: keepPreviousData,
  });
}

/**
 * Em tự đánh giá một từ ở phần Ôn nhanh: nhớ hay phải ôn lại. Api cập nhật chuỗi nhớ, "đã thuộc" và đếm lượt sai; nhiệm vụ "ôn từ
 * hay sai" đổi theo nên làm mới cả nhiệm vụ.
 */
export function useVocabReview() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { courseId: string; termKey: string; result: 'REMEMBERED' | 'AGAIN' }) => api.post<components['schemas']['VocabReview']>('/api/student/vocab/review', input),
    // Không trả Promise: TanStack chờ nó xong mới coi mutation hết `isPending`, và thẻ Ôn nhanh tiếp theo chỉ hiện sau hai lượt tải lại.
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: VOCAB_KEY });
      void queryClient.invalidateQueries({ queryKey: QUESTS_KEY });
    },
  });
}

/** Id khoá giả của từ em tự thêm (khớp `Vocab.OWN_COURSE` ở api): từ này không thuộc khoá nào, không tính vào nhiệm vụ, xoá được. */
export const OWN_COURSE_ID = '00000000-0000-0000-0000-000000000000';

/** Em tự thêm (hay sửa) một từ vào sổ. Chỉ danh sách đổi, nhiệm vụ không đổi. */
export function useAddOwnWord() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { term: string; meaning: string; example: string }) =>
      api.post<VocabItem>('/api/student/vocab/own', { term: input.term, meaning: input.meaning, example: input.example.trim() ? input.example : null }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: VOCAB_KEY });
    },
  });
}

/** Em xoá một từ mình tự thêm. */
export function useDeleteOwnWord() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (termKey: string) => api.del<void>(`/api/student/vocab/own?termKey=${encodeURIComponent(termKey)}`),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: VOCAB_KEY });
    },
  });
}
