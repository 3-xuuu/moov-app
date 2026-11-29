'use client';

import { useEffect, useState } from 'react';
import { useStudentMe } from '../ui/useStudentMe';
import { lastStudent, rememberStudent } from './store';

/**
 * Id học sinh cho phần ngoại tuyến (U17). Bình thường là học sinh đang đăng nhập (và được nhớ lại trên máy). Mở app khi mất mạng thì `me` lỗi mạng (không phải
 * "chưa đăng nhập") và dùng em đã nhớ: bài đã giữ và hàng đợi nộp bài mở được, còn mọi thứ cần api thì vẫn báo mất mạng.
 */
export function useOfflineStudentId(): string | undefined {
  const me = useStudentMe();
  const live = me.data?.student?.id;
  const [held, setHeld] = useState<string | null>(null);
  const failed = me.isError;
  useEffect(() => {
    if (live) void rememberStudent(live);
    else if (failed) void lastStudent().then(setHeld);
  }, [live, failed]);
  return live ?? (failed ? (held ?? undefined) : undefined);
}
