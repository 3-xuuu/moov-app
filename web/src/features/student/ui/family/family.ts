'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocale } from 'next-intl';
import { ApiError, api } from '@/shared/api/http';
import { PARENT_KEY } from '../hub/keys';
import { dropLastingRequests, unlessAborted, useRequestAbort } from '../child/childAuth';
import type { StudentSession } from '../useStudentMe';

/** Hồ sơ con để chọn (api `FamilyAuthController`): `name` có thể rỗng với hồ sơ cũ chưa đặt tên. */
export type Profile = { id: string; name: string | null; avatar: string | null; owner?: boolean };
export type Profiles = { profiles: Profile[]; pinRequired: boolean };

/** Hồ sơ con trong chế độ phụ huynh (api `FamilyParentController`). */
/** `username` trống là con chưa bật đăng nhập bằng tên (Nhóm 19). */
export type FamilyChild = { id: string; name: string | null; avatar: string | null; owner: boolean; current: boolean; username: string | null };

export const FAMILY_PROFILES_KEY = ['student', 'family', 'profiles'] as const;
export const FAMILY_CHILDREN_KEY = [...PARENT_KEY, 'family'] as const;

/**
 * Các hồ sơ của gia đình đang đăng nhập trên máy này (phiên gia đình, cookie moov_fs). Không có phiên (máy riêng của con, hay chưa đăng nhập bằng email
 * trên máy này) là 401: coi như không có gia đình để đổi, không phải lỗi.
 */
export function useFamilyProfiles(enabled = true) {
  return useQuery({
    queryKey: FAMILY_PROFILES_KEY,
    enabled,
    retry: false,
    queryFn: async (): Promise<Profiles | null> => {
      try {
        return await api.get<Profiles>('/api/student/auth/profiles');
      } catch (error) {
        if (error instanceof ApiError && error.status === 401) return null;
        throw error;
      }
    },
  });
}

/** Chọn hồ sơ (kèm PIN nếu đã quá cửa sổ sau OTP). Thành công thì api đã đặt cookie phiên học của hồ sơ đó, nên rời màn chọn thì bỏ request (trả null). */
export function useSelectProfile() {
  const request = useRequestAbort();
  return useMutation({
    mutationFn: ({ id, pin }: { id: string; pin?: string }) => {
      dropLastingRequests();
      const signal = request.start();
      return unlessAborted(signal, () => api.post<StudentSession>(`/api/student/auth/profiles/${id}/select`, pin ? { pin } : {}, signal));
    },
  });
}

/** "Máy riêng của con": thu hồi phiên gia đình của máy này. */
export function useLeaveFamily() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.post<void>('/api/student/auth/family/leave'),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: FAMILY_PROFILES_KEY }),
  });
}

export function useFamilyChildren(enabled: boolean) {
  return useQuery({ queryKey: FAMILY_CHILDREN_KEY, queryFn: () => api.get<FamilyChild[]>('/api/student/parent/family'), enabled, retry: false });
}

export function useSaveChild() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, name, avatar }: { id?: string; name: string; avatar: string }) =>
      id ? api.put<FamilyChild>(`/api/student/parent/family/children/${id}`, { name, avatar }) : api.post<FamilyChild>('/api/student/parent/family/children', { name, avatar }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: FAMILY_CHILDREN_KEY });
      void queryClient.invalidateQueries({ queryKey: FAMILY_PROFILES_KEY });
    },
  });
}

/** Bước 1 gắn tài khoản có sẵn: gửi mã OTP tới email của gia đình và email tài khoản kia. */
export function useAttachOtp() {
  const locale = useLocale();
  return useMutation({ mutationFn: (email: string) => api.post<void>('/api/student/parent/family/attach/otp', { email, locale }) });
}

/** Bước 2: nhập mã của cả hai email để gắn. Thành công thì hồ sơ đó vào danh sách con của gia đình. */
export function useAttach() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { email: string; codeOwn: string; codeOther: string }) => api.post<FamilyChild>('/api/student/parent/family/attach', input),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: FAMILY_CHILDREN_KEY });
      void queryClient.invalidateQueries({ queryKey: FAMILY_PROFILES_KEY });
    },
  });
}

export function useRemoveChild() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => api.del<void>(`/api/student/parent/family/children/${id}`),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: FAMILY_CHILDREN_KEY });
      void queryClient.invalidateQueries({ queryKey: FAMILY_PROFILES_KEY });
    },
  });
}
