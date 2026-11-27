'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useSearchParams } from 'next/navigation';
import { useEffect, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useReplaceQuery } from '@/shared/useReplaceQuery';
import { Button } from '@/shared/ui/Button';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Summary = components['schemas']['MoovAiSummary'];
type Month = components['schemas']['AiMonthRevenue'];
type PayoutPage = components['schemas']['PageResponseAiPayoutRow'];
type PayoutRow = components['schemas']['AiPayoutRow'];

const PAGE_SIZE = 20;
const MONTHS = 6;
const STATUSES = ['PENDING', 'PAID', 'REJECTED'] as const;
type Status = (typeof STATUSES)[number];
const TONE: Record<Status, 'warning' | 'positive' | 'negative'> = { PENDING: 'warning', PAID: 'positive', REJECTED: 'negative' };

function isStatus(value: string | null | undefined): value is Status {
  return STATUSES.some((s) => s === value);
}

/**
 * Doanh thu AI của Moov (V6-08 mục "Doanh thu AI"; api `GET /api/moov-admin/ai-revenue`, `/ai-payouts`): tiền phụ huynh nạp AI Credit chia giữa
 * trung tâm và Moov theo tháng, số tiền Moov còn nợ các trung tâm, và hàng chờ chi trả: Moov chuyển khoản tay theo thông tin ngân hàng rồi bấm "Đã
 * chuyển", hoặc từ chối kèm lý do (tiền hoàn về ví doanh thu của trung tâm, trung tâm thấy lý do). Bộ lọc trạng thái nằm trên URL (`?status=`).
 */
