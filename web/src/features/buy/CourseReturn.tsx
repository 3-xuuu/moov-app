'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect } from 'react';
import { api, ApiError } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/**
 * Trang VNPAY đưa khách về (trang Moov, vì merchant VNPAY cấu hình theo một tên miền): hỏi api đơn cổng này thuộc trung tâm nào rồi chuyển khách sang
 * trang đơn mua ở host của trung tâm, nơi giữ token xem đơn. Kết quả thật là IPN của VNPAY, không phải tham số `vnp_*` gắn vào link này.
 */
export function CourseReturn({ orderId }: { orderId: string }) {
  const t = useTranslations('buy.return');
  const errorText = useErrorMessage();
  const link = useQuery({
    queryKey: ['public', 'course-return', orderId],
    queryFn: () => api.get<{ url?: string }>(`/api/public/payments/course-returns/${encodeURIComponent(orderId)}`),
    retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 2,
  });
  const url = link.data?.url;
  // replace: nút Back của trình duyệt không quay lại trang trung chuyển này.
  useEffect(() => {
    if (url) window.location.replace(url);
  }, [url]);

  if (link.isError) {
    const missing = link.error instanceof ApiError && (link.error.status === 404 || link.error.status === 400);
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{missing ? t('notFound') : errorText(link.error)}</Notice>
        {missing ? null : <Button onClick={() => link.refetch()}>{t('retry')}</Button>}
      </div>
    );
  }
  return (
    <div className="flex flex-col items-start gap-3">
      <p role="status" className="text-[15px] text-site-muted">{t('redirecting')}</p>
      {url ? <a href={url} className="font-semibold text-site-navy underline underline-offset-2">{t('open')}</a> : null}
    </div>
  );
}
