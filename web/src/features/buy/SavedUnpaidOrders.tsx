'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { useMinorMoney } from '@/features/promo/usePromo';
import { Notice } from '@/shared/ui/Notice';
import { readOrder, savedOrdersWithCode, type PublicOrder } from './buyApi';
import { CancelOrder } from './CancelOrder';

const LINK = 'inline-flex min-h-11 items-center justify-center rounded-xl border-2 border-site-lift bg-white px-4 text-base font-semibold text-site-navy focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';

/**
 * Mã giảm giá đã dùng hết lượt của người mua (409 `PROMO_ALREADY_USED`) mà TRÌNH DUYỆT NÀY còn một đơn chưa trả dùng đúng mã đó: cho mở hay huỷ đơn ấy. Không
 * tra theo email, nên không lộ email nào đang có đơn.
 */
export function SavedUnpaidOrders({ code, onCancelled }: { code: string; onCancelled: () => void }) {
  const t = useTranslations('buy.earlier');
  const money = useMinorMoney();
  const [cancelled, setCancelled] = useState<PublicOrder | null>(null);
  const orders = useQuery({
    queryKey: ['public', 'shop', 'saved-unpaid', code],
    gcTime: 0,
    queryFn: async () => {
      // Tối đa 5 đơn: mỗi đơn một lượt đọc công khai, có hạn mức theo IP.
      const read = await Promise.allSettled(
        savedOrdersWithCode(code)
          .slice(0, 5)
          .map(async (saved) => ({ ...saved, order: await readOrder(saved.orderId, saved.token) })),
      );
      return read.flatMap((r) => (r.status === 'fulfilled' && r.value.order.status === 'PENDING' && !r.value.order.promoRefused ? [r.value] : []));
    },
  });

  return (
    <>
      {cancelled ? <Notice tone="success">{t(cancelled.provider === 'VNPAY' || cancelled.provider === 'STRIPE' ? 'cancelledLater' : 'cancelled')}</Notice> : null}
      {(orders.data ?? []).map(({ orderId, token, order }) => (
        <div key={orderId} className="flex flex-col gap-2 rounded-2xl bg-white p-3">
          <p className="text-base">{t('pending', { ref: order.ref ?? '', amount: money(order.amountMinor, order.currency) })}</p>
          <div className="flex flex-wrap gap-2">
            <Link href={`/buy/orders/${orderId}`} className={LINK}>
              {t('open')}
            </Link>
            {order.upgrade || order.trial ? null : (
              <CancelOrder
                orderId={orderId}
                token={token}
                className={LINK}
                onCancelled={(result) => {
                  setCancelled(result);
                  onCancelled();
                  void orders.refetch();
                }}
                onFailed={() => void orders.refetch()}
              />
            )}
          </div>
        </div>
      ))}
    </>
  );
}
