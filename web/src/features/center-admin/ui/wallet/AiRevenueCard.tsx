'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { ApiError } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { AI_REVENUE_PAGE, useAiPayouts, useAiRevenue, useConvertAiRevenue, useRequestAiPayout, type AiPayout, type AiRevenue, type AiRevenueRow } from './aiRevenue';

/**
 * Ví doanh thu AI (Figma V5-02 "Ví AI Revenue Share"; api `GET /api/admin/ai-revenue`): phần trung tâm được chia khi phụ huynh nạp AI Credit ở app của
 * trung tâm, tính bằng đồng (không phải credit). Hai việc: "Rút tiền" (Moov chuyển khoản tay, tiền trừ ngay và hoàn nếu Moov từ chối) và "Đổi sang Pass
 * Code" (đổi theo giá nạp `topup.vnd_per_credit`, vào sổ credit). Tỉ lệ chia, mức rút tối thiểu và giá quy đổi đều do api trả, màn không có con số cứng.
 * Trung tâm không có doanh thu AI (kho giáo trình) thì api 404 và thẻ ẩn.
 */
export function AiRevenueCard() {
  const t = useTranslations('centerAdmin.wallet.aiRevenue');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [page, setPage] = useState(0);
  const [dialog, setDialog] = useState<'convert' | 'payout' | null>(null);
  const [done, setDone] = useState<string | null>(null);
  const revenue = useAiRevenue(page);
  const payouts = useAiPayouts(revenue.isSuccess);
  // Lỗi khi đổi trang sổ (đã có dữ liệu của trang trước) không làm mất cả thẻ: chỉ lỗi ở lần tải đầu mới thay thẻ.
  if (revenue.isPending || (revenue.isError && !revenue.data)) {
    // Lỗi tải không phải "không có doanh thu" (404 mới là): chỉ 404 ẩn thẻ, lỗi khác báo và cho thử lại.
    if (revenue.isError && !(revenue.error instanceof ApiError && revenue.error.status === 404)) {
      return (
        <div className="flex flex-col items-start gap-3">
          <Notice tone="error">{errorText(revenue.error)}</Notice>
          <Button onClick={() => revenue.refetch()}>{t('retry')}</Button>
        </div>
      );
    }
    return null;
  }
  const data = revenue.data;
  if (!data) return null;
  const balance = data.balanceVnd ?? 0;
  const minPayout = data.minPayoutVnd ?? 0;
  const perCredit = data.vndPerCredit ?? 0;
  const maxCredits = perCredit > 0 ? Math.floor(balance / perCredit) : 0;
  const money = (value: number) => format.number(value, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
  const pending = data.pendingPayoutVnd ?? 0;
  const ledger = data.ledger?.items ?? [];
  const total = data.ledger?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / AI_REVENUE_PAGE));

  return (
    <section aria-labelledby="ai-revenue-title" className="overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      <div className="flex flex-col gap-4 p-5 lg:flex-row lg:items-start lg:justify-between">
        <div>
          <h2 id="ai-revenue-title" className="text-base font-semibold">
            {t('title', { percent: data.sharePercent ?? 0 })}
          </h2>
          <p className="num mt-2 text-3xl leading-9 font-bold">{money(balance)}</p>
          <dl className="mt-3 flex flex-wrap gap-x-5 gap-y-1 text-[13px] text-muted">
            <div className="flex gap-1">
              <dt>{t('earned')}</dt>
              <dd className="num font-semibold text-ink">{money(data.earnedVnd ?? 0)}</dd>
            </div>
            {pending > 0 ? (
              <div className="flex gap-1">
                <dt>{t('pending')}</dt>
                <dd className="num font-semibold text-ink">{money(pending)}</dd>
              </div>
            ) : null}
          </dl>
          <p className="mt-2 max-w-[560px] text-[13px] text-muted">{t('note', { percent: data.sharePercent ?? 0 })}</p>
        </div>
        <div className="flex flex-col gap-2 lg:items-end">
          <div className="flex flex-wrap gap-2">
            <Button variant="primary" disabled={balance < minPayout || balance <= 0} onClick={() => { setDone(null); setDialog('payout'); }}>
              {t('payout')}
            </Button>
            <Button disabled={maxCredits < 1} onClick={() => { setDone(null); setDialog('convert'); }}>
              {t('convert')}
            </Button>
          </div>
          <p className="num text-xs text-muted">
            {t('rates', { min: money(minPayout), rate: money(perCredit), credits: maxCredits })}
          </p>
        </div>
      </div>

      {done ? (
        <div className="px-5 pb-4">
          <Notice tone="success">{done}</Notice>
        </div>
      ) : null}

      {payouts.isError ? (
        <div className="flex flex-wrap items-center gap-3 px-5 pb-4">
          <Notice tone="error">{errorText(payouts.error)}</Notice>
          <Button onClick={() => payouts.refetch()}>{t('retry')}</Button>
        </div>
      ) : null}
      {(payouts.data?.items ?? []).length > 0 ? <PayoutList items={payouts.data?.items ?? []} /> : null}

      <div className="border-t border-border">
        <h3 className="px-5 pt-4 text-sm font-semibold">{t('ledger')}</h3>
        {ledger.length === 0 ? (
          <p className="px-5 py-5 text-sm text-muted">{t('empty', { percent: data.sharePercent ?? 0 })}</p>
        ) : (
          <ul className="mt-2" aria-busy={revenue.isFetching || undefined}>
            {ledger.map((row) => (
              <LedgerItem key={row.id} row={row} />
            ))}
          </ul>
        )}
        {pages > 1 ? (
          <nav aria-label={t('paging')} className="flex items-center justify-end gap-2 border-t border-border px-5 py-3">
            <Button disabled={page === 0} onClick={() => setPage(page - 1)}>
              {t('prev')}
            </Button>
            <span className="num text-sm text-muted">{t('page', { page: page + 1, pages })}</span>
            <Button disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
              {t('next')}
            </Button>
          </nav>
        ) : null}
      </div>

      {dialog === 'convert' ? (
        <ConvertDialog data={data} maxCredits={maxCredits} onClose={() => setDialog(null)} onDone={(message) => { setDone(message); setDialog(null); }} />
      ) : null}
      {dialog === 'payout' ? (
        <PayoutDialog data={data} onClose={() => setDialog(null)} onDone={(message) => { setDone(message); setDialog(null); }} />
      ) : null}
    </section>
  );
}

