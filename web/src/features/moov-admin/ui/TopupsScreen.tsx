'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { useState } from 'react';
import { htmlLang } from '@/i18n/config';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { topupRef } from '@/shared/topupRef';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { useReplaceQuery } from '@/shared/useReplaceQuery';
import { Button } from '@/shared/ui/Button';
import { CloseIcon, RefreshIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';

type OrderPage = components['schemas']['PageResponseTopupOrderRow'];
type Order = components['schemas']['TopupOrderRow'];
type Reconciled = components['schemas']['ReconcileResponse'];

const PAGE_SIZE = 20;
const STATUSES = ['PENDING', 'PAID', 'FAILED', 'CANCELLED', 'EXPIRED'] as const;
type OrderStatus = (typeof STATUSES)[number];
/** Đơn không phải nạp code (tiền vẫn qua cổng của Moov). Mặc định màn này chỉ liệt kê đơn nạp code; `?kind=` mở loại khác (thông báo lệch tiền link tới). */
const OTHER_KINDS = ['STUDENT_AI', 'COURSE'] as const;
const OUTCOMES = ['CONFIRMED', 'ALREADY_PAID', 'NOT_FOUND', 'AMOUNT_MISMATCH', 'RECORDED', 'INVALID', 'UNCHANGED'] as const;

const TONE: Record<OrderStatus, 'positive' | 'warning' | 'negative' | 'neutral'> = {
  PENDING: 'warning',
  PAID: 'positive',
  FAILED: 'negative',
  CANCELLED: 'neutral',
  EXPIRED: 'neutral',
};

function isStatus(value: string | null | undefined): value is OrderStatus {
  return STATUSES.some((s) => s === value);
}

/** Đơn không cộng code cho trung tâm: cột Code để trống. */
const isOtherKind = (order: Order) => OTHER_KINDS.some((value) => value === order.kind);

function FilterChip({ label, clearLabel, onClear }: { label: string; clearLabel: string; onClear: () => void }) {
  return (
    <span className="inline-flex h-9 items-center gap-1 rounded-[var(--radius-control)] border border-control bg-surface pr-1 pl-3 text-sm">
      {label}
      <button type="button" aria-label={clearLabel} onClick={onClear} className="grid size-7 place-items-center rounded-[6px] text-muted hover:bg-raised hover:text-ink">
        <CloseIcon />
      </button>
    </span>
  );
}

/**
 * Đơn nạp của mọi trung tâm (A5, không có frame Figma: theo khung V6-09). Câu hỏi của màn hình: đơn nào chưa có kết quả,
 * và trung tâm báo đã trả mà chưa thấy credit thì hỏi VNPAY ngay (đối soát tay). Bộ lọc nằm trên URL (`?status=&center=&kind=`)
 * để màn Tổng quan và chi tiết trung tâm link thẳng tới.
 */
export function TopupsScreen() {
  const t = useTranslations('moovAdmin.topups');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const queryClient = useQueryClient();
  const params = useSearchParams();
  const replaceQuery = useReplaceQuery();
  const statusParam = params.get('status');
  const status = isStatus(statusParam) ? statusParam : null;
  const center = params.get('center');
  const kind = OTHER_KINDS.find((value) => value === params.get('kind')) ?? null;
  const page = Math.max(0, Math.floor(Number(params.get('page') ?? 0)) || 0);
  const [result, setResult] = useState<{ ref: string; text: string; tone: 'success' | 'info' } | null>(null);

  const orders = useQuery({
    queryKey: ['moov-admin', 'topups', { status, center, kind, page }],
    queryFn: () => api.get<OrderPage>('/api/moov-admin/topups', { status: status ?? undefined, center: center ?? undefined, kind: kind ?? undefined, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
  });

  const reconcile = useMutation({
    mutationFn: (order: Order) => api.post<Reconciled>(`/api/moov-admin/topups/${encodeURIComponent(order.id ?? '')}/reconcile`),
    onMutate: () => setResult(null),
    onSuccess: (data, order) => {
      const outcome = OUTCOMES.find((o) => o === data.outcome);
      setResult({
        ref: topupRef(order.id),
        text:
          outcome === 'CONFIRMED' && isOtherKind(order)
            ? t('outcome.CONFIRMED_OTHER')
            : outcome
              ? t(`outcome.${outcome}`, { credits: format.number(data.order?.credits ?? 0) })
              : t('outcome.other', { outcome: data.outcome ?? '' }),
        tone: outcome === 'CONFIRMED' ? 'success' : 'info',
      });
      void queryClient.invalidateQueries({ queryKey: ['moov-admin'] });
    },
  });

  const rows = orders.data?.items ?? [];
  const total = orders.data?.total ?? 0;
  const from = total === 0 ? 0 : page * PAGE_SIZE + 1;
  const to = page * PAGE_SIZE + rows.length;
  const centerName = center ? rows.find((row) => row.centerId === center)?.centerName : undefined;

  const clearFilter = (name: 'center' | 'kind') =>
    replaceQuery((query) => {
      query.delete(name);
      query.delete('page');
    });

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>

      <div className="mt-5 flex flex-col gap-4">
        <div className="flex flex-wrap items-center gap-2">
          <div role="group" aria-label={t('filterLabel')} className="-mx-1 flex gap-1 overflow-x-auto px-1">
            {[null, ...STATUSES].map((value) => (
              <button
                key={value ?? 'all'}
                type="button"
                aria-pressed={status === value}
                onClick={() =>
                  replaceQuery((query) => {
                    if (value) query.set('status', value);
                    else query.delete('status');
                    query.delete('page');
                  })
                }
                className={`h-9 shrink-0 rounded-[var(--radius-control)] px-3 text-sm whitespace-nowrap ${
                  status === value ? 'bg-accent-soft font-medium text-accent-ink' : 'text-muted hover:bg-raised hover:text-ink'
                }`}
              >
                {value ? t(`status.${value}`) : t('all')}
              </button>
            ))}
          </div>
          {kind ? <FilterChip label={t(`kind.${kind}`)} clearLabel={t('clearKind')} onClear={() => clearFilter('kind')} /> : null}
          {center ? (
            <FilterChip label={centerName ? t('centerFilter', { name: centerName }) : t('centerFilterUnknown')} clearLabel={t('clearCenter')} onClear={() => clearFilter('center')} />
          ) : null}
        </div>

        <div>
          {result ? (
            <Notice tone={result.tone}>
              {t('result', { ref: result.ref })} {result.text}
            </Notice>
          ) : null}
          {reconcile.isError ? <ErrorNotice error={reconcile.error} /> : null}
        </div>

        {orders.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : orders.isError ? (
          <LoadError error={orders.error} onRetry={() => orders.refetch()} />
        ) : rows.length === 0 && total > 0 ? (
          // Trang đã quá cuối (đơn vừa đổi trạng thái rời bộ lọc, hoặc link cũ): không nói "chưa có đơn nào".
          <div className="flex flex-col items-start gap-3 rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3">
            <p className="text-sm text-muted">{t('pastEnd')}</p>
            <Button onClick={() => replaceQuery((query) => query.delete('page'))}>{t('firstPage')}</Button>
          </div>
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">
            {status || center || kind ? t('empty') : t('none')}
          </p>
        ) : (
          <>
            <div className="hidden overflow-x-auto rounded-[var(--radius-card)] border border-border bg-surface md:block">
              <table className="w-full min-w-[860px] border-collapse text-sm">
                <thead>
                  <tr className="h-10 bg-raised/60 text-left text-xs text-muted">
                    <th scope="col" className="px-4 font-normal">{t('col.created')}</th>
                    <th scope="col" className="font-normal">{t('col.center')}</th>
                    <th scope="col" className="text-right font-normal">{t('col.credits')}</th>
                    <th scope="col" className="text-right font-normal">{t('col.amount')}</th>
                    <th scope="col" className="pl-6 font-normal">{t('col.status')}</th>
                    <th scope="col" className="font-normal">{t('col.checked')}</th>
                    <th scope="col" className="px-4 text-right font-normal">
                      <span className="sr-only">{t('col.action')}</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((order) => (
                    <tr key={order.id} className="border-t border-rule align-middle">
                      <td className="num px-4 py-3 whitespace-nowrap">
                        <span className="block">{stamp(format, order.createdAt)}</span>
                        <span className="block text-[13px] text-muted">{t('ref', { ref: topupRef(order.id) })}</span>
                      </td>
                      <td className="max-w-[220px] py-3 pr-3">
                        <CenterLink order={order} />
                      </td>
                      <td className="num py-3 text-right font-medium">{isOtherKind(order) ? '—' : format.number(order.credits ?? 0)}</td>
                      <td className="num py-3 text-right">
                        {format.number((order.amountMinor ?? 0) / 100, { style: 'currency', currency: order.currency ?? 'VND' })}
                        <Discount order={order} />
                      </td>
                      <td className="py-3 pl-6">
                        <OrderStatusPill order={order} />
                      </td>
                      <td className="num py-3 pr-3 text-[13px] whitespace-nowrap text-muted">
                        <Checked order={order} />
                      </td>
                      <td className="px-4 py-3 text-right">
                        <ReconcileButton order={order} pending={reconcile.isPending && reconcile.variables?.id === order.id} disabled={reconcile.isPending} onClick={() => reconcile.mutate(order)} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            {/* Điện thoại: mỗi đơn là một thẻ, nút đối soát không bị cuộn khuất. */}
            <ul className="flex flex-col gap-3 md:hidden">
              {rows.map((order) => (
                <li key={order.id} className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
                  <div className="flex items-start justify-between gap-3">
                    <div className="min-w-0">
                      <CenterLink order={order} />
                      <p className="num mt-0.5 text-[13px] text-muted">
                        {stamp(format, order.createdAt)} · {t('ref', { ref: topupRef(order.id) })}
                      </p>
                    </div>
                    <OrderStatusPill order={order} />
                  </div>
                  <p className="num mt-3 text-sm">
                    {isOtherKind(order) ? null : <span className="font-semibold">{t('creditsValue', { credits: format.number(order.credits ?? 0) })} · </span>}
                    <span className="text-muted">{format.number((order.amountMinor ?? 0) / 100, { style: 'currency', currency: order.currency ?? 'VND' })}</span>
                  </p>
                  <Discount order={order} />
                  <p className="num mt-1 text-[13px] text-muted">
                    {t('col.checked')}: <Checked order={order} />
                  </p>
                  {order.status !== 'PAID' ? (
                    <div className="mt-3">
                      <ReconcileButton order={order} pending={reconcile.isPending && reconcile.variables?.id === order.id} disabled={reconcile.isPending} onClick={() => reconcile.mutate(order)} />
                    </div>
                  ) : null}
                </li>
              ))}
            </ul>
          </>
        )}

        {rows.length > 0 ? (
          <div className="flex items-center justify-between gap-3">
            <span className="num text-sm text-muted">{t('range', { from, to, total })}</span>
            <span className="flex gap-2">
              <Button disabled={page === 0 || orders.isFetching} onClick={() => replaceQuery((query) => query.set('page', String(page - 1)))}>
                {t('prev')}
              </Button>
              <Button disabled={to >= total || orders.isFetching} onClick={() => replaceQuery((query) => query.set('page', String(page + 1)))}>
                {t('next')}
              </Button>
            </span>
          </div>
        ) : null}
      </div>
    </>
  );
}

/** Đơn nạp có mã giảm giá: số hiện ở cột tiền là số thực trả, dòng này nói đã giảm bao nhiêu. */
function Discount({ order }: { order: Order }) {
  const t = useTranslations('promo');
  const locale = useLocale();
  const format = useFormatter();
  if (!order.promoCode) return null;
  const amount = format.number((order.discountMinor ?? 0) / 100, { style: 'currency', currency: order.currency ?? 'VND' });
  return (
    <span lang={htmlLang(locale)} className="num block text-[13px] text-muted">
      {t('applied', { code: order.promoCode, amount })}
    </span>
  );
}

/** Đơn đã trả qua IPN thì không cần hỏi VNPAY: "Chưa hỏi" ở đó chỉ gây nhiễu. */
function Checked({ order }: { order: Order }) {
  const t = useTranslations('moovAdmin.topups');
  const format = useFormatter();
  if (order.lastCheckedAt) return <>{stamp(format, order.lastCheckedAt)}</>;
  return <>{order.status === 'PAID' ? '—' : t('neverChecked')}</>;
}

function CenterLink({ order }: { order: Order }) {
  return order.centerId ? (
    <Link href={`/moov-admin/centers/${order.centerId}`} className="block truncate font-medium text-accent-ink hover:underline">
      {order.centerName ?? order.centerSlug ?? '—'}
    </Link>
  ) : (
    <span>—</span>
  );
}

function OrderStatusPill({ order }: { order: Order }) {
  const t = useTranslations('moovAdmin.topups');
  const status = isStatus(order.status) ? order.status : null;
  return (
    <span className="inline-flex flex-col items-start gap-1">
      <StatusPill tone={status ? TONE[status] : 'neutral'}>{status ? t(`status.${status}`) : (order.status ?? '—')}</StatusPill>
      {order.failureCode ? (
        <span className="text-xs text-muted">{order.failureCode === 'AMOUNT' ? t('failureAmount') : t('failureCode', { code: order.failureCode })}</span>
      ) : null}
    </span>
  );
}

/** Đơn đã PAID không còn gì để hỏi (api trả ALREADY_PAID), nên không có nút. */
function ReconcileButton({ order, pending, disabled, onClick }: { order: Order; pending: boolean; disabled: boolean; onClick: () => void }) {
  const t = useTranslations('moovAdmin.topups');
  if (order.status === 'PAID') return null;
  return (
    <Button onClick={onClick} pending={pending} disabled={disabled && !pending} aria-label={t('reconcileLabel', { ref: topupRef(order.id) })}>
      <RefreshIcon />
      {t('reconcile')}
    </Button>
  );
}

function stamp(format: ReturnType<typeof useFormatter>, value: string | undefined): string {
  return value ? format.dateTime(new Date(value), { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' }) : '—';
}
