'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { StatusPill } from '@/shared/ui/StatusPill';
import { INVOICE_STATUSES, type InvoiceRow } from '../queries';

const TONE = { REQUESTED: 'warning', ISSUED: 'positive', REJECTED: 'negative' } as const;

export function InvoicePill({ status }: { status: string | undefined }) {
  const t = useTranslations('invoice.status');
  const known = INVOICE_STATUSES.find((s) => s === status) ?? 'REQUESTED';
  return <StatusPill tone={TONE[known] ?? 'neutral'}>{t(known)}</StatusPill>;
}

/** Số tiền của đơn theo đơn vị nhỏ nhất (VND x 100, USD cent), cùng cách hiện với danh sách đơn. */
export function useOrderMoney() {
  const format = useFormatter();
  return (minor: number | undefined, row: InvoiceRow) =>
    row.currency === 'USD'
      ? format.number((minor ?? 0) / 100, { style: 'currency', currency: 'USD' })
      : format.number((minor ?? 0) / 100, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
}