export function AiRevenueScreen() {
  const t = useTranslations('moovAdmin.aiRevenue');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const params = useSearchParams();
  const replaceQuery = useReplaceQuery();
  const statusParam = params.get('status');
  const status: Status = isStatus(statusParam) ? statusParam : 'PENDING';
  const page = Math.max(0, Math.floor(Number(params.get('page') ?? 0)) || 0);
  const [dialog, setDialog] = useState<{ kind: 'paid' | 'reject'; row: PayoutRow } | null>(null);
  const [done, setDone] = useState<string | null>(null);

  const summary = useQuery({ queryKey: ['moov-admin', 'ai-revenue', 'summary'], queryFn: () => api.get<Summary>('/api/moov-admin/ai-revenue', { months: MONTHS }), staleTime: 0 });
  const payouts = useQuery({
    queryKey: ['moov-admin', 'ai-revenue', 'payouts', status, page],
    queryFn: () => api.get<PayoutPage>('/api/moov-admin/ai-payouts', { status, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });

  const rows = payouts.data?.items ?? [];
  const total = payouts.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  // Xử lý xong dòng duy nhất của trang cuối thì trang đó không còn: về trang cuối thật (không để "không có yêu cầu" khi vẫn còn).
  const beyond = payouts.isSuccess && !payouts.isPlaceholderData && page > 0 && page >= pages;
  const lastPage = pages - 1;
  useEffect(() => {
    if (beyond) replaceQuery((query) => { if (lastPage > 0) query.set('page', String(lastPage)); else query.delete('page'); });
  }, [beyond, lastPage, replaceQuery]);

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>

      <div className="mt-5 flex flex-col gap-5">
        {summary.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(summary.error)}</Notice>
            <Button onClick={() => summary.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : summary.data ? (
          <SummaryCards summary={summary.data} />
        ) : (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        )}

        {summary.data ? <MonthsTable months={summary.data.months ?? []} /> : null}

        <section aria-labelledby="payouts-title" className="rounded-[var(--radius-card)] border border-border bg-surface">
          <div className="flex flex-wrap items-center justify-between gap-3 p-5 pb-3">
            <h2 id="payouts-title" className="text-base font-semibold">
              {t('payouts')}
            </h2>
            <div role="group" aria-label={t('filterLabel')} className="-mx-1 flex gap-1 overflow-x-auto px-1">
              {STATUSES.map((value) => (
                <button
                  key={value}
                  type="button"
                  aria-pressed={status === value}
                  onClick={() => replaceQuery((query) => { query.set('status', value); query.delete('page'); })}
                  className={`h-9 shrink-0 rounded-[var(--radius-control)] px-3 text-sm whitespace-nowrap ${status === value ? 'bg-accent-soft font-medium text-accent-ink' : 'text-muted hover:bg-raised hover:text-ink'}`}
                >
                  {t(`status.${value}`)}
                </button>
              ))}
            </div>
          </div>
          {done ? (
            <div className="px-5 pb-3">
              <Notice tone="success">{done}</Notice>
            </div>
          ) : null}
          {payouts.isError ? (
            <div className="flex flex-col items-start gap-3 px-5 pb-5">
              <Notice tone="error">{errorText(payouts.error)}</Notice>
              <Button onClick={() => payouts.refetch()}>{tCommon('retry')}</Button>
            </div>
          ) : rows.length === 0 && payouts.isSuccess ? (
            <p className="px-5 pb-5 text-sm text-muted">{t('empty')}</p>
          ) : (
            <ul aria-label={t('payouts')} aria-busy={payouts.isFetching || undefined}>
              {rows.map((row) => (
                <PayoutItem key={row.payout?.id} row={row} onPaid={() => { setDone(null); setDialog({ kind: 'paid', row }); }} onReject={() => { setDone(null); setDialog({ kind: 'reject', row }); }} />
              ))}
            </ul>
          )}
          {pages > 1 || page > 0 ? (
            <nav aria-label={t('paging')} className="flex items-center justify-end gap-2 border-t border-border px-5 py-3">
              <Button disabled={page === 0} onClick={() => replaceQuery((query) => { if (page - 1 > 0) query.set('page', String(page - 1)); else query.delete('page'); })}>
                {t('prev')}
              </Button>
              <span className="num text-sm text-muted">{t('page', { page: page + 1, pages })}</span>
              <Button disabled={page + 1 >= pages} onClick={() => replaceQuery((query) => query.set('page', String(page + 1)))}>
                {t('next')}
              </Button>
            </nav>
          ) : null}
        </section>
      </div>

      {dialog ? <ResolveDialog kind={dialog.kind} row={dialog.row} onClose={() => setDialog(null)} onDone={(message) => { setDone(message); setDialog(null); }} /> : null}
    </>
  );
}

function useMoney() {
  const format = useFormatter();
  return (value: number) => format.number(value, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
}

function SummaryCards({ summary }: { summary: Summary }) {
  const t = useTranslations('moovAdmin.aiRevenue.kpi');
  const money = useMoney();
  const months = summary.months ?? [];
  // Tháng mới nhất là tháng này (api trả theo thứ tự tháng).
  const current = months.at(-1);
  const card = 'rounded-[var(--radius-card)] border border-border bg-surface p-5';
  return (
    <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <section className={card}>
        <h2 className="text-sm text-muted">{t('moovThisMonth')}</h2>
        <p className="num mt-2 text-[26px] leading-8 font-bold">{money(current?.moovVnd ?? 0)}</p>
        <p className="mt-1 text-[13px] text-muted">{t('grossThisMonth', { gross: money(current?.grossVnd ?? 0) })}</p>
      </section>
      <section className={card}>
        <h2 className="text-sm text-muted">{t('centersShare')}</h2>
        <p className="num mt-2 text-[26px] leading-8 font-bold">{money(current?.centerShareVnd ?? 0)}</p>
        <p className="mt-1 text-[13px] text-muted">{t('thisMonth')}</p>
      </section>
      <section className={card}>
        <h2 className="text-sm text-muted">{t('owed')}</h2>
        <p className="num mt-2 text-[26px] leading-8 font-bold">{money(summary.centersBalanceVnd ?? 0)}</p>
        <p className="mt-1 text-[13px] text-muted">{t('owedHint')}</p>
      </section>
      <section className={card}>
        <h2 className="text-sm text-muted">{t('pending')}</h2>
        <p className="num mt-2 text-[26px] leading-8 font-bold">{money(summary.pendingPayoutVnd ?? 0)}</p>
        <p className="mt-1 text-[13px] text-muted">{t('pendingCount', { count: summary.pendingPayouts ?? 0 })}</p>
      </section>
    </div>
  );
}

/** "2026-11" thành "11/2026"; dạng khác thì giữ nguyên. */
function monthLabel(month: string | undefined): string {
  const match = /^(\d{4})-(\d{2})/.exec(month ?? '');
  return match ? `${match[2]}/${match[1]}` : (month ?? '');
}

function MonthsTable({ months }: { months: Month[] }) {
  const t = useTranslations('moovAdmin.aiRevenue.months');
  const format = useFormatter();
  const money = useMoney();
  // Mới nhất trước.
  const rows = [...months].reverse();
  return (
    <section aria-labelledby="months-title" className="overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      <h2 id="months-title" className="p-5 pb-3 text-base font-semibold">
        {t('title')}
      </h2>
      <div className="overflow-x-auto">
        <table className="w-full min-w-[640px] text-sm">
          <thead>
            <tr className="border-y border-border bg-raised/60 text-left text-xs text-muted uppercase">
              <th scope="col" className="px-5 py-2.5 font-semibold">{t('month')}</th>
              <th scope="col" className="px-4 py-2.5 text-right font-semibold">{t('orders')}</th>
              <th scope="col" className="px-4 py-2.5 text-right font-semibold">{t('credits')}</th>
              <th scope="col" className="px-4 py-2.5 text-right font-semibold">{t('gross')}</th>
              <th scope="col" className="px-4 py-2.5 text-right font-semibold">{t('center')}</th>
              <th scope="col" className="px-5 py-2.5 text-right font-semibold">{t('moov')}</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.month} className="border-b border-rule last:border-b-0">
                <th scope="row" className="num px-5 py-3 text-left font-semibold">{monthLabel(row.month)}</th>
                <td className="num px-4 py-3 text-right">{format.number(row.orders ?? 0)}</td>
                <td className="num px-4 py-3 text-right">{format.number(row.creditsSold ?? 0)}</td>
                <td className="num px-4 py-3 text-right">{money(row.grossVnd ?? 0)}</td>
                <td className="num px-4 py-3 text-right">{money(row.centerShareVnd ?? 0)}</td>
                <td className="num px-5 py-3 text-right font-semibold">{money(row.moovVnd ?? 0)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}

function PayoutItem({ row, onPaid, onReject }: { row: PayoutRow; onPaid: () => void; onReject: () => void }) {
  const t = useTranslations('moovAdmin.aiRevenue');
  const format = useFormatter();
  const money = useMoney();
  const payout = row.payout;
  const status: Status = isStatus(payout?.status) ? payout.status : 'PENDING';
  const at = (value: string | undefined) => (value ? format.dateTime(new Date(value), { dateStyle: 'short', timeStyle: 'short' }) : '—');
  return (
    <li className="flex flex-col gap-3 border-t border-rule px-5 py-4 lg:flex-row lg:items-start lg:justify-between">
      <div className="min-w-0">
        <p className="flex flex-wrap items-center gap-2">
          <span className="num text-lg font-bold">{money(payout?.amountVnd ?? 0)}</span>
          <StatusPill tone={TONE[status]}>{t(`status.${status}`)}</StatusPill>
        </p>
        <p className="mt-1 text-sm">
          <span className="font-semibold">{row.centerName ?? '—'}</span>
          {row.centerSlug ? <span className="text-muted"> · {row.centerSlug}</span> : null}
        </p>
        {/* Moov chuyển khoản tay: thấy đủ tên ngân hàng, số tài khoản, tên chủ tài khoản (api đã gửi đủ cho Moov admin). */}
        <dl className="mt-2 grid grid-cols-[auto_1fr] gap-x-3 gap-y-0.5 text-[13px]">
          <dt className="text-muted">{t('bank')}</dt>
          <dd>{payout?.bank?.bankName}</dd>
          <dt className="text-muted">{t('accountNumber')}</dt>
          <dd className="num font-semibold select-all">{payout?.bank?.accountNumber}</dd>
          <dt className="text-muted">{t('accountName')}</dt>
          <dd className="select-all">{payout?.bank?.accountName}</dd>
          <dt className="text-muted">{t('requestedAt')}</dt>
          <dd className="num">{at(payout?.requestedAt)}</dd>
          {payout?.resolvedAt ? (
            <>
              <dt className="text-muted">{t('resolvedAt')}</dt>
              <dd className="num">{at(payout.resolvedAt)}</dd>
            </>
          ) : null}
          {payout?.note ? (
            <>
              <dt className="text-muted">{t('note')}</dt>
              <dd>{payout.note}</dd>
            </>
          ) : null}
        </dl>
      </div>
      {status === 'PENDING' ? (
        <div className="flex flex-wrap gap-2">
          <Button variant="primary" onClick={onPaid}>
            {t('markPaid')}
          </Button>
          <Button variant="danger" onClick={onReject}>
            {t('reject')}
          </Button>
        </div>
      ) : null}
    </li>
  );
}

function ResolveDialog({ kind, row, onClose, onDone }: { kind: 'paid' | 'reject'; row: PayoutRow; onClose: () => void; onDone: (message: string) => void }) {
  const t = useTranslations('moovAdmin.aiRevenue.dialog');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const money = useMoney();
  const id = row.payout?.id ?? '';
  const amount = money(row.payout?.amountVnd ?? 0);
  const resolve = useMutation({
    mutationFn: (text: string) => (kind === 'paid' ? api.post<unknown>(`/api/moov-admin/ai-payouts/${encodeURIComponent(id)}/paid`, { note: text || undefined }) : api.post<unknown>(`/api/moov-admin/ai-payouts/${encodeURIComponent(id)}/reject`, { reason: text })),
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: ['moov-admin'] });
    },
  });
  const [text, setText] = useState('');
  const valid = kind === 'paid' || text.trim().length >= 3;
  return (
    <FormDialog
      title={t(`${kind}.title`)}
      description={t(`${kind}.description`, { amount, center: row.centerName ?? '' })}
      submitLabel={t(`${kind}.submit`)}
      cancelLabel={t('cancel')}
      pending={resolve.isPending}
      error={resolve.isError ? errorText(resolve.error) : null}
      onSubmit={() => {
        if (!valid) return;
        resolve.mutate(text.trim(), { onSuccess: () => onDone(t(`${kind}.done`, { amount, center: row.centerName ?? '' })) });
      }}
      onCancel={onClose}
    >
      <TextField
        label={kind === 'paid' ? t('paid.note') : t('reject.reason')}
        hint={kind === 'reject' ? t('reject.hint') : undefined}
        error={kind === 'reject' && text !== '' && !valid ? t('reject.tooShort') : undefined}
        value={text}
        required={kind === 'reject'}
        maxLength={500}
        autoFocus
        onChange={(event) => setText(event.target.value)}
      />
    </FormDialog>
  );
}
