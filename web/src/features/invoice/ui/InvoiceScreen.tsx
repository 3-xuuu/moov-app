'use client';

import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useSearchParams } from 'next/navigation';
import { htmlLang } from '@/i18n/config';
import { countryName } from '@/shared/countries';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { Switch } from '@/shared/ui/Switch';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useReplaceQuery } from '@/shared/useReplaceQuery';
import { INVOICE_PAGE_SIZE, useInvoices, useInvoiceSettings, useSaveInvoiceSettings, type InvoiceArea, type InvoiceStatus } from '../queries';
import { InvoiceDetailPanel } from './InvoiceDetailPanel';
import { InvoicePill, useOrderMoney } from './shared';

const STATUSES: readonly InvoiceStatus[] = ['REQUESTED', 'ISSUED', 'REJECTED'];

/**
 * Yêu cầu xuất hoá đơn, chung cho Moov admin và chủ trung tâm. Mở ở "Chờ xuất". Bộ lọc, trang và yêu cầu đang xem (chỉ id) nằm trên URL;
 * thông tin người mua không bao giờ vào URL.
 */
export function InvoiceScreen({ area }: { area: InvoiceArea }) {
  const t = useTranslations('invoice');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const format = useFormatter();
  const locale = useLocale();
  const money = useOrderMoney();
  const pathname = usePathname();
  const params = useSearchParams();
  const replaceQuery = useReplaceQuery();

  const raw = params.get('status');
  const status = raw === 'ALL' ? null : (STATUSES.find((s) => s === raw) ?? 'REQUESTED');
  const page = Math.max(0, Math.trunc(Number(params.get('page')) || 0));
  const id = params.get('id');
  const invoices = useInvoices(area, status, page, id === null);

  const href = (selected: string | null) => {
    const query = new URLSearchParams(params);
    if (selected) query.set('id', selected);
    else query.delete('id');
    const search = query.toString();
    return search ? `${pathname}?${search}` : pathname;
  };

  const rows = invoices.data?.items ?? [];
  const total = invoices.data?.total ?? 0;

  return (
    // Khu Moov admin khai `lang="en"` cho chữ chỉ có vi, en; chữ của màn này đủ sáu ngôn ngữ nên khai lại.
    <div lang={area === 'moov' ? htmlLang(locale) : undefined} className="flex flex-col gap-4 [&_button:not([role=switch])]:min-h-11">
      {area === 'moov' ? <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1> : null}
      <p className="max-w-[720px] text-sm text-muted">{area === 'moov' ? t('subtitle.moov') : t('subtitle.center')}</p>

      {id !== null ? (
        <>
          <Link href={href(null)} className="inline-flex min-h-11 items-center self-start text-sm font-medium text-accent-ink hover:underline">
            ← {t('back')}
          </Link>
          <InvoiceDetailPanel key={id} area={area} id={id} />
        </>
      ) : (
        <>
          {area === 'center' ? <AcceptSwitch /> : null}
          <div role="group" aria-label={t('filterLabel')} className="flex flex-wrap gap-2">
            {[...STATUSES, null].map((value) => (
              <button
                key={value ?? 'ALL'}
                type="button"
                aria-pressed={status === value}
                onClick={() =>
                  replaceQuery((query) => {
                    query.set('status', value ?? 'ALL');
                    query.delete('page');
                  })
                }
                className={`rounded-full px-4 text-sm font-medium focus-visible:outline-3 focus-visible:outline-offset-2 ${status === value ? 'bg-primary text-white' : 'border border-control bg-surface text-ink hover:bg-raised'}`}
              >
                {value ? t(`status.${value}`) : t('all')}
              </button>
            ))}
          </div>

          {invoices.isPending ? (
            <p role="status" className="text-sm text-muted">
              {tCommon('loading')}
            </p>
          ) : invoices.isError ? (
            <div className="flex flex-col items-start gap-3">
              <Notice tone="error">{errorText(invoices.error)}</Notice>
              <Button onClick={() => invoices.refetch()}>{tCommon('retry')}</Button>
            </div>
          ) : rows.length === 0 ? (
            <div className="flex flex-col items-start gap-3 rounded-[var(--radius-card)] border border-dashed border-control px-4 py-6">
              <p className="text-sm text-muted">{total > 0 ? t('pastEnd') : status === 'REQUESTED' ? t('emptyRequested') : t('empty')}</p>
              {total > 0 ? <Button onClick={() => replaceQuery((query) => query.delete('page'))}>{t('firstPage')}</Button> : null}
            </div>
          ) : (
            <ul className="flex flex-col gap-3">
              {rows.map((row) => (
                <li key={row.id}>
                  <Link
                    href={href(row.id ?? '')}
                    className="flex flex-wrap items-start justify-between gap-x-6 gap-y-2 rounded-[var(--radius-card)] border border-control bg-surface px-4 py-3 hover:bg-raised focus-visible:outline-3 focus-visible:outline-offset-2"
                  >
                    <span className="min-w-0 flex-1 basis-56">
                      <span className="flex flex-wrap items-center gap-2">
                        <span className="num font-semibold break-all">{row.orderRef}</span>
                        <InvoicePill status={row.status} />
                      </span>
                      <span className="mt-1 block text-sm break-words">{row.description}</span>
                      <span className="block text-sm text-muted">
                        {t(`buyerType.${row.buyerType as 'COMPANY'}`)} · {countryName(row.country ?? '', locale)}
                      </span>
                      <span className="num block text-xs text-muted">{t('paidAt', { date: format.dateTime(new Date(row.paidAt ?? 0), { dateStyle: 'medium', timeStyle: 'short' }) })}</span>
                    </span>
                    <span className="num text-[15px] font-semibold">{money(row.amountMinor, row)}</span>
                  </Link>
                </li>
              ))}
            </ul>
          )}

          {total > INVOICE_PAGE_SIZE && rows.length > 0 ? (
            <div className="flex flex-wrap items-center justify-between gap-3">
              <span className="num text-sm text-muted">{t('range', { from: page * INVOICE_PAGE_SIZE + 1, to: page * INVOICE_PAGE_SIZE + rows.length, total })}</span>
              <span className="flex gap-2">
                <Button disabled={page === 0 || invoices.isFetching} onClick={() => replaceQuery((query) => query.set('page', String(page - 1)))}>
                  {t('prev')}
                </Button>
                <Button disabled={(page + 1) * INVOICE_PAGE_SIZE >= total || invoices.isFetching} onClick={() => replaceQuery((query) => query.set('page', String(page + 1)))}>
                  {t('next')}
                </Button>
              </span>
            </div>
          ) : null}
        </>
      )}
    </div>
  );
}

/** Trung tâm bật tắt việc nhận yêu cầu mới; yêu cầu đã gửi vẫn ở lại. */
function AcceptSwitch() {
  const t = useTranslations('invoice');
  const errorText = useErrorMessage();
  const settings = useInvoiceSettings(true);
  const save = useSaveInvoiceSettings();
  const error = settings.error ?? save.error;
  return (
    <div className="flex max-w-[720px] flex-col gap-2">
      {settings.data ? (
        <div className="rounded-[var(--radius-card)] border border-control bg-surface px-4 py-2">
          <Switch label={t('accept')} hint={t('acceptHint')} checked={settings.data.enabled === true} disabled={save.isPending} onChange={(next) => save.mutate(next)} />
        </div>
      ) : null}
      {error ? <Notice tone="error">{errorText(error)}</Notice> : null}
    </div>
  );
}
