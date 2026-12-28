'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { useMinorMoney } from '@/features/promo/usePromo';
import { Notice } from '@/shared/ui/Notice';
import { isApiError } from '@/shared/api/http';
import { readSavedOrders, type PublicOrder } from './buyApi';
import { CancelOrder } from './CancelOrder';

const LINK = 'inline-flex min-h-11 items-center justify-center rounded-xl border-2 border-site-lift bg-white px-4 text-base font-semibold text-site-navy focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';

/**
 * Lời báo đã huỷ. Nơi gọi giữ và vẽ nó, không phải ô bên dưới: hỏi lại giá làm ô bị gỡ (truy vấn chưa có dữ liệu thì xoá lỗi trong lúc hỏi).
 * Cổng còn link sống (VNPAY, Stripe) thì mã chỉ được trả lại khi link hết hạn.
 */
export function CancelledNotice({ order }: { order: PublicOrder }) {
  const t = useTranslations('buy.earlier');
  return <Notice tone="success">{t(order.provider === 'VNPAY' || order.provider === 'STRIPE' ? 'cancelledLater' : 'cancelled')}</Notice>;
}

/**
 * Mã giảm giá không dùng được nữa (409 `PROMO_ALREADY_USED`, `PROMO_USED_UP`) mà TRÌNH DUYỆT NÀY có đơn dùng đúng mã đó: đơn chưa trả thì cho mở hay huỷ, đơn
 * đã trả thì nói rõ để người mua không trả lần nữa. Không tra theo email, nên không lộ email nào đang có đơn.
 */
export function SavedUnpaidOrders({ code, onCancelled }: { code: string; onCancelled: (orderId: string, order: PublicOrder) => void }) {
  const t = useTranslations('buy.earlier');
  const money = useMinorMoney();
  // Đơn mà lúc bấm huỷ thì tiền vừa về: nhớ riêng, lượt đọc lại có lỗi thì lời báo vẫn còn.
  const [justPaid, setJustPaid] = useState<Array<{ orderId: string; ref: string; product: string }>>([]);
  const orders = useQuery({
    queryKey: ['public', 'shop', 'saved-unpaid', code],
    gcTime: 0,
    queryFn: async () => (await readSavedOrders(({ request }) => request.promoCode?.trim().toUpperCase() === code))
      .filter(({ order }) => order.status === 'PAID' || (order.status === 'PENDING' && !order.promoRefused)),
  });
  const rows = orders.data ?? [];
  const paid = [
    ...rows.filter(({ order }) => order.status === 'PAID').map(({ orderId, order }) => ({ orderId, ref: order.ref ?? '', product: order.productName ?? '' })),
    ...justPaid.filter((known) => !rows.some((row) => row.orderId === known.orderId && row.order.status === 'PAID')),
  ];
  const unpaid = rows.filter(({ orderId, order }) => order.status === 'PENDING' && !paid.some((p) => p.orderId === orderId));

  return (
    <>
      {paid.map(({ orderId, ref, product }) => (
        <div key={orderId} role="status" className="flex flex-col gap-2 rounded-2xl bg-pill-warning-bg p-3 text-pill-warning-ink">
          <p className="text-base font-semibold">{t('paid', { ref, product })}</p>
          <Link href={`/buy/orders/${orderId}`} className={LINK}>
            {t('open')}
          </Link>
        </div>
      ))}
      {unpaid.map(({ orderId, token, order }) => (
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
                  onCancelled(orderId, result);
                  void orders.refetch();
                }}
                onFailed={(error) => {
                  if (isApiError(error, 'ORDER_ALREADY_PAID')) setJustPaid((list) => [...list, { orderId, ref: order.ref ?? '', product: order.productName ?? '' }]);
                  void orders.refetch();
                }}
              />
            )}
          </div>
        </div>
      ))}
    </>
  );
}
