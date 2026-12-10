'use client';

import { useQuery } from '@tanstack/react-query';
import { SENSORS_KEY } from '@/features/student/ui/hub/parent';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import { api } from '@/shared/api/http';

/**
 * Phụ huynh đã bật cảm biến cho em chưa (K9a). Đang tải hay lỗi thì coi như CHƯA (an toàn: máy thật không chạy cảm biến khi chưa chắc).
 * `enabled` false (không có học sinh đăng nhập, như Studio) thì không hỏi và không dùng kết quả.
 */
export function useSensorsAllowed(enabled: boolean): boolean {
  const me = useStudentMe();
  const query = useQuery({ queryKey: SENSORS_KEY, queryFn: () => api.get<{ enabled: boolean }>('/api/student/workshop/sensors'), enabled: enabled && !!me.data, staleTime: 30_000 });
  return query.data?.enabled === true;
}
