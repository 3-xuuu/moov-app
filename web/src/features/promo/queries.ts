'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

/** Hai khu dùng chung màn: Moov phát mã cho nạp code và Kim cương, trung tâm cho đơn mua khoá. */
export type PromoArea = 'moov' | 'center';
export type Promo = components['schemas']['PromoView'];
type Nullable<T> = { [K in keyof T]: T[K] | null };
/** `null` khác bỏ trống: bỏ `maxUsesPerBuyer` là 1, `null` là không giới hạn; ở PATCH bỏ trống là giữ, `null` là xoá. */
export type PromoCreate = Nullable<components['schemas']['PromoCreateRequest']>;
export type PromoUpdate = Partial<Nullable<components['schemas']['PromoUpdateRequest']>>;

export const PROMO_PAGE_SIZE = 20;

const BASE = { moov: '/api/moov-admin/promo-codes', center: '/api/admin/shop/promo-codes' } as const;
const KEY = { moov: ['moov-admin', 'promo'], center: ['admin', 'shop', 'promo'] } as const;

export function usePromos(area: PromoArea, page: number) {
  return useQuery({
    queryKey: [...KEY[area], page],
    queryFn: () => api.get<components['schemas']['PageResponsePromoView']>(BASE[area], { page, size: PROMO_PAGE_SIZE }),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });
}

export type PromoChange = { kind: 'create'; body: PromoCreate } | { kind: 'update'; id: string; body: PromoUpdate } | { kind: 'delete'; id: string };

/** Mọi thao tác ghi đọc lại danh sách của khu (số lượt, trạng thái do server tính). */
export function usePromoChange(area: PromoArea) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (change: PromoChange): Promise<unknown> => {
      if (change.kind === 'create') return api.post<Promo>(BASE[area], change.body);
      if (change.kind === 'update') return api.patch<Promo>(`${BASE[area]}/${change.id}`, change.body);
      return api.del<void>(`${BASE[area]}/${change.id}`);
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: KEY[area] }),
  });
}
