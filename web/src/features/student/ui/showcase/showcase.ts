'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import type { ReactionKey, ReportReason, ShowcaseKind } from '@/features/showcase/kinds';
import { useStudentMe } from '../useStudentMe';

export type ShowcaseItem = components['schemas']['ShowcaseItem'];
export type ShowcaseMine = components['schemas']['ShowcaseMine'];
export type ShowcaseItemPage = components['schemas']['ShowcaseItemPage'];

/** Key bắt đầu bằng 'student': đăng xuất xoá hết (`removeQueries({ queryKey: ['student'] })`). */
export const SHOWCASE_KEY = ['student', 'showcase'] as const;
export const SHOWCASE_PAGE_SIZE = 12;
const BASE = '/api/student/showcase/items';

/** Mục đã duyệt của trung tâm (mới nhất trước), lọc theo loại. Công tắc tắt thì 403 `SHOWCASE_OFF` (màn hiện trạng thái đóng). */
export function useShowcaseList(kind: ShowcaseKind | null, page: number) {
  const me = useStudentMe();
  return useQuery({
    queryKey: [...SHOWCASE_KEY, 'list', kind, page],
    queryFn: () => api.get<ShowcaseItemPage>(BASE, { kind: kind ?? undefined, page, size: SHOWCASE_PAGE_SIZE }),
    enabled: !!me.data,
    placeholderData: keepPreviousData,
    retry: false,
  });
}

/**
 * Phòng trưng bày đang mở không? (nút dừng khẩn `showcase.enabled`). Chỉ để ẩn lối vào ở menu Em: api không có endpoint riêng, nên hỏi một trang cỡ 1 và coi 403 `SHOWCASE_OFF` là đóng.
 * Lỗi khác (mất mạng, hết hạn khoá) vẫn hiện lối vào: màn trưng bày tự báo lỗi đúng.
 */
export function useShowcaseOpen() {
  const me = useStudentMe();
  const probe = useQuery({
    queryKey: [...SHOWCASE_KEY, 'open'],
    queryFn: () => api.get<ShowcaseItemPage>(BASE, { page: 0, size: 1 }),
    enabled: !!me.data,
    retry: false,
    staleTime: 60_000,
  });
  return probe.isPending ? null : !isApiError(probe.error, 'SHOWCASE_OFF');
}

export function useShowcaseMine(enabled = true) {
  const me = useStudentMe();
  return useQuery({ queryKey: [...SHOWCASE_KEY, 'mine'], queryFn: () => api.get<ShowcaseMine[]>(`${BASE}/mine`), enabled: enabled && !!me.data, retry: false });
}

export function useShowcaseItem(id: string) {
  const me = useStudentMe();
  return useQuery({ queryKey: [...SHOWCASE_KEY, 'item', id], queryFn: () => api.get<ShowcaseItem>(`${BASE}/${id}`), enabled: !!me.data, retry: false });
}

/** Em thả một cảm xúc (đổi cảm xúc cũ) hay bỏ cảm xúc đã thả (`emoji` null). */
export function useReact(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (emoji: ReactionKey | null) => (emoji ? api.put<void>(`${BASE}/${id}/reaction`, { emoji }) : api.del<void>(`${BASE}/${id}/reaction`)),
    onSettled: () => queryClient.invalidateQueries({ queryKey: SHOWCASE_KEY }),
  });
}

export function useReport(id: string) {
  return useMutation({ mutationFn: (reason: ReportReason) => api.post<void>(`${BASE}/${id}/report`, { reason }) });
}

export function useDeleteOwn() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => api.del<void>(`${BASE}/${id}`),
    onSettled: () => queryClient.invalidateQueries({ queryKey: SHOWCASE_KEY }),
  });
}

export function useSubmitShowcase() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { courseId: string; activityId: string; title: string }) => api.post<ShowcaseMine>(BASE, input),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: SHOWCASE_KEY }),
  });
}

export type Submittable = components['schemas']['ShowcaseSubmittable'];

/**
 * Các bài trưng bày được của em (Xưởng App, Sân khấu Khối, Sân khấu Bé ở khoá còn hạn, trừ bài thi) kèm cờ đã lưu dự án. Endpoint riêng của phòng trưng bày, KHÔNG qua cổng "máy đang học"
 * (`/api/student/courses` có qua cổng đó: mở hộp "Chia sẻ dự án" không được giành chỗ học của máy khác). Chỉ tải khi hộp mở.
 */
export function useSubmittable(enabled: boolean) {
  const me = useStudentMe();
  return useQuery({
    queryKey: [...SHOWCASE_KEY, 'submittable'],
    enabled: enabled && !!me.data,
    staleTime: 0,
    queryFn: () => api.get<Submittable[]>('/api/student/showcase/submittable'),
  });
}
