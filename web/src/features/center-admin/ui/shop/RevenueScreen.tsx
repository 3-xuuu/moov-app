'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ShopFrame } from './ShopTabs';

type ProductRevenue = { productId: string; productName: string; currency: string; orderCount: number; amountMinor: number };
type MonthRevenue = { month: string; currentMonth: string; products: ProductRevenue[] };

export function RevenueScreen() {
  const t = useTranslations('centerAdmin.shop.revenue');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [month, setMonth] = useState<string>();
  const [draft, setDraft] = useState<string>();
  const report = useQuery({
    queryKey: ['admin', 'shop', 'revenue', month],
    queryFn: () => api.get<MonthRevenue>('/api/admin/shop/orders/revenue', { month }),
  });
  const products = report.data?.products ?? [];
  const totals = new Map<string, number>();
  let paidOrders = 0;
  for (const product of products) {
    paidOrders += product.orderCount;
    totals.set(product.currency, (totals.get(product.currency) ?? 0) + product.amountMinor);
  }
  const money = (amount: number, currency: string) => format.number(amount / 100, { style: 'currency', currency });
  const inputMonth = draft ?? report.data?.month ?? '';

  return (
    <ShopFrame>
      <section aria-labelledby="revenue-title" className="flex flex-col gap-5">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div className="max-w-2xl">
            <h2 id="revenue-title" className="text-xl font-semibold">{t('title')}</h2>
            <p className="mt-1 text-sm text-muted">{t('scope')}</p>
          </div>
          <form className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
            event.preventDefault();
            if (!inputMonth) return;
            if (inputMonth === (month ?? report.data?.month)) void report.refetch();
            else setMonth(inputMonth);
          }}>
            <TextField label={t('month')} type="month" placeholder="YYYY-MM" pattern="[0-9]{4}-(0[1-9]|1[0-2])" max={report.data?.currentMonth} value={inputMonth} onChange={(event) => setDraft(event.target.value)} required className="w-44 max-w-full" />
            <Button type="submit" disabled={!inputMonth} pending={report.isFetching}>{t('apply')}</Button>
          </form>
        </div>

        {report.isPending ? <p role="status" className="text-sm text-muted">{t('loading')}</p> : report.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(report.error)}</Notice>
            <Button onClick={() => void report.refetch()}>{t('retry')}</Button>
          </div>
        ) : (
          <>
            <p role="status" className="text-sm text-muted">
              {t('reportPeriod', { month: format.dateTime(new Date(`${report.data.month}-01T00:00:00Z`), { month: 'long', year: 'numeric', timeZone: 'UTC' }) })}
            </p>
            <dl className="grid gap-3 sm:grid-cols-2">
              <div className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
                <dt className="text-sm font-medium text-muted">{t('received')}</dt>
                <dd className="num mt-2 flex flex-wrap gap-x-4 gap-y-1 text-2xl font-semibold">
                  {totals.size ? [...totals].map(([currency, amount]) => <span key={currency}>{money(amount, currency)}</span>) : money(0, 'VND')}
                </dd>
              </div>
              <div className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
                <dt className="text-sm font-medium text-muted">{t('paidOrders')}</dt>
                <dd className="num mt-2 text-2xl font-semibold">{format.number(paidOrders)}</dd>
              </div>
            </dl>
            <section aria-labelledby="revenue-products" className="rounded-[var(--radius-card)] border border-border bg-surface">
              <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-3">
                <h3 id="revenue-products" className="font-semibold">{t('byProduct')}</h3>
                <Link href="/admin/shop" className="inline-flex min-h-11 items-center rounded font-medium text-accent underline underline-offset-4 focus-visible:outline-2">{t('ordersLink')}</Link>
              </div>
              {products.length ? (
                <table className="w-full text-left text-sm" aria-labelledby="revenue-products">
                  <thead className="bg-raised text-muted">
                    <tr>
                      <th scope="col" className="px-3 py-2 font-medium sm:px-4">{t('product')}</th>
                      <th scope="col" className="px-2 py-2 text-right font-medium sm:px-4">{t('orders')}</th>
                      <th scope="col" className="px-3 py-2 text-right font-medium sm:px-4">{t('amount')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {products.map((product) => (
                      <tr key={`${product.productId}:${product.currency}`} className="border-t border-border">
                        <th scope="row" className="px-3 py-3 text-left font-medium [overflow-wrap:anywhere] sm:px-4">{product.productName}</th>
                        <td className="num px-2 py-3 text-right sm:px-4">{format.number(product.orderCount)}</td>
                        <td className="num px-3 py-3 text-right font-semibold sm:px-4">{money(product.amountMinor, product.currency)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              ) : <p className="border-t border-border px-4 py-6 text-sm text-muted">{t('empty')}</p>}
            </section>
          </>
        )}
      </section>
    </ShopFrame>
  );
}
