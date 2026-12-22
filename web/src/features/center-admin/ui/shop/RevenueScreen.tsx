'use client';

import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { RevenueChart } from './RevenueChart';
import { dayAllowed, EARLIEST, GROUPS, PRESETS, rangeOf, utcDate, vietnamToday, type Group } from './revenueRange';
import { ShopFrame } from './ShopTabs';

type Total = { currency: string; orderCount: number; amountMinor: number };
type Summary = {
  today: string; from: string; to: string; group: Group;
  cards: { today: Total[]; month: Total[]; year: Total[]; all: Total[] };
  totals: Total[]; previousFrom?: string; previousTo?: string; previousTotals: Total[];
  series: { start: string; totals: Total[] }[];
  products: (Total & { productId: string; productName: string })[];
  methods: (Total & { provider: string })[];
};

const CARD = 'rounded-[var(--radius-card)] border border-border bg-surface';
const CHIP = 'h-11 rounded-[var(--radius-control)] border px-3 text-sm font-medium focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-40';

function chip(selected: boolean) {
  return `${CHIP} ${selected ? 'border-accent bg-accent-soft text-ink' : 'border-control bg-surface text-muted hover:text-ink'}`;
}

/** Doanh thu cửa hàng: bốn mốc nhanh, rồi khoảng đang xem (nằm trên URL) với biểu đồ, bảng số, theo sản phẩm và cách thanh toán. */
export function RevenueScreen() {
  const t = useTranslations('centerAdmin.shop.revenue');
  const errorText = useErrorMessage();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const preset = PRESETS.find((p) => p === params.get('range')) ?? '30d';
  const today = vietnamToday();
  const range = rangeOf(preset, today, params.get('from'), params.get('to'));
  const canDay = dayAllowed(range, today);
  const group = GROUPS.find((g) => g === params.get('group') && (g !== 'DAY' || canDay));
  const report = useQuery({
    queryKey: ['admin', 'shop', 'revenue', range.from, range.to, range.rolling, group],
    queryFn: () => api.get<Summary>('/api/admin/shop/orders/revenue/summary', { ...range, group }),
    placeholderData: keepPreviousData,
  });
  const show = (next: Record<string, string | undefined>) => {
    const query = new URLSearchParams(Object.entries(next).filter((entry): entry is [string, string] => !!entry[1])).toString();
    router.replace(`${pathname}?${query}`, { scroll: false });
  };

  return (
    <ShopFrame>
      <section aria-labelledby="revenue-title" className="flex flex-col gap-5">
        <div className="max-w-2xl">
          <h2 id="revenue-title" className="text-xl font-semibold">{t('title')}</h2>
          <p className="mt-1 text-sm text-muted">{t('scope')}</p>
        </div>

        {report.data ? <Cards cards={report.data.cards} /> : null}

        <div className="flex flex-col gap-3">
          <div role="group" aria-label={t('range')} className="flex flex-wrap gap-2">
            {PRESETS.map((p) => (
              <button key={p} type="button" aria-pressed={preset === p} className={chip(preset === p)}
                // Tự chọn bắt đầu từ khoảng đang xem.
                onClick={() => {
                  if (p !== 'custom') show({ range: p });
                  else if (preset !== 'custom') show({ range: p, from: report.data?.from ?? range.from, to: report.data?.to ?? range.to ?? today });
                }}>
                {t(`presets.${p}`)}
              </button>
            ))}
          </div>
          {preset === 'custom' ? <CustomRange key={`${range.from}:${range.to}`} from={range.from ?? ''} to={range.to ?? today} today={today} onApply={(from, to) => show({ range: 'custom', from, to })} /> : null}
          <div role="group" aria-label={t('groupBy')} className="flex flex-wrap gap-2">
            {GROUPS.map((g) => (
              <button key={g} type="button" aria-pressed={report.data?.group === g} disabled={g === 'DAY' && !canDay} className={chip(report.data?.group === g)}
                onClick={() => show({ range: preset, from: params.get('from') ?? undefined, to: params.get('to') ?? undefined, group: g })}>
                {t(`groups.${g}`)}
              </button>
            ))}
          </div>
        </div>

        {report.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(report.error)}</Notice>
            <Button onClick={() => void report.refetch()}>{t('retry')}</Button>
          </div>
        ) : report.data ? (
          <div className={`flex flex-col gap-5 ${report.isPlaceholderData ? 'opacity-60' : ''}`}>
            <Period data={report.data} />
          </div>
        ) : <p role="status" className="text-sm text-muted">{t('loading')}</p>}
      </section>
    </ShopFrame>
  );
}

