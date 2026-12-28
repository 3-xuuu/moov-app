'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { InvoiceStatusBlock } from '@/features/invoice/ui/BuyerInvoice';
import type { InvoiceBody, InvoiceSummary } from '@/features/invoice/useInvoiceDraft';
import { useMinorMoney } from '@/features/promo/usePromo';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { TOPUP_PAGE_SIZE, useTopupOrders, type TopupOrder } from './queries';

const TONES = { PENDING: 'warning', PAID: 'positive', FAILED: 'negative', CANCELLED: 'neutral', EXPIRED: 'neutral' } as const;

/** Đơn nạp của trung tâm: số code, số tiền (kèm mã giảm giá), trạng thái và hoá đơn (xin, gửi lại, số và link khi đã xuất). */
export function TopupHistory() {
  const t = useTranslations('centerAdmin.wallet.history');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [page, setPage] = useState(0);
  const orders = useTopupOrders(page);
  const items = orders.data?.items ?? [];
  const pages = Math.max(1, Math.ceil((orders.data?.total ?? 0) / TOPUP_PAGE_SIZE));

  return (
    <section aria-labelledby="topup-history" className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 id="topup-history" className="text-base font-semibold">
        {t('title')}
      </h2>
      {orders.isPending ? (
        <p role="status" className="mt-3 text-sm text-muted">{tCommon('loading')}</p>
      ) : orders.isError && !orders.data ? (
        <div className="mt-3 flex flex-col items-start gap-3">
          <Notice tone="error">{errorText(orders.error)}</Notice>
          <Button onClick={() => orders.refetch()}>{tCommon('retry')}</Button>
        </div>
      ) : items.length === 0 ? (
        <p className="mt-3 text-sm text-muted">{t('empty')}</p>
      ) : (
        <ul className="mt-2 flex flex-col divide-y divide-rule">
          {items.map((order) => (
            <Row key={order.id} order={order} />
          ))}
        </ul>
      )}
      {pages > 1 ? (
        <nav aria-label={t('pages')} className="mt-3 flex items-center justify-between gap-3">
          <Button className="h-11" disabled={page === 0} onClick={() => setPage(page - 1)}>
            {t('previous')}
          </Button>
          <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
          <Button className="h-11" disabled={page >= pages - 1} onClick={() => setPage(page + 1)}>
            {t('next')}
          </Button>
        </nav>
      ) : null}
    </section>
  );
}

function Row({ order }: { order: TopupOrder }) {
  const t = useTranslations('centerAdmin.wallet.history');
  const tPromo = useTranslations('promo');
  const format = useFormatter();
  const money = useMinorMoney();
  const client = useQueryClient();
  const status = (order.status ?? 'PENDING') as keyof typeof TONES;
  return (
    <li className="flex flex-col gap-1.5 py-3">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <span className="num text-sm font-semibold">{t('credits', { credits: format.number(order.credits ?? 0) })}</span>
        <span className="num text-sm">{money(order.amountMinor, order.currency)}</span>
        <StatusPill tone={TONES[status] ?? 'neutral'}>{t(`status.${status}`)}</StatusPill>
        <span className="num ml-auto text-[13px] text-muted">
          {order.createdAt ? format.dateTime(new Date(order.createdAt), { dateStyle: 'short', timeStyle: 'short' }) : ''}
        </span>
      </div>
      {order.promoCode ? <p className="text-[13px] text-muted">{tPromo('applied', { code: order.promoCode, amount: money(order.discountMinor, order.currency) })}</p> : null}
      {order.promoRefused ? <p className="text-[13px] text-negative">{t('refused')}</p> : null}
      <InvoiceStatusBlock
        plain
        defaultType="COMPANY"
        summary={order.promoRefused ? undefined : order.invoice}
        save={(body: InvoiceBody) => api.put<InvoiceSummary>(`/api/admin/topups/${encodeURIComponent(order.id ?? '')}/invoice`, body)}
        onSaved={() => void client.invalidateQueries({ queryKey: ['admin', 'topups'] })}
      />
    </li>
  );
}