function LedgerItem({ row }: { row: AiRevenueRow }) {
  const t = useTranslations('centerAdmin.wallet.aiRevenue');
  const format = useFormatter();
  const delta = row.deltaVnd ?? 0;
  const at = row.createdAt ? new Date(row.createdAt) : null;
  const stamp = at ? `${format.dateTime(at, { day: '2-digit', month: '2-digit', year: '2-digit' })} ${format.dateTime(at, { hour: '2-digit', minute: '2-digit' })}` : '—';
  return (
    <li className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 border-t border-rule px-5 py-3 first:border-t-0">
      <div className="min-w-0">
        <p className="font-semibold">{t(`kind.${row.type ?? 'ADJUST'}`)}</p>
        <p className="num text-[13px] text-muted">
          {stamp}
          {row.note ? ` · ${row.note}` : ''}
        </p>
      </div>
      <div className="text-right">
        <p className={`num font-bold ${delta > 0 ? 'text-positive' : 'text-negative'}`}>
          {delta > 0 ? '+' : '−'}
          {format.number(Math.abs(delta), { style: 'currency', currency: 'VND', maximumFractionDigits: 0 })}
        </p>
        <p className="num text-[13px] text-muted">{t('after', { balance: format.number(row.balanceAfter ?? 0, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }) })}</p>
      </div>
    </li>
  );
}

