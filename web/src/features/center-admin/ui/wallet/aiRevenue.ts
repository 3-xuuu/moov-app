'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { WALLET_KEY } from './queries';

export type AiRevenue = components['schemas']['AiRevenueSummary'];
export type AiRevenueRow = components['schemas']['AiRevenueLedgerRow'];
export type AiPayout = components['schemas']['PayoutView'];
type PayoutPage = components['schemas']['PageResponsePayoutView'];
type Converted = components['schemas']['AiConverted'];

export const AI_REVENUE_PAGE = 10;

/** Dưới tiền tố ví để một lần `invalidateQueries(WALLET_KEY)` (nạp xong, đổi sang credit) làm mới cả hai ví. */
const AI_REVENUE_KEY = [...WALLET_KEY, 'ai-revenue'] as const;

/**
 * Doanh thu AI của trung tâm (`GET /api/admin/ai-revenue`, chỉ OWNER): số dư VND, đã nhận, đang chờ chi trả, các con số quy đổi do setting, và một
 * trang sổ. Trung tâm MOOV (kho giáo trình) không có: api 404, màn ẩn thẻ.
 */
export function useAiRevenue(page: number) {
  return useQuery({
    queryKey: [...AI_REVENUE_KEY, 'summary', page],
    queryFn: () => api.get<AiRevenue>('/api/admin/ai-revenue', { page, size: AI_REVENUE_PAGE }),
    placeholderData: keepPreviousData,
    staleTime: 0,
    retry: false,
  });
}

export function useAiPayouts(enabled = true) {
  return useQuery({
    enabled,
    queryKey: [...AI_REVENUE_KEY, 'payouts'],
    queryFn: () => api.get<PayoutPage>('/api/admin/ai-revenue/payouts', { page: 0, size: 5 }),
    staleTime: 0,
    retry: false,
  });
}

/**
 * Đổi doanh thu sang credit lấy mã (Pass Code). `requestId` do hộp thoại sinh mỗi lần mở: gửi lại (mạng lỗi, bấm đúp) thì chỉ đổi một lần. Credit đổi
 * ra vào sổ credit (loại AI_REVENUE) nên cả ví credit làm mới.
 */
export function useConvertAiRevenue() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { credits: number; requestId: string }) => api.post<Converted>('/api/admin/ai-revenue/convert', input),
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: WALLET_KEY });
    },
  });
}

/** Xin Moov chuyển khoản: tiền bị trừ khỏi số dư ngay, chờ Moov; Moov từ chối thì hoàn lại. */
export function useRequestAiPayout() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { amountVnd: number; bankName: string; accountNumber: string; accountName: string; requestId: string }) =>
      api.post<AiPayout>('/api/admin/ai-revenue/payouts', input),
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: WALLET_KEY });
    },
  });
}
