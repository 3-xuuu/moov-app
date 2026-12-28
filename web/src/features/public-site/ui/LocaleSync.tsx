'use client';

import { useLocale } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useEffect } from 'react';

/**
 * Layout gốc (giữ chuỗi của client component) không render lại khi chuyển trang trong app. Vào bằng `?lang=` khác cookie rồi bấm sang trang khác thì server render tiếng
 * của cookie còn client vẫn giữ tiếng cũ: lệch thì tải lại dữ liệu từ server.
 */
export function LocaleSync({ serverLocale }: { serverLocale: string }) {
  const clientLocale = useLocale();
  const router = useRouter();
  useEffect(() => {
    if (clientLocale !== serverLocale) router.refresh();
  }, [clientLocale, serverLocale, router]);
  return null;
}
