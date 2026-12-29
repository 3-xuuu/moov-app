'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useRef } from 'react';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ISSUE_OPTIONS_KEY } from '../issueOptions';
import { TOPUP_LIST_KEY, useTopupOrder, WALLET_KEY } from './queries';

/**
 * Kết quả của đơn vừa nạp (`?order=` khi VNPAY trả về). Nguồn sự thật là IPN, không phải tham số VNPAY gắn vào link quay
 * về: màn này chỉ hỏi api trạng thái đơn, mỗi 3 giây khi còn chờ. Đơn PAID thì làm mới ví, sổ và số dư ở chip, form tạo lô.
 */
export function TopupStatus({ orderId, onDismiss }: { orderId: string; onDismiss: () => void }) {
  const t = useTranslations('centerAdmin.wallet.order');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const { order, gaveUp } = useTopupOrder(orderId);
  const status = order.data?.status;
  // Hết chờ: đã trả, hỏng, hết hạn, hay cổng từ chối thu vì mã giảm giá.
  const settled = status !== undefined && (status !== 'PENDING' || !!order.data?.promoRefused);

  // Đồng bộ cache khác khi đơn chuyển từ PENDING sang PAID ngay trên màn này (không phải state suy ra: là việc với hệ ngoài
  // React). Đơn đã PAID từ lần đọc đầu thì ví, sổ và số dư mở cùng lúc đã là số mới, không đọc lại lần nữa.
  const sawPending = useRef(false);
  useEffect(() => {
    if (!settled) {
      if (status === 'PENDING') sawPending.current = true;
      return;
    }
    if (!sawPending.current) return;
    sawPending.current = false;
    // Lịch sử nạp đang cạnh đó còn ghi "chờ": đọc lại dù kết quả là gì.
    void queryClient.invalidateQueries({ queryKey: TOPUP_LIST_KEY });
    if (status !== 'PAID') return;
    void queryClient.invalidateQueries({ queryKey: WALLET_KEY });
    void queryClient.invalidateQueries({ queryKey: ISSUE_OPTIONS_KEY });
  }, [status, settled, queryClient]);

  const credits = format.number(order.data?.credits ?? 0);
  // Tiền theo tiền tệ của đơn (số nhỏ nhất: VND x 100, hoặc cent USD): đơn PayPal có `amountVnd` = 0.
  const currency = order.data?.currency ?? 'VND';
  const amount = format.number((order.data?.amountMinor ?? 0) / 100, { style: 'currency', currency });
  // Cổng suy ra từ tiền tệ (VND là VNPAY, USD là PayPal): đơn không mang tên cổng.
  const provider = currency === 'VND' ? 'VNPAY' : 'PayPal';
  const close = (
    <Button variant="ghost" onClick={onDismiss}>
      {t('dismiss')}
    </Button>
  );
  const again = (
    <Link href="/admin/wallet/topup" className="font-semibold underline underline-offset-2">
      {t('again')}
    </Link>
  );

  if (order.isPending) return <Notice>{t('checking')}</Notice>;
  // Lượt hỏi lại nền bị lỗi mà đã có trạng thái thì giữ trạng thái đang hiện.
  if (!order.data) {
    return (
      <ErrorNotice
        error={order.error}
        message={
          <span className="flex flex-wrap items-center justify-between gap-2">
            {errorText(order.error)}
            <span className="flex gap-2">
              <Button onClick={() => order.refetch()}>{t('retry')}</Button>
              {close}
            </span>
          </span>
        }
      />
    );
  }

  // Cổng từ chối thu tiền vì mã giảm giá hết lượt: không "đang chờ xác nhận".
  if (order.data.promoRefused && status !== 'PAID') {
    return (
      <Notice tone="error">
        <span className="flex flex-wrap items-center justify-between gap-2">
          <span>
            {t('refused')} {again}
          </span>
          {close}
        </span>
      </Notice>
    );
  }

  switch (status) {
    case 'PAID':
      return (
        <Notice tone="success">
          <span className="flex flex-wrap items-center justify-between gap-2">
            {t('paid', { credits })}
            {close}
          </span>
        </Notice>
      );
    case 'PENDING':
      return (
        <Notice>
          <span className="flex flex-wrap items-center justify-between gap-2">
            {gaveUp ? t('pendingLong', { credits, provider }) : t('pending', { credits, amount, provider })}
            {gaveUp ? (
              <Button pending={order.isFetching} onClick={() => order.refetch()}>
                {t('check')}
              </Button>
            ) : null}
          </span>
        </Notice>
      );
    case 'EXPIRED':
      return (
        <Notice tone="error">
          <span className="flex flex-wrap items-center justify-between gap-2">
            <span>
              {t('expired', { credits })} {again}
            </span>
            {close}
          </span>
        </Notice>
      );
    default:
      // FAILED, CANCELLED: tiền chưa thu, ví không đổi.
      return (
        <Notice tone="error">
          <span className="flex flex-wrap items-center justify-between gap-2">
            <span>
              {t('failed', { credits })} {again}
            </span>
            {close}
          </span>
        </Notice>
      );
  }
}
