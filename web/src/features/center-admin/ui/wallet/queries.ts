'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type Wallet = components['schemas']['Wallet'];
export type LedgerRow = components['schemas']['LedgerRow'];
type LedgerPage = components['schemas']['PageResponseLedgerRow'];
export type TopupOptions = components['schemas']['Options'];
export type TopupOrder = components['schemas']['OrderView'];
export type TopupCreated = components['schemas']['Created'];
type TopupPage = components['schemas']['PageResponseOrderView'];
/** Không lấy từ schema: tên `CreateRequest` của api bị một record khác đè trong `schema.d.ts`. */
export type TopupRequest = { credits: number; requestId: string; promoCode?: string; invoice?: components['schemas']['InvoiceDetails'] };

/** Thứ tự chip lọc của sổ (Figma V5-02). */
export const LEDGER_TYPES = ['TOPUP', 'CODE_ISSUE', 'CODE_CANCEL_REFUND', 'MANUAL_ADJUST', 'AI_REVENUE', 'AI_VOICE', 'AI_VOICE_REFUND', 'AI_PACK', 'STORAGE_PACK'] as const;
export type LedgerType = (typeof LEDGER_TYPES)[number];
export const LEDGER_PAGE_SIZE = 20;

/** Ví và sổ: nạp xong (đơn PAID) thì làm mới cả tiền tố này. */
export const WALLET_KEY = ['admin', 'wallet'] as const;

/**
 * Ví của trung tâm (`GET /api/admin/wallet`, chỉ OWNER). `staleTime: 0` như số dư ở form tạo lô: số dư đổi từ nơi màn này
 * không biết (IPN của VNPAY, Moov admin cộng tay, lô tạo ở tab khác).
 */
export function useWallet(enabled = true) {
  return useQuery({
    queryKey: WALLET_KEY,
    queryFn: () => api.get<Wallet>('/api/admin/wallet'),
    enabled,
    staleTime: 0,
  });
}

/** Một trang sổ, giữ trang cũ trên màn trong lúc tải trang mới (bảng không nháy trắng khi đổi trang hay bộ lọc). */
export function useLedger(type: LedgerType | null, page: number) {
  return useQuery({
    queryKey: [...WALLET_KEY, 'ledger', type ?? 'ALL', page],
    queryFn: () => api.get<LedgerPage>('/api/admin/wallet/ledger', { type: type ?? undefined, page, size: LEDGER_PAGE_SIZE }),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });
}

export const TOPUP_OPTIONS_KEY = ['admin', 'topups', 'options'] as const;

export function useTopupOptions(enabled = true) {
  return useQuery({
    queryKey: TOPUP_OPTIONS_KEY,
    queryFn: () => api.get<TopupOptions>('/api/admin/topups/options'),
    enabled,
  });
}

/** Hỏi lại mỗi 3 giây khi đơn còn chờ, tối đa 3 phút; sau đó người dùng bấm "Kiểm tra lại" (job đối soát chạy mỗi 5 phút). */
export const ORDER_POLL_MS = 3000;
export const ORDER_POLL_MAX = 60;

/** @return `gaveUp`: đơn vẫn chờ sau {@link ORDER_POLL_MAX} lần hỏi, màn hình thôi tự hỏi và cho bấm "Kiểm tra lại". */
export function useTopupOrder(orderId: string | null) {
  const queryKey = ['admin', 'topups', orderId];
  const client = useQueryClient();
  const order = useQuery({
    queryKey,
    // id lấy từ URL (`?order=`): mã hoá để không thành đường dẫn khác của api.
    queryFn: () => api.get<TopupOrder>(`/api/admin/topups/${encodeURIComponent(orderId ?? '')}`),
    enabled: orderId !== null,
    staleTime: 0,
    // 4xx (id sai, đơn của trung tâm khác) không thử lại: báo lỗi ngay.
    retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 2,
    refetchInterval: (query) =>
      query.state.data?.status === 'PENDING' && !query.state.data.promoRefused && query.state.dataUpdateCount < ORDER_POLL_MAX ? ORDER_POLL_MS : false,
    // Mỗi lần đọc đơn còn PENDING trả cùng dữ liệu: mặc định React Query không vẽ lại, nên `gaveUp` dưới đây sẽ không bao
    // giờ thành true. Vẽ lại sau mỗi lần đọc (màn này nhỏ).
    notifyOnChangeProps: 'all',
  });
  // Số lần đã đọc nằm ở state của query (kết quả của useQuery không có).
  const reads = client.getQueryState(queryKey)?.dataUpdateCount ?? 0;
  return { order, gaveUp: order.data?.status === 'PENDING' && reads >= ORDER_POLL_MAX };
}

export const createTopup = (body: TopupRequest) => api.post<TopupCreated>('/api/admin/topups', body);

export function useCreateTopup() {
  // gcTime 0: thân đơn có thể mang thông tin hoá đơn, không giữ lại trong bộ nhớ đệm.
  return useMutation({ mutationFn: createTopup, gcTime: 0 });
}

export const TOPUP_PAGE_SIZE = 5;
export const TOPUP_LIST_KEY = ['admin', 'topups', 'list'] as const;

/** Đơn nạp của trung tâm, mới nhất trước (chỉ OWNER). */
export function useTopupOrders(page: number) {
  return useQuery({
    queryKey: [...TOPUP_LIST_KEY, page],
    queryFn: () => api.get<TopupPage>('/api/admin/topups', { page, size: TOPUP_PAGE_SIZE }),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });
}

/** Gói nhỏ nhất đủ bù `needed` credit, hoặc gói lớn nhất nếu không gói nào đủ; null nếu không có gói. */
export function packageFor(packages: number[], needed: number): number | null {
  if (packages.length === 0) return null;
  const sorted = [...packages].sort((a, b) => a - b);
  return sorted.find((credits) => credits >= needed) ?? sorted[sorted.length - 1];
}
