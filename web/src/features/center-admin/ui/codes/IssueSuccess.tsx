'use client';

/* eslint-disable @next/next/no-img-element -- linh vật tĩnh trong public, không qua image optimizer (AGENTS.md, mục Giao diện) */

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { BUTTON_BASE, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { DownloadButton } from '@/shared/ui/DownloadButton';
import { ChevronRightIcon, DownloadIcon, ListIcon, MailIcon, PrinterIcon, ShieldIcon } from '@/shared/ui/icons';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { batchNumber } from '../CodesScreen';
import { useIssueOptions } from '../issueOptions';

type Batch = components['schemas']['BatchView'];
type CodePage = components['schemas']['PageResponseCodeView'];

/** Số mã xem nhanh ở màn thành công (Figma V5-05: "Xem nhanh 6/100 mã"). */
const PREVIEW_CODES = 6;

/**
 * Sau khi tạo lô (Figma V5-05): trang riêng ở giữa màn, linh vật, thông báo đã tạo và đã trừ bao nhiêu credit, ba cách giao mã cho phụ
 * huynh (in thẻ có QR, Excel, email tự động) và xem nhanh vài mã. Mã là bí mật nên mỗi lần tải ghi nhật ký (như ở chi tiết lô).
 */
export function IssueSuccess({ batch, onDone }: { batch: Batch; onDone: () => void }) {
  const t = useTranslations('centerAdmin.codes');
  const ts = useTranslations('centerAdmin.codes.success');
  const tDetail = useTranslations('centerAdmin.codes.detail');
  const format = useFormatter();
  const options = useIssueOptions();
  const id = batch.id ?? '';
  useShellCrumb(ts('crumb', { number: batchNumber(batch.number) }));
  const preview = useQuery({
    // Ngoài tiền tố `['admin','code-batch',id,'codes']` của màn chi tiết: nó sửa tại chỗ các trang phân trang vô hạn dưới tiền tố đó,
    // còn đây là một trang đơn.
    queryKey: ['admin', 'code-preview', id],
    queryFn: () => api.get<CodePage>(`/api/admin/code-batches/${id}/codes`, { page: 0, size: PREVIEW_CODES }),
    enabled: id !== '',
  });
  const codes = preview.data?.items ?? [];

  return (
    <section aria-labelledby="success-title" className="mx-auto flex max-w-[860px] flex-col items-center pb-6 text-center">
      <img src="/site/mascot-sent.webp" alt="" width={220} height={220} className="size-[200px] object-contain sm:size-[220px]" />
      <p className="num mt-1 inline-flex items-center gap-1.5 rounded-full bg-pill-positive-bg px-3 py-1 text-xs font-semibold text-pill-positive-ink">
        <span aria-hidden="true">✓</span>
        {ts('created', { number: batchNumber(batch.number) })}
      </p>
      <h2 id="success-title" className="mt-4 text-[30px] leading-10 font-bold tracking-[-0.01em] sm:text-[36px] sm:leading-[44px]">
        {ts('ready', { quantity: batch.quantity ?? 0, course: batch.courseTitle ?? '' })}
      </h2>
      <p className="num mt-2 text-base text-muted">
        {ts('charged', { credit: format.number(batch.creditTotal ?? 0) })}
        {options.data ? ` ${ts('balance', { balance: format.number(options.data.creditBalance ?? 0) })}` : ''} {ts('choose')}
      </p>

      <div className="mt-6 grid w-full gap-4 text-left md:grid-cols-3">
        <DeliveryCard tile="bg-site-orange-soft text-site-orange-ink" icon={<PrinterIcon />} title={ts('print.title')} text={ts('print.text')}>
          <DownloadButton path={`/api/admin/code-batches/${id}/cards.pdf`} label={ts('print.action')} pendingLabel={tDetail('downloading')} variant="credit" icon={<DownloadIcon />} />
        </DeliveryCard>
        <DeliveryCard tile="bg-pill-positive-bg text-pill-positive-ink" icon={<ListIcon />} title={ts('excel.title')} text={ts('excel.text', { n: batch.quantity ?? 0 })}>
          <DownloadButton path={`/api/admin/code-batches/${id}/export.xlsx`} label={tDetail('excel')} pendingLabel={tDetail('downloading')} icon={<DownloadIcon />} />
        </DeliveryCard>
        <DeliveryCard tile="bg-accent-soft text-accent-ink" icon={<MailIcon />} title={ts('email.title')} text={ts('email.text')}>
          <Link href={`/admin/codes/${id}/send`} className={`${BUTTON_BASE} bg-primary text-white hover:bg-black`}>
            <MailIcon />
            {ts('email.action')}
          </Link>
        </DeliveryCard>
      </div>

      <div className="mt-4 w-full rounded-[var(--radius-card)] border border-border bg-surface p-5 text-left">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h3 className="text-lg font-semibold">{ts('quick', { shown: codes.length, total: batch.quantity ?? 0 })}</h3>
          <Link href={`/admin/codes/${id}`} className="inline-flex items-center gap-1 text-sm font-semibold text-accent-ink hover:underline">
            {ts('openBatch')}
            <ChevronRightIcon />
          </Link>
        </div>
        <ul className="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
          {codes.map((code) => (
            <li key={code.id} className="flex items-center justify-between gap-2 rounded-[10px] border border-border px-3 py-2.5">
              <span className="num text-[13px] font-bold tracking-wide whitespace-nowrap">{code.code}</span>
              <StatusPill tone="accent">{t(`filter.available`)}</StatusPill>
            </li>
          ))}
        </ul>
      </div>
      <p className="mt-4 flex items-center gap-2 text-[13px] text-muted">
        <ShieldIcon />
        {ts('secret')}
      </p>
      {/* Bé tự tạo được tài khoản bằng mã thẻ (Nhóm 19): sự đồng ý của phụ huynh là việc của trung tâm. */}
      <p className="mt-2 max-w-[640px] text-[13px] text-muted">{ts('consent')}</p>
      <button type="button" onClick={onDone} className={`${BUTTON_BASE} ${SECONDARY_BUTTON} mt-5`}>
        {ts('done')}
      </button>
    </section>
  );
}

function DeliveryCard({ tile, icon, title, text, children }: { tile: string; icon: ReactNode; title: string; text: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <span aria-hidden="true" className={`grid size-11 place-items-center rounded-[10px] ${tile}`}>
        {icon}
      </span>
      <h3 className="text-lg font-semibold">{title}</h3>
      <p className="flex-1 text-sm text-muted">{text}</p>
      <div>{children}</div>
    </div>
  );
}
