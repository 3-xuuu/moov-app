'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useRef } from 'react';
import { api, apiRequest } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type CenterAnnouncement = components['schemas']['CenterAnnouncementView'];
export type MoovAnnouncement = components['schemas']['MoovAnnouncementView'];
export type CenterAudience = components['schemas']['CenterAudienceRequest'];
export type MoovAudience = components['schemas']['MoovAudienceRequest'];
export type AudienceCount = { recipients?: number; centers?: number };
export type CenterDraft = Omit<components['schemas']['CenterAnnouncementRequest'], 'requestId'>;
export type MoovDraft = Omit<components['schemas']['MoovAnnouncementRequest'], 'requestId'>;

/** Hai khu soạn thông báo: cùng cách làm, khác đường api và nhóm chữ. */
export type ComposeArea = 'center' | 'moov';
export const COMPOSE_API: Record<ComposeArea, string> = { center: '/api/admin/announcements', moov: '/api/moov-admin/announcements' };
/** Khu Moov admin chỉ có vi và en (AGENTS.md, mục i18n). Hai nhóm dùng chung tên khoá cho phần giống nhau. */
export const COMPOSE_MESSAGES = { center: 'centerAdmin.announcements', moov: 'moovAdmin.announcements' } as const;

export const LIST_SIZE = 10;
const listKey = (area: ComposeArea) => ['announcements', area, 'list'] as const;

export const isSending = (status: string | undefined) => status === 'PENDING' || status === 'SENDING';

/** Danh sách đã gửi; còn bản đang chờ hay đang gửi thì hỏi lại mỗi 5 giây (job gửi chạy 10 giây một lượt), xong hết thì thôi. */
export function useSentList<T extends { status?: string }>(area: ComposeArea, page: number) {
  return useQuery({
    queryKey: [...listKey(area), page],
    queryFn: () => api.get<{ items?: T[]; total?: number }>(COMPOSE_API[area], { page, size: LIST_SIZE }),
    staleTime: 0,
    refetchInterval: (query) => (query.state.data?.items?.some((item) => isSending(item.status)) ? 5_000 : false),
    placeholderData: keepPreviousData,
  });
}

/**
 * Số người sẽ nhận đúng đối tượng đang xác nhận. Chỉ dùng số được hỏi SAU khi hộp mở (`ready`): số của lần mở trước, hay của đối tượng khác,
 * không bao giờ hiện hay cho bấm gửi.
 */
export function useAudienceCount(area: ComposeArea, audience: CenterAudience | MoovAudience) {
  const count = useQuery({
    queryKey: ['announcements', area, 'count', audience],
    queryFn: ({ signal }) => apiRequest<AudienceCount>(`${COMPOSE_API[area]}/audience-count`, { method: 'POST', json: audience, signal }),
    staleTime: 0,
    gcTime: 0,
    retry: false,
    refetchOnMount: 'always',
    refetchOnReconnect: false,
  });
  const ready = count.isFetchedAfterMount && !count.isFetching && !count.isError;
  return { ready, recipients: ready ? (count.data?.recipients ?? 0) : null, centers: ready ? (count.data?.centers ?? 0) : null, query: count };
}

/**
 * Gửi một thông báo. `requestId` đi theo NỘI DUNG: gửi lại đúng nội dung đó (mất mạng, hết giờ chờ) dùng lại mã cũ nên api không gửi hai lần;
 * nội dung khác là mã khác nên không bao giờ bị coi là gửi lặp. Chỉ quên mã của đúng nội dung vừa có câu trả lời: mã của bản khác còn dở phải
 * giữ, nếu không gửi lại bản đó là người nhận thấy hai lần.
 */
export function useSend<Draft extends CenterDraft | MoovDraft, View extends { status?: string }>(area: ComposeArea) {
  const client = useQueryClient();
  const ids = useRef(new Map<string, string>());
  return useMutation({
    mutationFn: (draft: Draft) => {
      const content = JSON.stringify(draft);
      const requestId = ids.current.get(content) ?? crypto.randomUUID();
      ids.current.set(content, requestId);
      return api.post<View>(COMPOSE_API[area], { ...draft, requestId });
    },
    onSuccess: (_view, draft) => void ids.current.delete(JSON.stringify(draft)),
    // Cả khi lỗi: mất mạng giữa chừng thì bản đó có thể đã vào api, danh sách cho thấy.
    onSettled: () => client.invalidateQueries({ queryKey: listKey(area) }),
  });
}

export function useWithdraw(area: ComposeArea) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => api.post(`${COMPOSE_API[area]}/${id}/withdraw`),
    onSettled: () => client.invalidateQueries({ queryKey: listKey(area) }),
  });
}