function useMoney() {
  const format = useFormatter();
  return (amount: number, currency: string) => format.number(amount / 100, { style: 'currency', currency });
}

/** Các loại tiền đứng riêng; không có gì thì là 0 đồng. */
function Amounts({ totals }: { totals: Total[] }) {
  const money = useMoney();
  return totals.length ? <>{totals.map((total) => <span key={total.currency}>{money(total.amountMinor, total.currency)}</span>)}</> : <span>{money(0, 'VND')}</span>;
}

const count = (totals: Total[]) => totals.reduce((sum, total) => sum + total.orderCount, 0);

function Cards({ cards }: { cards: Summary['cards'] }) {
  const t = useTranslations('centerAdmin.shop.revenue');
  return (
    <dl className="grid grid-cols-2 gap-3 xl:grid-cols-4">
      {(['today', 'month', 'year', 'all'] as const).map((key) => (
        <div key={key} className={`${CARD} p-4`}>
          <dt className="text-sm font-medium text-muted">{t(`cards.${key}`)}</dt>
          <dd className="num mt-2 flex flex-col text-xl font-semibold [overflow-wrap:anywhere]"><Amounts totals={cards[key]} /></dd>
          <dd className="num mt-1 text-xs text-muted">{t('orderCount', { count: count(cards[key]) })}</dd>
        </div>
      ))}
    </dl>
  );
}

function CustomRange({ from, to, today, onApply }: { from: string; to: string; today: string; onApply: (from: string, to: string) => void }) {
  const t = useTranslations('centerAdmin.shop.revenue');
  const [start, setStart] = useState(from);
  const [end, setEnd] = useState(to);
  const ready = start >= EARLIEST && start <= end && end <= today;
  return (
    <form className="flex flex-wrap items-end gap-2" onSubmit={(event) => { event.preventDefault(); if (ready) onApply(start, end); }}>
      <TextField label={t('from')} type="date" min={EARLIEST} max={today} value={start} onChange={(e) => setStart(e.target.value)} className="w-44 max-w-full" />
      <TextField label={t('to')} type="date" min={EARLIEST} max={today} value={end} onChange={(e) => setEnd(e.target.value)} className="w-44 max-w-full" />
      <Button type="submit" disabled={!ready}>{t('apply')}</Button>
    </form>
  );
}

