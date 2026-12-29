'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, apiRequest, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

/** Hai khu của hộp thư nhân sự: cùng component, khác đường api, trang và nhóm chữ. */
export type InboxArea = 'center' | 'moov';
export type InboxItem = components['schemas']['InboxItem'];
type Feed = components['schemas']['InboxFeed'];
type UnreadCount = components['schemas']['UnreadCount'];

const API: Record<InboxArea, string> = { center: '/api/admin/notifications', moov: '/api/moov-admin/notifications' };
export const INBOX_PAGE: Record<InboxArea, string> = { center: '/admin/notifications', moov: '/moov-admin/notifications' };
/** Khu Moov admin chỉ có vi và en (AGENTS.md, mục i18n) nên chữ nằm ở `moovAdmin.*`. */
export const INBOX_MESSAGES = { center: 'centerAdmin.inbox', moov: 'moovAdmin.inbox' } as const;

/** Mọi query của hộp thư một khu chung một đầu key: đánh dấu đã đọc thì làm mới số chuông, bảng và trang cùng lúc. */
const inboxKey = (area: InboxArea) => ['inbox', area] as const;
const countKey = (area: InboxArea) => [...inboxKey(area), 'count'] as const;

/**
 * Hỏi lại mỗi phút khi tab đang mở (react-query tự dừng khi tab ẩn). Mất quyền (403) thì thôi. 401 thì hỏi thưa ra chứ không dừng hẳn: api
 * chập chờn lúc làm mới phiên cũng ra 401, mà khung quản trị không tải lại nên dừng là chuông im tới hết buổi.
 */
function pollInterval(query: { state: { error: unknown } }): number | false {
  const error = query.state.error;
  if (!isApiError(error)) return 60_000;
  return error.status === 403 ? false : error.status === 401 ? 5 * 60_000 : 60_000;
}

/** Số dòng chưa đọc trên chuông. Lỗi thì không hiện số, không báo gì. */
export function useUnreadCount(area: InboxArea): number {
  const count = useQuery({
    queryKey: countKey(area),
    queryFn: () => api.get<UnreadCount>(`${API[area]}/unread-count`),
    staleTime: 30_000,
    refetchInterval: pollInterval,
    retry: false,
  });
  return count.isError ? 0 : (count.data?.unread ?? 0);
}

export function useInboxList(area: InboxArea, { unread, page, size }: { unread: boolean; page: number; size: number }) {
  const client = useQueryClient();
  return useQuery({
    queryKey: [...inboxKey(area), 'list', { unread, page, size }],
    queryFn: async ({ signal }) => {
      const feed = await apiRequest<Feed>(API[area], { query: { unread, page, size }, signal });
      // Trang vừa tải mang số chưa đọc mới hơn lần hỏi của chuông: để hai nơi không nói khác nhau.
      client.setQueryData<UnreadCount>(countKey(area), { unread: feed.unread });
      return feed;
    },
    staleTime: 0,
    refetchInterval: pollInterval,
    // Đổi trang thì giữ trang cũ tới khi trang mới về, không nháy khung tải.
    placeholderData: keepPreviousData,
  });
}

/**
 * Đánh dấu đã đọc: `ids` bỏ trống là cả hộp thư. `keepalive` để lời gọi vẫn tới api khi bấm một dòng rồi trang bị thay ngay.
 * Làm mới ở `onSettled` của hook (không phải của lần `mutate`): bảng thông báo đóng rồi vẫn chạy.
 */
export function useMarkRead(area: InboxArea) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (ids?: number[]) => apiRequest<components['schemas']['ReadResult']>(`${API[area]}/read`, { method: 'POST', json: ids ? { ids } : undefined, keepalive: true }),
    // Bỏ các lượt tải gửi TRƯỚC khi đánh dấu: về muộn thì chúng ghi lại số chưa đọc cũ lên chuông.
    onMutate: () => void client.cancelQueries({ queryKey: inboxKey(area) }),
    onSettled: () => client.invalidateQueries({ queryKey: inboxKey(area) }),
  });
}
