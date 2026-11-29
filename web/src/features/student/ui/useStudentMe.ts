'use client';

import { useQuery } from '@tanstack/react-query';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';

export type StudentSession = components['schemas']['Session'];

export const STUDENT_ME_KEY = ['student', 'me'] as const;

/**
 * Học sinh đang đăng nhập, hoặc null nếu chưa đăng nhập (không phải lỗi: trang kích hoạt mở bằng link QR khi học sinh chưa
 * đăng nhập là chuyện thường). Client tự thử refresh một lần khi access token hết hạn (shared/api/http.ts).
 */
export function useStudentMe() {
  return useQuery({
    queryKey: STUDENT_ME_KEY,
    // Mất mạng (U17): chạy để lỗi NETWORK tới tay, không bị TanStack tạm dừng mãi (mở app ngoại tuyến thì dùng em đã nhớ, `useOfflineStudentId`).
    networkMode: 'always',
    queryFn: async (): Promise<StudentSession | null> => {
      try {
        return await api.get<StudentSession>('/api/student/auth/me');
      } catch (error) {
        if (isApiError(error, 'UNAUTHENTICATED')) return null;
        throw error;
      }
    },
    staleTime: 60_000,
  });
}