function Period({ data }: { data: Summary }) {
  const t = useTranslations('centerAdmin.shop.revenue');
  const methodName = useTranslations('centerAdmin.shop.orders.provider');
  const format = useFormatter();
  const money = useMoney();
  const date = (day: string) => format.dateTime(utcDate(day), { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: 'UTC' });
  const bucket = (day: string) => format.dateTime(utcDate(day), data.group === 'DAY' ? { day: '2-digit', month: '2-digit', timeZone: 'UTC' }
    : data.group === 'MONTH' ? { month: '2-digit', year: 'numeric', timeZone: 'UTC' } : { year: 'numeric', timeZone: 'UTC' });
  const currencies = [...new Set(data.totals.map((total) => total.currency))];
  const manyCurrencies = new Set([...data.totals, ...data.previousTotals].map((total) => total.currency)).size > 1;
  const sold = data.series.filter((row) => row.totals.length).reverse();

  return (
    <>
      <div className={`${CARD} p-5`}>
        <p className="text-sm font-medium text-muted">{t('periodTotal', { from: date(data.from), to: date(data.to) })}</p>
        <p className="num mt-2 flex flex-wrap gap-x-4 gap-y-1 text-2xl font-semibold"><Amounts totals={data.totals} /></p>
        <p className="num mt-1 text-sm text-muted">{t('orderCount', { count: count(data.totals) })}</p>
        {data.previousFrom && data.previousTo ? (
          <p className="num mt-2 flex flex-wrap gap-x-2 text-sm text-muted">
            <span>{t('previous', { from: date(data.previousFrom), to: date(data.previousTo) })}</span>
            <span className="flex flex-wrap gap-x-3 font-medium text-ink"><Amounts totals={data.previousTotals} /></span>
            {/* Chỉ so loại tiền kỳ trước có bán: chia cho 0 thì không có phần trăm để nói. */}
            {data.previousTotals.map((before) => {
              const now = data.totals.find((total) => total.currency === before.currency)?.amountMinor ?? 0;
              return (
                <span key={before.currency}>
                  {format.number(now / before.amountMinor - 1, { style: 'percent', maximumFractionDigits: 0, signDisplay: 'exceptZero' })} {manyCurrencies ? before.currency : ''}
                </span>
              );
            })}
          </p>
        ) : null}
      </div>

      {sold.length ? (
        <>
          <div className={`${CARD} flex flex-col gap-5 p-4`}>
            {currencies.map((currency) => {
              const columns = data.series.map((row) => {
                const total = row.totals.find((item) => item.currency === currency);
                return { key: row.start, label: bucket(row.start), value: total?.amountMinor ?? 0, text: money(total?.amountMinor ?? 0, currency) };
              });
              return <RevenueChart key={`${currency}:${data.from}:${data.to}:${data.group}`} label={t('chart', { currency })} columns={columns}
                max={t('highest', { amount: money(Math.max(...columns.map((c) => c.value)), currency) })} />;
            })}
          </div>

          <Table title={t(`byPeriod.${data.group}`)} head={[t(`periodName.${data.group}`), t('orders'), t('amount')]} scroll
            rows={sold.map((row) => ({ key: row.start, name: bucket(row.start), orders: count(row.totals), amount: <Amounts totals={row.totals} /> }))} />
          <Table title={t('byProduct')} head={[t('product'), t('orders'), t('amount')]}
            rows={data.products.map((p) => ({ key: `${p.productId}:${p.currency}`, name: p.productName, orders: p.orderCount, amount: money(p.amountMinor, p.currency) }))} />
          <Table title={t('byMethod')} head={[t('method'), t('orders'), t('amount')]}
            rows={data.methods.map((m) => ({ key: `${m.provider}:${m.currency}`, name: methodName(m.provider as 'BANK_QR'), orders: m.orderCount, amount: money(m.amountMinor, m.currency) }))} />
        </>
      ) : <p className={`${CARD} px-4 py-6 text-sm text-muted`}>{t('empty')}</p>}

      <Link href="/admin/shop" className="inline-flex min-h-11 items-center self-start rounded font-medium text-accent underline underline-offset-4 focus-visible:outline-2">{t('ordersLink')}</Link>
    </>
  );
}

function Table({ title, head, rows, scroll }: { title: string; head: string[]; rows: { key: string; name: string; orders: number; amount: React.ReactNode }[]; scroll?: boolean }) {
  const format = useFormatter();
  return (
    <section aria-label={title} className={`${CARD} overflow-hidden`}>
      <h3 className="px-4 py-3 font-semibold">{title}</h3>
      <div className={scroll ? 'max-h-80 overflow-y-auto' : undefined} tabIndex={scroll ? 0 : undefined}>
        <table className="w-full text-left text-sm">
          <thead className="sticky top-0 bg-raised text-muted">
            <tr>
              {head.map((cell, i) => <th key={cell} scope="col" className={`px-3 py-2 font-medium sm:px-4 ${i ? 'text-right' : ''}`}>{cell}</th>)}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.key} className="border-t border-border">
                <th scope="row" className="px-3 py-3 text-left font-medium [overflow-wrap:anywhere] sm:px-4">{row.name}</th>
                <td className="num px-2 py-3 text-right sm:px-4">{format.number(row.orders)}</td>
                <td className="num px-3 py-3 text-right font-semibold sm:px-4"><span className="flex flex-col items-end">{row.amount}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
