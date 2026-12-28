'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

/** Hai bên bán: Moov (nạp code, Kim cương) và trung tâm (đơn mua khoá). */
export type InvoiceArea = 'moov' | 'center';
export type InvoiceRow = components['schemas']['InvoiceView'];
export type InvoiceDetail = components['schemas']['InvoiceDetailView'];
export const INVOICE_STATUSES = ['REQUESTED', 'ISSUED', 'REJECTED'] as const;
export type InvoiceStatus = (typeof INVOICE_STATUSES)[number];

export const INVOICE_PAGE_SIZE = 20;

const BASE = { moov: '/api/moov-admin/invoices', center: '/api/admin/shop/invoices' } as const;
const KEY = { moov: ['moov-admin', 'invoices'], center: ['admin', 'shop', 'invoices'] } as const;
const SETTINGS_KEY = ['admin', 'shop', 'invoice-settings'] as const;

export function useInvoices(area: InvoiceArea, status: InvoiceStatus | null, page: number, enabled: boolean) {
  return useQuery({
    queryKey: [...KEY[area], 'list', { status, page }],
    queryFn: () => api.get<components['schemas']['PageResponseInvoiceView']>(BASE[area], { status: status ?? '', page, size: INVOICE_PAGE_SIZE }),
    placeholderData: keepPreviousData,
    staleTime: 0,
    enabled,
  });
}

/** Thông tin người mua là dữ liệu cá nhân: chỉ nằm trong cache của trang, bỏ ngay khi rời chi tiết. */
export function useInvoice(area: InvoiceArea, id: string | null) {
  return useQuery({
    queryKey: [...KEY[area], 'detail', id],
    queryFn: () => api.get<InvoiceDetail>(`${BASE[area]}/${encodeURIComponent(id ?? '')}`),
    staleTime: 0,
    gcTime: 0,
    enabled: id !== null,
  });
}

export type InvoiceChange = { kind: 'issue'; id: string; body: components['schemas']['InvoiceIssueRequest'] } | { kind: 'reject'; id: string; body: components['schemas']['InvoiceRejectRequest'] };

export function useInvoiceChange(area: InvoiceArea) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ kind, id, body }: InvoiceChange) => api.post<InvoiceRow>(`${BASE[area]}/${id}/${kind}`, body),
    onSettled: () => queryClient.invalidateQueries({ queryKey: KEY[area] }),
  });
}

export function useInvoiceSettings(enabled: boolean) {
  return useQuery({ queryKey: SETTINGS_KEY, queryFn: () => api.get<components['schemas']['InvoiceSettings']>(`${BASE.center}/settings`), staleTime: 0, enabled });
}

export function useSaveInvoiceSettings() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (accept: boolean) => api.put<components['schemas']['InvoiceSettings']>(`${BASE.center}/settings`, { enabled: accept }),
    onSuccess: (saved) => queryClient.setQueryData(SETTINGS_KEY, saved),
  });
}
