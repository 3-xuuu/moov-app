'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentMe } from '../../useStudentMe';

export type Album = components['schemas']['Album'];
export type FoundResult = components['schemas']['FoundResult'];

const KEY = ['student', 'collectibles'] as const;

/** Album sưu tầm của em ở trung tâm (`GET /api/student/collectibles`): mọi thế giới, kèm món đã tìm thấy. Chỉ cần đăng nhập. */
export function useCollectibles() {
  const me = useStudentMe();
  return useQuery({ queryKey: KEY, queryFn: () => api.get<Album[]>('/api/student/collectibles'), enabled: !!me.data, staleTime: 60_000 });
}

/** Ghi món em vừa chạm trúng. Tìm lặp thì api trả 200 không đổi gì; xong thì tải lại album. */
export function useFindCollectible() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { world: string; item: string }) => api.post<FoundResult>('/api/student/collectibles', input),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: KEY }),
  });
}

/** Các món đã tìm thấy của một thế giới. */
export function foundItems(albums: Album[] | undefined, world: string): Set<string> {
  return new Set((albums?.find((album) => album.world === world)?.found ?? []).map((found) => found.item ?? ''));
}
