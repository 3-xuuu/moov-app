'use client';

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { DownloadButton } from '@/shared/ui/DownloadButton';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from './AdminContext';

type Batch = components['schemas']['BatchView'];
type CodePage = components['schemas']['PageResponseCodeView'];
type Code = components['schemas']['CodeView'];
type Cancelled = components['schemas']['Cancelled'];

const PAGE_SIZE = 100;
const TONES = { AVAILABLE: 'positive', ACTIVATED: 'accent', CANCELLED: 'neutral', EXPIRED: 'warning' } as const;

/** Một lô mã: số mã theo trạng thái, tải Excel và PDF thẻ in, danh sách mã, huỷ mã chưa kích hoạt (chỉ chủ trung tâm). */
export function CodeBatchScreen({ batchId }: { batchId: string }) {
  const t = useTranslations('centerAdmin.codes');
  const tDetail = useTranslations('centerAdmin.codes.detail');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const isOwner = useAdminSession().role === 'OWNER';
  const [notice, setNotice] = useState<string | null>(null);

  const batch = useQuery({ queryKey: ['admin', 'code-batch', batchId], queryFn: () => api.get<Batch>(`/api/admin/code-batches/${batchId}`) });
  const codes = useInfiniteQuery({
    queryKey: ['admin', 'code-batch', batchId, 'codes'],
    queryFn: ({ pageParam }) => api.get<CodePage>(`/api/admin/code-batches/${batchId}/codes`, { page: pageParam, size: PAGE_SIZE }),
    initialPageParam: 0,
    getNextPageParam: (last) => ((last.page ?? 0) + 1) * PAGE_SIZE < (last.total ?? 0) ? (last.page ?? 0) + 1 : undefined,
  });
  const rows: Code[] = codes.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const total = codes.data?.pages[0]?.total ?? 0;

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batch', batchId] });
    void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batches'] });
  };

  if (batch.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (batch.isError) {
    return (
      <div className="flex max-w-[420px] flex-col items-start gap-3">
        <Notice tone="error">{errorText(batch.error)}</Notice>
        <Button onClick={() => batch.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }

  const b = batch.data;
  const counts = b.counts;
  const date = b.expiresAt ? format.dateTime(new Date(b.expiresAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '';

  return (
    <div className="max-w-[1120px]">
      <Link href="/admin/codes" className="text-sm text-muted underline-offset-2 hover:underline">
        ← {tDetail('back')}
      </Link>
      <h1 className="mt-2 text-2xl leading-8 font-semibold tracking-[-0.01em]">{b.label ?? t('unlabeled')}</h1>
      <p className="mt-1 text-sm text-muted">
        {b.courseTitle} · {b.expiresAt ? tDetail('durationIssue', { n: b.durationMonths ?? 0, date }) : tDetail('duration', { n: b.durationMonths ?? 0 })} ·{' '}
        {tDetail('price', { per: b.creditPerCode ?? 0, total: format.number(b.creditTotal ?? 0) })}
      </p>

      <dl className="mt-4 flex flex-wrap gap-x-8 gap-y-2 text-sm">
        {(['available', 'activated', 'cancelled', 'expired'] as const).map((key) => (
          <div key={key}>
            <dt className="text-xs text-muted">{t(key)}</dt>
            <dd className="num text-lg font-semibold">{counts?.[key] ?? 0}</dd>
          </div>
        ))}
      </dl>

      <div className="mt-5 flex flex-wrap items-start gap-3">
        <DownloadButton path={`/api/admin/code-batches/${batchId}/export.xlsx`} label={tDetail('excel')} pendingLabel={tDetail('downloading')} />
        <DownloadButton path={`/api/admin/code-batches/${batchId}/cards.pdf`} label={tDetail('pdf')} pendingLabel={tDetail('downloading')} />
      </div>
      <p className="mt-3 text-xs text-muted">{tDetail('secretNote')}</p>

      <h2 className="mt-8 text-base font-semibold">{tDetail('codes')}</h2>
      <div className="mt-3 flex flex-col gap-4">
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {codes.isError ? <Notice tone="error">{errorText(codes.error)}</Notice> : null}
        <table className="w-full table-fixed border-collapse text-sm">
          <thead>
            <tr className="h-9 text-left text-xs text-muted">
              <th scope="col" className="w-[56px] font-normal">{tDetail('number')}</th>
              <th scope="col" className="font-normal">{tDetail('code')}</th>
              <th scope="col" className="w-[120px] font-normal">{tDetail('status')}</th>
              <th scope="col" className="w-[150px]"><span className="sr-only">{tDetail('cancel')}</span></th>
            </tr>
          </thead>
          <tbody>
            {rows.map((code) => (
              <CodeRow
                key={code.id}
                code={code}
                refundCredits={b.creditPerCode ?? 0}
                canCancel={isOwner}
                onCancelled={(refunded) => {
                  setNotice(tDetail('cancelledNotice', { credit: refunded }));
                  void queryClient.invalidateQueries({ queryKey: ['admin', 'code-batch', batchId, 'codes'] });
                  refresh();
                }}
              />
            ))}
          </tbody>
        </table>
        {codes.hasNextPage ? (
          <div className="flex items-center justify-between">
            <span className="num text-sm text-muted">{tDetail('shown', { shown: rows.length, total })}</span>
            <Button onClick={() => codes.fetchNextPage()} pending={codes.isFetchingNextPage}>
              {tDetail('loadMore')}
            </Button>
          </div>
        ) : null}
      </div>
    </div>
  );
}

function CodeRow({ code, refundCredits, canCancel, onCancelled }: { code: Code; refundCredits: number; canCancel: boolean; onCancelled: (refunded: number) => void }) {
  const t = useTranslations('centerAdmin.codes');
  const tDetail = useTranslations('centerAdmin.codes.detail');
  const errorText = useErrorMessage();
  const [confirming, setConfirming] = useState(false);
  const status = (code.status ?? 'AVAILABLE') as keyof typeof TONES;
  // Mã hết hạn (lô tính từ ngày cấp) vẫn là AVAILABLE trong DB nên huỷ được để lấy lại credit.
  const cancellable = canCancel && (status === 'AVAILABLE' || status === 'EXPIRED');

  const cancel = useMutation({
    mutationFn: () => api.post<Cancelled>(`/api/admin/codes/${code.id}/cancel`),
    onSuccess: (result) => {
      setConfirming(false);
      onCancelled(result.refundedCredits ?? 0);
    },
  });

  return (
    <>
      <tr className="border-t border-rule align-middle">
        <td className="num py-2.5 text-muted">{code.seq}</td>
        <td className="num py-2.5 font-mono tracking-wide">{code.code}</td>
        <td className="py-2.5"><StatusPill tone={TONES[status] ?? 'neutral'}>{t(`status.${status}`)}</StatusPill></td>
        <td className="py-2.5 text-right">
          {cancellable && !confirming ? <Button variant="ghost" className="h-8 px-2" onClick={() => setConfirming(true)}>{tDetail('cancel')}</Button> : null}
        </td>
      </tr>
      {confirming ? (
        <tr>
          <td colSpan={4} className="pb-3">
            <div className="flex flex-wrap items-center gap-3 rounded-[var(--radius-card)] bg-raised px-4 py-3 text-sm">
              <span>{tDetail('confirmCancel', { credit: refundCredits })}</span>
              <span className="flex gap-2">
                <Button variant="danger" className="h-8" pending={cancel.isPending} onClick={() => cancel.mutate()}>{tDetail('confirm')}</Button>
                <Button variant="ghost" className="h-8" onClick={() => setConfirming(false)}>{tDetail('keep')}</Button>
              </span>
              {cancel.isError ? <span className="w-full text-negative" role="alert">{errorText(cancel.error)}</span> : null}
            </div>
          </td>
        </tr>
      ) : null}
    </>
  );
}
