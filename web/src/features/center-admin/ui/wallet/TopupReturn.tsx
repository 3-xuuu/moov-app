'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect } from 'react';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { centerUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type ReturnInfo = components['schemas']['ReturnInfo'];

/**
 * Trang VNPAY trả về (trang Moov): hỏi api đơn này của trung tâm nào rồi chuyển sang Ví của trung tâm đó với `?order=`.
 * Tham số `vnp_*` VNPAY gắn vào link bị bỏ qua: kết quả thật là IPN, Ví đọc trạng thái đơn từ api.
 */
export function TopupReturn({ orderId }: { orderId: string }) {
  const t = useTranslations('centerAdmin.wallet.return');
  const errorText = useErrorMessage();
  const origin = useOrigin();
  const info = useQuery({
    queryKey: ['public', 'topups', orderId],
    queryFn: () => api.get<ReturnInfo>(`/api/public/payments/topups/${encodeURIComponent(orderId)}`),
    retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 2,
  });
  const slug = info.data?.centerSlug;
  // Bị từ chối vì mã giảm giá hết lượt: ở lại đây mà nói rõ, không chuyển đi.
  const refused = info.data?.promoRefused === true && info.data.status !== 'PAID';
  const target = slug && origin && !refused ? centerUrl(origin, slug, `/admin/wallet?order=${encodeURIComponent(orderId)}`) : null;

  // replace: nút Back của trình duyệt không quay lại trang trung chuyển này.
  useEffect(() => {
    if (target) window.location.replace(target);
  }, [target]);

  if (info.isError && !info.data) {
    const missing = info.error instanceof ApiError && (info.error.status === 404 || info.error.status === 400);
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{missing ? t('notFound') : errorText(info.error)}</Notice>
        {missing ? null : <Button onClick={() => info.refetch()}>{t('retry')}</Button>}
      </div>
    );
  }
  if (refused) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{t('refused')}</Notice>
        {slug && origin ? (
          <a href={centerUrl(origin, slug, '/admin/wallet/topup')} className="inline-flex min-h-11 items-center font-semibold text-site-navy underline underline-offset-2">
            {t('newOrder')}
          </a>
        ) : null}
      </div>
    );
  }
  return (
    <div className="flex flex-col items-start gap-3">
      <p role="status" className="text-[15px] text-site-muted">
        {t('redirecting')}
      </p>
      {target ? (
        <a href={target} className="font-semibold text-site-navy underline underline-offset-2">
          {t('openWallet')}
        </a>
      ) : null}
    </div>
  );
}