/** Các yêu cầu chi trả gần nhất của trung tâm: đang chờ Moov, đã chuyển hay bị từ chối (kèm lý do, tiền đã hoàn). Số tài khoản api đã che. */
function PayoutList({ items }: { items: AiPayout[] }) {
  const t = useTranslations('centerAdmin.wallet.aiRevenue');
  const format = useFormatter();
  const tone = { PENDING: 'warning', PAID: 'positive', REJECTED: 'negative' } as const;
  return (
    <div className="border-t border-border">
      <h3 className="px-5 pt-4 text-sm font-semibold">{t('payouts')}</h3>
      <ul className="mt-2">
        {items.map((item) => {
          const status = item.status === 'PAID' || item.status === 'REJECTED' ? item.status : 'PENDING';
          return (
            <li key={item.id} className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 border-t border-rule px-5 py-3 first:border-t-0">
              <div className="min-w-0">
                <p className="num font-semibold">{format.number(item.amountVnd ?? 0, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 })}</p>
                <p className="text-[13px] text-muted">
                  {item.bank?.bankName} · <span className="num">{item.bank?.accountNumber}</span>
                  {item.status === 'REJECTED' && item.note ? ` · ${t('rejectedNote', { note: item.note })}` : ''}
                </p>
              </div>
              <StatusPill tone={tone[status]}>{t(`status.${status}`)}</StatusPill>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

function ConvertDialog({ data, maxCredits, onClose, onDone }: { data: AiRevenue; maxCredits: number; onClose: () => void; onDone: (message: string) => void }) {
  const t = useTranslations('centerAdmin.wallet.aiRevenue.convertDialog');
  const format = useFormatter();
  const errorText = useErrorMessage();
  // Mã yêu cầu sinh một lần khi mở hộp: gửi lại cùng nội dung thì chỉ đổi một lần.
  const [requestId] = useState(() => crypto.randomUUID());
  const [credits, setCredits] = useState(String(Math.min(maxCredits, 1)));
  const convert = useConvertAiRevenue();
  const amount = Number(credits);
  const cost = amount * (data.vndPerCredit ?? 0);
  const valid = Number.isInteger(amount) && amount >= 1 && amount <= maxCredits;
  return (
    <FormDialog
      title={t('title')}
      description={t('description', { rate: format.number(data.vndPerCredit ?? 0, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }) })}
      submitLabel={t('submit')}
      cancelLabel={t('cancel')}
      pending={convert.isPending}
      error={convert.isError ? errorText(convert.error) : null}
      onSubmit={() => {
        if (!valid) return;
        convert.mutate(
          { credits: amount, requestId },
          { onSuccess: (result) => onDone(t('done', { credits: format.number(result.credits ?? amount) })) },
        );
      }}
      onCancel={onClose}
    >
      <TextField
        label={t('credits')}
        type="number"
        inputMode="numeric"
        min={1}
        max={maxCredits}
        step={1}
        required
        autoFocus
        value={credits}
        onChange={(event) => setCredits(event.target.value)}
        hint={t('hint', { max: format.number(maxCredits) })}
        error={credits !== '' && !valid ? t('invalid', { max: format.number(maxCredits) }) : undefined}
      />
      <p className="num text-sm" aria-live="polite">
        {t('cost', { amount: format.number(cost, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }) })}
      </p>
    </FormDialog>
  );
}

function PayoutDialog({ data, onClose, onDone }: { data: AiRevenue; onClose: () => void; onDone: (message: string) => void }) {
  const t = useTranslations('centerAdmin.wallet.aiRevenue.payoutDialog');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [requestId] = useState(() => crypto.randomUUID());
  const payout = useRequestAiPayout();
  const balance = data.balanceVnd ?? 0;
  const min = data.minPayoutVnd ?? 0;
  const money = (value: number) => format.number(value, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
  const [amount, setAmount] = useState(String(balance));
  const value = Number(amount);
  const valid = Number.isInteger(value) && value >= min && value <= balance && value >= 1;
  return (
    <FormDialog
      title={t('title')}
      description={t('description')}
      hint={t('hint')}
      submitLabel={t('submit')}
      cancelLabel={t('cancel')}
      pending={payout.isPending}
      error={payout.isError ? errorText(payout.error) : null}
      onSubmit={(form) => {
        if (!valid) return;
        payout.mutate(
          { amountVnd: value, bankName: String(form.get('bankName') ?? ''), accountNumber: String(form.get('accountNumber') ?? ''), accountName: String(form.get('accountName') ?? ''), requestId },
          { onSuccess: () => onDone(t('done', { amount: money(value) })) },
        );
      }}
      onCancel={onClose}
    >
      <TextField
        label={t('amount')}
        type="number"
        inputMode="numeric"
        min={min}
        max={balance}
        step={1}
        required
        autoFocus
        value={amount}
        onChange={(event) => setAmount(event.target.value)}
        hint={t('amountHint', { min: money(min), max: money(balance) })}
        error={amount !== '' && !valid ? t('amountInvalid', { min: money(min), max: money(balance) }) : undefined}
      />
      <TextField label={t('bankName')} name="bankName" required minLength={2} maxLength={100} autoComplete="off" />
      <TextField label={t('accountNumber')} name="accountNumber" required inputMode="text" pattern="[0-9A-Za-z]{6,30}" title={t('accountNumberHint')} autoComplete="off" hint={t('accountNumberHint')} />
      <TextField label={t('accountName')} name="accountName" required minLength={2} maxLength={100} autoComplete="off" />
    </FormDialog>
  );
}
