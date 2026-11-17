'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { BUTTON_BASE, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { DownloadButton } from '@/shared/ui/DownloadButton';
import { StatusPill } from '@/shared/ui/StatusPill';
import { batchNumber } from '../CodesScreen';
import { useIssueOptions } from '../issueOptions';

type Batch = components['schemas']['BatchView'];
type CodePage = components['schemas']['PageResponseCodeView'];

/** Số mã xem nhanh ở màn thành công (Figma V5-05: "Xem nhanh 6/100 mã"). */
const PREVIEW_CODES = 6;

/**
 * Sau khi tạo lô (Figma V5-05): báo đã tạo và đã trừ bao nhiêu credit, rồi ba cách giao mã cho phụ huynh (in thẻ có QR, Excel, email
 * tự động), kèm xem nhanh vài mã. Mã là bí mật nên mỗi lần tải ghi nhật ký (như ở chi tiết lô).
 */
export function IssueSuccess({ batch, onDone }: { batch: Batch; onDone: () => void }) {
  const t = useTranslations('centerAdmin.codes');
  const ts = useTranslations('centerAdmin.codes.success');
  const tDetail = useTranslations('centerAdmin.codes.detail');
  const format = useFormatter();
  const options = useIssueOptions();
  const id = batch.id ?? '';
  const preview = useQuery({
    // Ngoài tiền tố `['admin','code-batch',id,'codes']` của màn chi tiết: nó sửa tại chỗ các trang phân trang vô hạn dưới tiền tố đó,
    // còn đây là một trang đơn.
    queryKey: ['admin', 'code-preview', id],
    queryFn: () => api.get<CodePage>(`/api/admin/code-batches/${id}/codes`, { page: 0, size: PREVIEW_CODES }),
    enabled: id !== '',
  });
  const codes = preview.data?.items ?? [];

  return (
    <section aria-labelledby="success-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="num text-sm font-semibold text-positive">{ts('created', { number: batchNumber(batch.number), quantity: batch.quantity ?? 0 })}</p>
          <h2 id="success-title" className="mt-1 text-xl font-semibold">
            {ts('ready', { course: batch.courseTitle ?? '' })}
          </h2>
          <p className="num mt-1 text-sm text-muted">
            {ts('charged', { credit: format.number(batch.creditTotal ?? 0) })}
            {options.data ? ` ${ts('balance', { balance: format.number(options.data.creditBalance ?? 0) })}` : ''}
          </p>
        </div>
        <button type="button" onClick={onDone} className={`${BUTTON_BASE} ${SECONDARY_BUTTON}`}>
          {ts('done')}
        </button>
      </div>

      <p className="mt-5 text-sm font-medium">{ts('choose')}</p>
      <div className="mt-3 grid gap-3 md:grid-cols-3">
        <DeliveryCard title={ts('print.title')} text={ts('print.text')}>
          <DownloadButton path={`/api/admin/code-batches/${id}/cards.pdf`} label={tDetail('pdf', { count: batch.counts?.available ?? 0 })} pendingLabel={tDetail('downloading')} />
        </DeliveryCard>
        <DeliveryCard title={ts('excel.title')} text={ts('excel.text', { n: batch.quantity ?? 0 })}>
          <DownloadButton path={`/api/admin/code-batches/${id}/export.xlsx`} label={tDetail('excel')} pendingLabel={tDetail('downloading')} />
        </DeliveryCard>
        <DeliveryCard title={ts('email.title')} text={ts('email.text')}>
          <Link href={`/admin/codes/${id}/send`} className={`${BUTTON_BASE} ${SECONDARY_BUTTON}`}>
            {ts('email.action')}
          </Link>
        </DeliveryCard>
      </div>

      <div className="mt-6 flex flex-wrap items-baseline justify-between gap-2">
        <h3 className="text-sm font-semibold">{ts('quick', { shown: codes.length, total: batch.quantity ?? 0 })}</h3>
        <Link href={`/admin/codes/${id}`} className="text-sm font-semibold text-accent-ink hover:underline">
          {ts('openBatch')}
        </Link>
      </div>
      <ul className="mt-2 grid gap-x-6 sm:grid-cols-2 lg:grid-cols-3">
        {codes.map((code) => (
          <li key={code.id} className="flex items-center justify-between gap-3 border-b border-rule py-2">
            <span className="num font-mono text-sm tracking-wide">{code.code}</span>
            <StatusPill tone="positive">{t(`status.${code.status ?? 'AVAILABLE'}`)}</StatusPill>
          </li>
        ))}
      </ul>
      <p className="mt-4 text-xs text-muted">{ts('secret')}</p>
    </section>
  );
}

function DeliveryCard({ title, text, children }: { title: string; text: string; children: React.ReactNode }) {
  return (
    <div className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border p-4">
      <h3 className="font-semibold">{title}</h3>
      <p className="flex-1 text-[13px] text-muted">{text}</p>
      <div>{children}</div>
    </div>
  );
}
