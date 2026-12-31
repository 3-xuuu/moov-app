'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import { clearOffline, confirmSignOut } from '../offline/sync';
import { disablePush } from '../push/pushClient';
import { dropLastingRequests, enterSession, forgetTempPassword } from './child/childAuth';
import { useStudentMe } from './useStudentMe';

/**
 * Đăng xuất học sinh, một chỗ cho mọi màn (Em, kích hoạt, đặt mật khẩu mới).
 *
 * @param pendingMessage câu hỏi khi còn bài làm lúc mất mạng chưa gửi được
 * @param onDone việc của riêng màn sau khi đã đăng xuất (ví dụ về trang chủ)
 */
export function useSignOut(pendingMessage: (count: number) => string, onDone?: () => void) {
  const studentId = useStudentMe().data?.student?.id;
  const queryClient = useQueryClient();
  return useMutation({
    // Mất mạng thì báo lỗi ngay, không treo nút rồi tự đăng xuất lúc có mạng lại.
    networkMode: 'always',
    mutationFn: async () => {
      // Gửi nốt các bài làm lúc mất mạng (cần phiên còn hiệu lực); còn bài chưa gửi được thì hỏi em trước khi xoá.
      if (!(await confirmSignOut(studentId, pendingMessage))) return false;
      // Máy dùng chung: thông báo của em này không được tới em sau. Huỷ đăng ký khi còn phiên (cần đăng nhập để api xoá).
      await disablePush().catch(() => undefined);
      dropLastingRequests();
      await api.post<void>('/api/student/auth/logout');
      return true;
    },
    onSuccess: async (done) => {
      if (!done) return;
      void clearOffline();
      forgetTempPassword();
      // Xoá mọi cache của học sinh (trang chủ, tiến độ, trung tâm...): máy dùng chung, em sau đăng nhập không được thấy dữ liệu của em trước.
      await enterSession(queryClient, null);
      onDone?.();
    },
  });
}
