'use client';

import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type IssueOptions = components['schemas']['IssueOptions'];

/**
 * Form tạo lô mã và số dư credit (`GET /api/admin/code-batches/options`, chỉ OWNER). Một query cho cả form tạo lô lẫn chip
 * credit trên thanh trên: key nằm dưới `['admin', 'code-batches']` (key danh sách lô của CodesScreen) nên tạo lô xong, khi
 * màn mã invalidate tiền tố đó, số dư ở cả hai cùng mới.
 */
export const ISSUE_OPTIONS_KEY = ['admin', 'code-batches', 'options'] as const;

/**
 * `staleTime: 0` (mặc định của app là 30 giây): số dư đổi từ bên ngoài màn này (Moov admin cộng tay, nạp VNPAY, lô mã tạo ở
 * tab khác), nên mỗi lần mở màn mã hay chip được mount lại thì đọc lại, không hiện số cũ tới 30 giây.
 */
export function useIssueOptions(enabled = true) {
  return useQuery({
    queryKey: ISSUE_OPTIONS_KEY,
    queryFn: () => api.get<IssueOptions>('/api/admin/code-batches/options'),
    enabled,
    staleTime: 0,
  });
}
