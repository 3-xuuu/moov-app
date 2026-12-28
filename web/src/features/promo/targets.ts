'use client';

import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

/** Trung tâm để Moov chọn làm đối tượng mã nạp code. `q` trống là 100 trung tâm mới nhất, cũng dùng để đổi id ra tên ở danh sách. */
export function useCenterTargets(q: string, enabled: boolean) {
  return useQuery({
    queryKey: ['moov-admin', 'centers', 'promo-targets', q],
    queryFn: () => api.get<components['schemas']['PageResponseSummary']>('/api/moov-admin/centers', { q, size: 100 }),
    placeholderData: keepPreviousData,
    select: (page) => (page.items ?? []).map((c) => ({ id: c.id ?? '', label: c.name ?? c.slug ?? '' })),
    enabled,
  });
}

/** Sản phẩm của cửa hàng để trung tâm chọn đối tượng; học thử giá 0 nên không giảm được. */
export function useProductTargets(enabled: boolean) {
  return useQuery({
    queryKey: ['admin', 'shop', 'products'],
    queryFn: () => api.get<components['schemas']['ShopProductView'][]>('/api/admin/shop/products'),
    select: (products) => products.filter((p) => p.kind !== 'TRIAL').map((p) => ({ id: p.id ?? '', label: p.name ?? '' })),
    enabled,
  });
}
