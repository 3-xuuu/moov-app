'use client';

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type ShopProduct = components['schemas']['ShopProductView'];
export type ShopProductInput = components['schemas']['ShopProductRequest'];
export type ShopOrder = components['schemas']['ShopOrderView'];
type ShopOrderPage = components['schemas']['PageResponseShopOrderView'];
export type PaymentAccounts = components['schemas']['PaymentAccounts'];
export type BankAccount = components['schemas']['BankAccountView'];
export type GatewayView = components['schemas']['GatewayView'];
export type GatewayKind = 'VNPAY' | 'PAYPAL' | 'STRIPE';
type CoursePage = components['schemas']['PageResponseCourseView'];

export const ORDER_FILTERS = ['ALL', 'PENDING', 'PAID', 'EXPIRED', 'CANCELLED'] as const;
export type OrderFilter = (typeof ORDER_FILTERS)[number];
export const ORDER_PAGE_SIZE = 20;

const SHOP_KEY = ['admin', 'shop'] as const;

export function useShopProducts() {
  return useQuery({ queryKey: [...SHOP_KEY, 'products'], queryFn: () => api.get<ShopProduct[]>('/api/admin/shop/products'), staleTime: 0 });
}

/** Khoá của trung tâm để gắn vào sản phẩm: chỉ khoá riêng (không lấy khoá của kho Moov), vì mã bán ra phải dùng được ở trung tâm. */
export function useSellableCourses() {
  return useQuery({
    queryKey: [...SHOP_KEY, 'courses'],
    queryFn: () => api.get<CoursePage>('/api/admin/courses', { size: 100 }),
  });
}

export function useSaveProduct() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, body }: { id?: string; body: ShopProductInput }) =>
      id ? api.put<ShopProduct>(`/api/admin/shop/products/${id}`, body) : api.post<ShopProduct>('/api/admin/shop/products', body),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [...SHOP_KEY, 'products'] }),
  });
}

/** Dịch tên và mô tả gói sang các ngôn ngữ; không lưu gì, form tự điền vào ô trống. Một lần gọi tính một lượt AI soạn lẻ. */
export function useTranslateProductTexts() {
  return useMutation({
    mutationFn: (body: components['schemas']['ProductTextsSource']) => api.post<components['schemas']['ProductTextsTranslation']>('/api/admin/ai/product-texts/translate', body),
  });
}

/** Danh sách đơn, tải thêm từng trang; hỏi lại mỗi lần mở vì đơn mới và tiền về đến từ nơi màn này không biết. */
export function useShopOrders(filter: OrderFilter, q: string) {
  return useInfiniteQuery({
    queryKey: [...SHOP_KEY, 'orders', filter, q],
    initialPageParam: 0,
    queryFn: ({ pageParam }) =>
      api.get<ShopOrderPage>('/api/admin/shop/orders', { status: filter === 'ALL' ? undefined : filter, q: q || undefined, page: pageParam, size: ORDER_PAGE_SIZE }),
    getNextPageParam: (last) => {
      const page = last.page ?? 0;
      return (page + 1) * ORDER_PAGE_SIZE < (last.total ?? 0) ? page + 1 : undefined;
    },
    staleTime: 0,
  });
}

export function useOrderAction() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, action }: { id: string; action: 'mark-paid' | 'cancel' | 'resend' }) => api.post<unknown>(`/api/admin/shop/orders/${id}/${action}`),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [...SHOP_KEY, 'orders'] }),
  });
}

export function usePaymentAccounts() {
  return useQuery({ queryKey: [...SHOP_KEY, 'accounts'], queryFn: () => api.get<PaymentAccounts>('/api/admin/payment-accounts'), staleTime: 0 });
}

export function useSaveBank() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: { bankCode: string; accountNumber: string; accountName: string }) => api.put<BankAccount>('/api/admin/payment-accounts/bank', body),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [...SHOP_KEY, 'accounts'] }),
  });
}

export function useRemoveBank() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.del<void>('/api/admin/payment-accounts/bank'),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [...SHOP_KEY, 'accounts'] }),
  });
}

/** Khoá bí mật CHỈ đi lên (PUT), không bao giờ có trong phản hồi: phản hồi chỉ là {@link GatewayView} (đã đặt, 4 ký tự cuối). */
export type GatewayInput =
  | { kind: 'VNPAY'; tmnCode: string; hashSecret: string }
  | { kind: 'PAYPAL'; clientId: string; clientSecret: string }
  | { kind: 'STRIPE'; restrictedKey?: string; webhookSecret?: string };

export function useSaveGateway() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ kind, ...body }: GatewayInput) => api.put<GatewayView>(`/api/admin/payment-accounts/gateways/${kind.toLowerCase()}`, body),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [...SHOP_KEY, 'accounts'] }),
  });
}

export function useRemoveGateway() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (kind: GatewayKind) => api.del<void>(`/api/admin/payment-accounts/gateways/${kind.toLowerCase()}`),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [...SHOP_KEY, 'accounts'] }),
  });
}

// ── Tự xác nhận chuyển khoản qua SePay hay Casso (K11) ───────────────────────────────────────

export type BankFeedProvider = 'SEPAY' | 'CASSO';
export type BankFeedView = { connected: boolean; provider?: BankFeedProvider; last4?: string; webhookUrl?: string; lastEventAt?: string };
export type BankFeedEvent = { id: number; provider: string; amountVnd: number; content: string; outcome: string; orderRef?: string; receivedAt: string };

const FEED_KEY = [...SHOP_KEY, 'bank-feed'] as const;

export function useBankFeed() {
  return useQuery({ queryKey: FEED_KEY, queryFn: () => api.get<BankFeedView>('/api/admin/payment-accounts/bank-feed'), staleTime: 0 });
}

export function useBankFeedEvents(enabled: boolean) {
  return useQuery({ queryKey: [...FEED_KEY, 'events'], queryFn: () => api.get<BankFeedEvent[]>('/api/admin/payment-accounts/bank-feed/events?problemsOnly=true&limit=50'), enabled, staleTime: 0 });
}

export function useSaveBankFeed() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: { provider: BankFeedProvider; secret: string }) => api.put<BankFeedView>('/api/admin/payment-accounts/bank-feed', body),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: FEED_KEY }),
  });
}

export function useRemoveBankFeed() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.del<void>('/api/admin/payment-accounts/bank-feed'),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: FEED_KEY }),
  });
}
