'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { claimPendingReferral } from './referral';
import { useStudentMe } from './useStudentMe';

/**
 * Thử lại việc dùng mã mời còn trong cookie (`moov_ref`, từ link `/moi/<mã>`) mỗi lần học sinh đã đăng nhập mở app: lần gọi ngay sau khi kích hoạt
 * (`ActivateScreen`) có thể thất bại tạm thời (mất mạng, 429, 5xx) và cookie được giữ lại. Không có cookie thì không làm gì (không gọi api).
 */
export function ReferralClaimer() {
  const me = useStudentMe();
  const queryClient = useQueryClient();
  const signedIn = !!me.data;
  useEffect(() => {
    if (!signedIn) return;
    void claimPendingReferral().then(() => queryClient.invalidateQueries({ queryKey: ['student', 'referrals'] }));
  }, [signedIn, queryClient]);
  return null;
}
