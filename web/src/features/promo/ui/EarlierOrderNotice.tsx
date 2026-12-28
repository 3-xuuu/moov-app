'use client';

import { useMutation } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect, useState } from 'react';
import { isApiError } from '@/shared/api/http';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { forgetOrder, recallOrder, type EarlierOrder } from '../earlierOrder';
import { useMinorMoney, type Promo } from '../usePromo';
import { useHeldUntil } from './PromoField';

/**
 * Mã đang được giữ cho một đơn chưa trả của chính người mua: nói giữ tới mấy giờ và, khi trình duyệt này còn nhớ đơn đó, cho đi tiếp nếu link còn trả được.
 *
 * @param resume gửi lại đúng đơn đó; trả link thanh toán, hay `undefined` khi đơn không còn link
 */
export function EarlierOrderNotice(props: Props) {
  // Theo từng mã: lỗi và lời báo "đơn cũ không trả được nữa" của mã này không dính sang mã khác.
  return <CodeNotice key={props.promo.applied ?? ''} {...props} />;
}

type Props = { promo: Promo; scope: string; resume: (order: EarlierOrder, code: string) => Promise<string | undefined> };

function CodeNotice({ promo, scope, resume }: Props) {
  const t = useTranslations('promo.buyer');
  const errorText = useErrorMessage();
  const money = useMinorMoney();
  const heldUntil = useHeldUntil();
  const [gone, setGone] = useState<string | null>(null);
  const code = promo.applied ?? '';
  const go = useMutation({
    mutationFn: (order: EarlierOrder) => resume(order, code),
    onSuccess: (url, order) => {
      if (url) {
        window.location.assign(url);
        return;
      }
      forgetOrder(scope, code);
      setGone(order.requestId);
    },
  });
  // Sang cổng rồi bấm Back: trang khôi phục từ bộ nhớ đệm vẫn giữ nút đang chờ.
  const { reset } = go;
  useEffect(() => {
    const restore = (event: PageTransitionEvent) => {
      if (event.persisted) reset();
    };
    window.addEventListener('pageshow', restore);
    return () => window.removeEventListener('pageshow', restore);
  }, [reset]);
  if (!isApiError(promo.error, 'PROMO_HELD')) return null;
  const time = heldUntil(promo.error.details.until);
  const earlier = recallOrder(scope, code);

  return (
    <div className="flex flex-col items-start gap-2 rounded-[var(--radius-card)] bg-pill-warning-bg p-3 text-sm text-pill-warning-ink">
      <p>{t('heldUntil', { time })}</p>
      {gone && (!earlier || earlier.requestId === gone) ? <p role="alert">{t('earlierGone', { time })}</p> : null}
      {go.isError ? <p role="alert">{errorText(go.error)}</p> : null}
      {earlier && earlier.requestId !== gone ? (
        <button
          type="button"
          onClick={() => go.mutate(earlier)}
          disabled={go.isPending || (go.isSuccess && go.variables.requestId === earlier.requestId)}
          aria-busy={go.isPending || undefined}
          className="inline-flex min-h-11 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 py-2 font-semibold text-ink hover:bg-raised focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60"
        >
          {t('continueEarlier', { amount: money(earlier.amountMinor, earlier.currency) })}
        </button>
      ) : null}
    </div>
  );
}
