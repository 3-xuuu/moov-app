'use client';

import { useEffect, useState } from 'react';

/** Đếm ngược tới lúc được gửi lại mã. Số giây chờ do api trả về sau mỗi lần gửi. */
export function useResendCountdown() {
  const [secondsLeft, setSecondsLeft] = useState(0);
  // Đếm ngược để mở lại nút gửi mã. Chỉ chạy khi còn thời gian chờ.
  useEffect(() => {
    if (secondsLeft <= 0) return;
    const timer = setTimeout(() => setSecondsLeft((s) => s - 1), 1000);
    return () => clearTimeout(timer);
  }, [secondsLeft]);
  const time = `${Math.floor(secondsLeft / 60)}:${String(secondsLeft % 60).padStart(2, '0')}`;
  return { secondsLeft, time, start: (seconds: number | undefined) => setSecondsLeft(seconds ?? 60) };
}
