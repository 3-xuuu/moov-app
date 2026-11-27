'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentMe } from '../useStudentMe';
import { HISTORY_KEY, NOTIFICATIONS_KEY } from './keys';

export type NotificationFeed = components['schemas']['NotificationFeed'];
export type NotificationItem = components['schemas']['NotificationItem'];
export type HistoryPage = components['schemas']['HistoryPage'];
export type HistoryEntry = components['schemas']['HistoryEntry'];

export const NOTIFICATION_PAGE_SIZE = 20;

/**
 * Hộp thư trong app (`GET /api/student/notifications`): một trang, mới nhất trước, kèm số chưa đọc và rương tuần sẵn sàng. Chỉ cần
 * đăng nhập, không qua cổng "máy đang học". Em chưa có khoá nào thì hộp thư rỗng (api không báo lỗi như màn nhiệm vụ).
 */
export function useNotifications(page: number) {
  const me = useStudentMe();
  return useQuery({
    queryKey: [...NOTIFICATIONS_KEY, 'page', page],
    queryFn: () => api.get<NotificationFeed>('/api/student/notifications', { page, size: NOTIFICATION_PAGE_SIZE }),
    enabled: !!me.data,
    staleTime: 15_000,
  });
}

/**
 * Số thông báo chưa đọc cho chuông ở thanh trên: endpoint đếm riêng (không phải trang hộp thư: mỗi lần gọi trang còn tính rương tuần). Lỗi (kể cả chưa có khoá) thì không hiện số;
 * hỏi lại mỗi phút khi tab đang mở để chấm đỏ không cũ cả buổi học.
 */
export function useUnreadCount() {
  const me = useStudentMe();
  return useQuery({
    queryKey: [...NOTIFICATIONS_KEY, 'unread'],
    queryFn: async () => (await api.get<{ unread?: number }>('/api/student/notifications/unread-count')).unread ?? 0,
    enabled: !!me.data,
    staleTime: 30_000,
    refetchInterval: 60_000,
    retry: false,
  });
}

/** Đánh dấu đã đọc: các `ids`, hoặc cả hộp thư khi bỏ `ids`. */
export function useMarkRead() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (ids?: number[]) => api.post<{ marked?: number; unread?: number }>('/api/student/notifications/read', ids ? { ids } : undefined),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: NOTIFICATIONS_KEY });
    },
  });
}

/**
 * Lịch sử học: để api chọn khoảng mặc định (30 ngày kết thúc HÔM NAY theo múi giờ trung tâm; `to` trong phản hồi là hôm nay đó). Web
 * không tự tính ngày từ đồng hồ máy: máy ở múi giờ khác trung tâm (trung tâm ngoài Việt Nam) sẽ hỏi nhầm ngày và gọi nhầm "Hôm nay".
 * Api giới hạn số dòng (`truncated`).
 */
export function useHistory() {
  const me = useStudentMe();
  return useQuery({
    queryKey: [...HISTORY_KEY],
    queryFn: () => api.get<HistoryPage>('/api/student/history'),
    enabled: !!me.data,
    staleTime: 30_000,
  });
}

/** `params` của thông báo là JSON tự do theo `kind`: đọc từng trường bằng type guard, không ép kiểu. */
export function textParam(params: unknown, key: string): string | null {
  if (typeof params !== 'object' || params === null) return null;
  const value: unknown = Reflect.get(params, key);
  return typeof value === 'string' ? value : null;
}
export function numberParam(params: unknown, key: string): number | null {
  if (typeof params !== 'object' || params === null) return null;
  const value: unknown = Reflect.get(params, key);
  return typeof value === 'number' ? value : null;
}
