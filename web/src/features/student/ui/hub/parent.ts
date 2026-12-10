'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useLocale } from 'next-intl';
import { useEffect } from 'react';
import { useStudentMe } from '../useStudentMe';
import { PARENT_KEY } from './keys';

export const SENSORS_KEY = ['student', 'workshop', 'sensors'] as const;

export const PARENT_STATUS_KEY = [...PARENT_KEY, 'status'] as const;

export type ParentPinStatus = components['schemas']['ParentPinStatus'];
export type ParentOverview = components['schemas']['ParentOverview'];
export type FamilySettings = components['schemas']['FamilySettings'];
export type ParentCourse = components['schemas']['ParentCourse'];

export type OverviewDays = 1 | 7 | 30;
export const OVERVIEW_DAYS: OverviewDays[] = [1, 7, 30];

/** Trạng thái cổng PIN: đã đặt PIN chưa, đang mở khoá không, bị khoá tạm tới khi nào, có phải đặt lại bằng OTP không. */
export function useParentStatus() {
  const me = useStudentMe();
  return useQuery({ queryKey: PARENT_STATUS_KEY, queryFn: () => api.get<ParentPinStatus>('/api/student/parent/status'), enabled: !!me.data, staleTime: 0 });
}

/**
 * Tổng quan học tập của con (cần đã mở khoá bằng PIN). Phiên phụ huynh hết hạn giữa chừng thì api trả 403 `PARENT_LOCKED`: màn kiểm
 * lại trạng thái và quay về ô nhập PIN (`onLocked`), không báo lỗi thô.
 */
export function useParentOverview(days: OverviewDays, enabled: boolean) {
  return useQuery({
    queryKey: [...PARENT_KEY, 'overview', days],
    queryFn: () => api.get<ParentOverview>('/api/student/parent/overview', { days }),
    enabled,
    placeholderData: keepPreviousData,
    retry: (count, error) => !isApiError(error, 'PARENT_LOCKED') && count < 2,
  });
}

export function useParentSettings(enabled: boolean) {
  return useQuery({
    queryKey: [...PARENT_KEY, 'settings'],
    queryFn: () => api.get<FamilySettings>('/api/student/parent/settings'),
    enabled,
    retry: (count, error) => !isApiError(error, 'PARENT_LOCKED') && count < 2,
  });
}

/** Gửi mã OTP tới email của tài khoản để đặt hoặc đặt lại PIN (hạn mức do api giữ: 429 nếu gửi quá nhiều). */
export function useSendPinOtp() {
  const locale = useLocale();
  return useMutation({ mutationFn: () => api.post<{ resendAfterSeconds?: number; expiresInSeconds?: number }>('/api/student/parent/pin/otp', { locale }) });
}

/**
 * Đặt PIN rồi mở khoá luôn bằng PIN vừa đặt (api không tự mở khoá). Làm cả hai trong `mutationFn` chứ không móc vào callback của nơi
 * gọi: màn đặt PIN bị gỡ ngay khi trạng thái làm mới, callback theo từng lần gọi có thể không chạy.
 */
export function useSetPin() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (input: { code: string; pin: string }) => {
      await api.post<unknown>('/api/student/parent/pin', input);
      try {
        await api.post<{ expiresAt?: string }>('/api/student/parent/unlock', { pin: input.pin });
      } catch {
        // PIN đã lưu (OTP đã dùng, không đặt lại được): mở khoá lỗi (429, mạng) thì màn sang ô nhập PIN để phụ huynh nhập lại, không kẹt ở form đặt PIN.
      }
    },
    // Cả khi mở khoá lỗi: PIN đã được lưu ở lời gọi đầu, nên màn phải sang ô nhập PIN chứ không kẹt ở form đặt PIN (mã OTP đã dùng).
    onSettled: () => queryClient.invalidateQueries({ queryKey: PARENT_KEY }),
  });
}

export function useUnlock() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (pin: string) => api.post<{ expiresAt?: string }>('/api/student/parent/unlock', { pin }),
    // Sai PIN cũng đổi trạng thái (đếm lần sai, khoá tạm): luôn đọc lại.
    onSettled: () => queryClient.invalidateQueries({ queryKey: PARENT_STATUS_KEY }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: PARENT_KEY }),
  });
}

export function useLock() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.post<unknown>('/api/student/parent/lock'),
    onSuccess: async () => {
      // Đổi màn về ô nhập PIN TRƯỚC, rồi mới bỏ dữ liệu phụ huynh khỏi bộ nhớ (máy dùng chung trong nhà, em không được thấy lại).
      // Bỏ trước thì các truy vấn đang hiện bị dựng lại bằng cookie đã xoá và báo 403 một nhịp.
      await queryClient.invalidateQueries({ queryKey: PARENT_STATUS_KEY });
      // Mọi dữ liệu phụ huynh (tổng quan, cài đặt, nhật ký và sổ AI Credit...) trừ trạng thái khoá.
      queryClient.removeQueries({ queryKey: PARENT_KEY, predicate: (query) => query.queryKey[PARENT_KEY.length] !== PARENT_STATUS_KEY[PARENT_KEY.length] });
    },
  });
}

export function useSaveSettings() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (settings: { dailyLimitMinutes: number | null; curfewFrom: string | null; leaderboardHidden: boolean; aiEnabled: boolean; weeklyReport: boolean; sensorsEnabled: boolean }) =>
      api.put<FamilySettings>('/api/student/parent/settings', settings),
    onSuccess: (saved) => {
      queryClient.setQueryData([...PARENT_KEY, 'settings'], saved);
      // Công tắc cảm biến của Xưởng App đổi theo cài đặt (K9a).
      void queryClient.invalidateQueries({ queryKey: SENSORS_KEY });
      // Em ẩn khỏi bảng xếp hạng và giới hạn giờ học đổi theo cài đặt.
      void queryClient.invalidateQueries({ queryKey: ['student', 'progress'] });
    },
  });
}

/**
 * Phiên phụ huynh hết hạn giữa chừng (403 `PARENT_LOCKED` ở bất kỳ lời gọi nào): đọc lại trạng thái để màn quay về ô nhập PIN. Trả
 * `true` khi lỗi là loại đó (nơi gọi ẩn câu lỗi thô vì màn sắp đổi).
 */
export function useLockedWatcher(error: unknown): boolean {
  const queryClient = useQueryClient();
  const locked = isApiError(error, 'PARENT_LOCKED');
  useEffect(() => {
    if (locked) void queryClient.invalidateQueries({ queryKey: PARENT_STATUS_KEY });
  }, [locked, queryClient]);
  return locked;
}
