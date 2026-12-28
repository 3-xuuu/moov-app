'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { AlertIcon, CheckIcon, MailIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useDebounced } from '@/shared/useDebounced';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ORDER_FILTERS, useOrderAction, useShopOrders, type OrderFilter, type ShopOrder } from './queries';
import { ShopFrame } from './ShopTabs';

const TONE = { PENDING: 'warning', PAID: 'positive', EXPIRED: 'neutral', CANCELLED: 'negative' } as const;

/**
 * Đơn mua của phụ huynh (Figma V6-06). Việc chính: đơn chuyển khoản chờ người bán đối chiếu sao kê rồi bấm "Đã nhận tiền", khi đó hệ thống tạo mã và gửi
 * email. Đơn qua cổng thanh toán tự xác nhận nên không có nút. Mỗi đơn ghi rõ nó trỏ tới tài khoản nào: đổi tài khoản nhận tiền không đổi đơn đang chờ.
 */
export function OrdersScreen() {
  const t = useTranslations('centerAdmin.shop.orders');
  const tPromo = useTranslations('promo');
  const errorText = useErrorMessage();
  const format = useFormatter();
  const [filter, setFilter] = useState<OrderFilter>('ALL');
  const [search, setSearch] = useState('');
  const q = useDebounced(search.trim(), 300);
  const orders = useShopOrders(filter, q);
  const action = useOrderAction();
  const [notice, setNotice] = useState<string | null>(null);
  const [asking, setAsking] = useState<{ order: ShopOrder; kind: 'mark-paid' | 'cancel' } | null>(null);

  const rows = orders.data?.pages.flatMap((p) => p.items ?? []) ?? [];
  const total = orders.data?.pages[0]?.total ?? 0;
  const amount = (minor: number | undefined, currency: string | undefined) =>
    currency === 'VND'
      ? format.number((minor ?? 0) / 100, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 })
      : format.number((minor ?? 0) / 100, { style: 'currency', currency: currency ?? 'USD' });
  const money = (o: ShopOrder) => amount(o.amountMinor, o.currency);

  return (
    <ShopFrame>
      <div className="flex flex-col gap-4">
        <p className="max-w-[680px] text-sm text-muted">{t('subtitle')}</p>
        <div className="flex flex-wrap items-end gap-3">
          <div role="group" aria-label={t('col.status')} className="flex flex-wrap gap-2">
            {ORDER_FILTERS.map((f) => (
              <button
                key={f}
                type="button"
                aria-pressed={filter === f}
                onClick={() => setFilter(f)}
                className={`h-9 rounded-full px-3 text-sm font-medium focus-visible:outline-3 focus-visible:outline-offset-2 ${filter === f ? 'bg-primary text-white' : 'border border-control bg-surface text-ink hover:bg-raised'}`}
              >
                {t(`filters.${f}`)}
              </button>
            ))}
          </div>
          <TextField label={t('search')} value={search} onChange={(e) => setSearch(e.target.value)} className="w-full max-w-[260px]" />
        </div>
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {action.isError && !asking ? <Notice tone="error">{errorText(action.error)}</Notice> : null}

        {orders.isPending ? (
          <p role="status" className="text-sm text-muted">…</p>
        ) : orders.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(orders.error)}</Notice>
            <Button onClick={() => orders.refetch()}>{t('back')}</Button>
          </div>
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-6 text-sm text-muted">{t('empty')}</p>
        ) : (
          <div className="overflow-x-auto rounded-[var(--radius-card)] border border-control bg-surface">
            <table className="w-full min-w-[880px] text-left text-sm">
              <thead className="bg-raised text-muted">
                <tr>
                  {(['order', 'product', 'buyer', 'amount', 'status', 'actions'] as const).map((c) => (
                    <th key={c} scope="col" className="px-4 py-3 font-medium">{t(`col.${c}`)}</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {rows.map((o) => {
                  const gateway = o.provider !== 'BANK_QR';
                  const status = (o.status ?? 'PENDING') as keyof typeof TONE;
                  // Người mua huỷ sau khi đã chuyển tiền thì vẫn phải xác nhận được.
                  const buyerCancelled = status === 'CANCELLED' && o.cancelledByBuyer;
                  return (
                    <tr key={o.id} className="border-t border-control align-top">
                      <td className="px-4 py-3">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="num font-semibold">{o.ref}</span>
                          {o.upgrade ? <StatusPill tone="accent">{t('upgrade')}</StatusPill> : null}
                          {o.trial ? <StatusPill tone="accent">{t('trial')}</StatusPill> : null}
                        </div>
                        <div className="text-xs text-muted">{format.dateTime(new Date(o.createdAt ?? 0), { dateStyle: 'medium', timeStyle: 'short' })}</div>
                      </td>
                      <td className="px-4 py-3">
                        <div className="font-medium">{o.productName}</div>
                        <div className="text-xs text-muted">{t(`provider.${(o.provider ?? 'BANK_QR') as 'BANK_QR'}`)}{o.transferAccount ? ` · ${t('transferTo', { account: o.transferAccount })}` : ''}</div>
                      </td>
                      <td className="px-4 py-3">
                        <div className="break-all">{o.buyerEmail}</div>
                        {o.childName ? <div className="text-xs text-muted">{t('child', { name: o.childName })}</div> : null}
                      </td>
                      <td className="num px-4 py-3 font-semibold">
                        {money(o)}
                        {o.promoCode ? <div className="max-w-[220px] text-xs font-normal text-muted">{tPromo('applied', { code: o.promoCode, amount: amount(o.discountMinor, o.currency) })}</div> : null}
                      </td>
                      <td className="px-4 py-3">
                        <StatusPill tone={TONE[status] ?? 'neutral'}>{t(`status.${status}`)}</StatusPill>
                        {o.codeActivated ? <div className="mt-1 text-xs text-muted">{t('codeActivated')}</div> : null}
                        {buyerCancelled ? <div className="mt-1 text-xs text-muted">{t('cancelledByBuyer')}</div> : null}
                      </td>
                      <td className="px-4 py-3">
                        <div className="flex flex-wrap gap-2">
                          {!gateway && (status === 'PENDING' || status === 'EXPIRED' || buyerCancelled) ? (
                            <Button variant="primary" onClick={() => { action.reset(); setAsking({ order: o, kind: 'mark-paid' }); }}>
                              <CheckIcon />
                              {t('markPaid')}
                            </Button>
                          ) : null}
                          {gateway && status === 'PENDING' ? <span className="text-xs text-muted">{t('gatewayNote')}</span> : null}
                          {/* Đơn qua cổng: huỷ ở đây không đóng link của cổng, người mua vẫn trả được và mã vẫn phát; đơn tự hết hạn nên không có nút. */}
                          {!gateway && (status === 'PENDING' || status === 'EXPIRED') ? (
                            <Button variant="danger" onClick={() => { action.reset(); setAsking({ order: o, kind: 'cancel' }); }}>{t('cancel')}</Button>
                          ) : null}
                          {status === 'PAID' && !o.codeActivated ? (
                            <Button
                              pending={action.isPending && action.variables?.id === o.id}
                              onClick={() => action.mutate({ id: o.id!, action: 'resend' }, { onSuccess: () => setNotice(t('resent')) })}
                            >
                              <MailIcon />
                              {t('resend')}
                            </Button>
                          ) : null}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}

        {orders.hasNextPage ? (
          <div className="flex items-center justify-between">
            <span className="num text-sm text-muted">{t('shown', { shown: rows.length, total })}</span>
            <Button onClick={() => orders.fetchNextPage()} pending={orders.isFetchingNextPage}>{t('loadMore')}</Button>
          </div>
        ) : null}
      </div>

      {asking ? (
        <ConfirmDialog
          title={asking.kind === 'mark-paid' ? t('markPaidTitle') : t('cancelTitle')}
          icon={<AlertIcon />}
          subtitle={<span className="num">{asking.order.ref}</span>}
          confirmLabel={asking.kind === 'mark-paid' ? t('markPaid') : t('cancel')}
          cancelLabel={t('back')}
          pending={action.isPending}
          error={action.isError ? errorText(action.error) : null}
          onCancel={() => setAsking(null)}
          onConfirm={() =>
            action.mutate(
              { id: asking.order.id!, action: asking.kind },
              {
                onSuccess: () => {
                  setNotice(asking.kind === 'mark-paid' ? t('marked', { ref: asking.order.ref ?? '' }) : t('cancelled', { ref: asking.order.ref ?? '' }));
                  setAsking(null);
                },
              },
            )
          }
        >
          <p className="text-sm">
            {asking.kind === 'mark-paid' ? t('markPaidBody', { ref: asking.order.ref ?? '', amount: money(asking.order) }) : t('cancelBody', { ref: asking.order.ref ?? '' })}
          </p>
        </ConfirmDialog>
      ) : null}
    </ShopFrame>
  );
}
