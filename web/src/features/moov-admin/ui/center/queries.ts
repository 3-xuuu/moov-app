import { useQuery } from '@tanstack/react-query';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type CenterWallet = components['schemas']['Wallet'];
export type WalletQuery = ReturnType<typeof useCenterWallet>;

/** Mọi key của khu Moov admin bắt đầu bằng 'moov-admin': thao tác ghi làm mới cả khu bằng một lần invalidate. */
export const centerKey = (centerId: string) => ['moov-admin', 'center', centerId] as const;

/**
 * Ví như chủ trung tâm thấy (số dư, cờ khoá tạo mã, mức nạp tối thiểu). 404 `CENTER_NOT_FOUND` với trung tâm MOOV: không
 * có ví, không thử lại; lỗi khác thì thử lại như mọi query và màn hình báo lỗi.
 */
export function useCenterWallet(centerId: string) {
  return useQuery({
    queryKey: [...centerKey(centerId), 'wallet'],
    queryFn: () => api.get<CenterWallet>(`/api/moov-admin/centers/${encodeURIComponent(centerId)}/wallet`),
    retry: (count, error) => !isApiError(error, 'CENTER_NOT_FOUND') && count < 3,
  });
}

/** Dấu nằm trong chữ (+5, −3), không chỉ trong màu. */
export function signed(value: number, formatNumber: (n: number) => string): string {
  return value > 0 ? `+${formatNumber(value)}` : value < 0 ? `−${formatNumber(Math.abs(value))}` : formatNumber(0);
}
