'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { useStudentMe } from '../ui/useStudentMe';
import { clearOtherStudents } from './store';
import { flushAttempts, onAttemptsSent, refreshPending } from './sync';

/**
 * Gắn một lần ở layout học sinh (U17): mỗi lần học sinh đã đăng nhập mở app, và mỗi khi có mạng trở lại hay tab hiện lại, xoá dữ liệu ngoại tuyến của em khác trên máy này rồi
 * gửi lại các lần nộp đang giữ. Gửi xong thì tải lại tiến độ (trang chủ, nhiệm vụ, lịch sử...) vì XP và huy hiệu của các lần nộp đó mới được tính.
 */
export function OfflineRuntime() {
  const me = useStudentMe();
  const queryClient = useQueryClient();
  const studentId = me.data?.student?.id;

  useEffect(() => {
    if (!studentId) return;
    let cancelled = false;
    const sync = async () => {
      if (!navigator.onLine) return;
      await flushAttempts(studentId);
    };
    // Gửi xong (từ đây, từ hẹn gửi lại hay từ ngay sau khi giữ): tải lại tiến độ, vì XP và huy hiệu của các lần nộp đó mới được tính.
    const stopListening = onAttemptsSent(() => {
      if (!cancelled) void queryClient.invalidateQueries({ queryKey: ['student'] });
    });
    void (async () => {
      await clearOtherStudents(studentId);
      await refreshPending(studentId);
      await sync();
    })();
    const onVisible = () => {
      if (document.visibilityState === 'visible') void sync();
    };
    window.addEventListener('online', sync);
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      cancelled = true;
      stopListening();
      window.removeEventListener('online', sync);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [studentId, queryClient]);

  return null;
}
