'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Item = components['schemas']['CertificateAdminItem'];
type Page = components['schemas']['PageResponseCertificateAdminItem'];
const PAGE_SIZE = 10;
const KEY = ['admin', 'certificates'] as const;

/** Chứng chỉ đã cấp (Nhóm 11, K6; chưa có frame Figma): chỉ chủ trung tâm. Danh sách mới nhất trước; thu hồi kèm lý do (hộp xác nhận), không hoàn tác. */
export function CertificatesScreen() {
  const t = useTranslations('centerAdmin.certificates');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [page, setPage] = useState(0);
  const list = useQuery({ queryKey: [...KEY, page], queryFn: () => api.get<Page>('/api/admin/certificates', { page, size: PAGE_SIZE }), staleTime: 0, placeholderData: (previous) => previous });
  const total = list.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  return (
    <>
      <div>
        <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
        <p className="mt-1 max-w-[720px] text-sm text-muted">{t('subtitle')}</p>
      </div>
      <div className="mt-5">
        {list.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : list.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(list.error)}</Notice>
            <Button onClick={() => list.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (list.data?.items ?? []).length === 0 ? (
          <p className="text-sm text-muted">{t('empty')}</p>
        ) : (
          <ul className="flex flex-col gap-3">
            {(list.data?.items ?? []).map((item) => (
              <Row key={item.id} item={item} />
            ))}
          </ul>
        )}
      </div>
      {total > PAGE_SIZE ? (
        <nav aria-label={t('pages')} className="mt-4 flex items-center justify-between gap-3">
          <Button disabled={page === 0} onClick={() => setPage((p) => Math.max(0, p - 1))}>{t('previous')}</Button>
          <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
          <Button disabled={page + 1 >= pages} onClick={() => setPage((p) => p + 1)}>{t('next')}</Button>
        </nav>
      ) : null}
    </>
  );
}

function Row({ item }: { item: Item }) {
  const t = useTranslations('centerAdmin.certificates');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [asking, setAsking] = useState(false);
  const [reason, setReason] = useState('');
  const revoke = useMutation({
    mutationFn: () => api.post<Item>(`/api/admin/certificates/${item.id}/revoke`, { reason: reason.trim() }),
    onSuccess: () => {
      setAsking(false);
      void queryClient.invalidateQueries({ queryKey: KEY });
    },
  });
  const revoked = item.revokedAt != null;
  return (
    <li className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <p className="text-base font-semibold">{item.holderName}</p>
          <p className="text-sm text-muted">{item.courseTitle} · {t(`grades.${(item.grade ?? 'PASS') as 'PASS' | 'GOOD' | 'EXCELLENT'}`)}</p>
          <p className="num text-xs text-muted">{item.publicCode} · {t('issued', { date: format.dateTime(new Date(item.issuedAt ?? 0), { dateStyle: 'medium' }) })}</p>
        </div>
        <div className="flex items-center gap-2">
          {revoked ? <StatusPill tone="negative">{t('revoked')}</StatusPill> : <Button variant="danger" onClick={() => setAsking(true)}>{t('revoke')}</Button>}
        </div>
      </div>
      {revoked && item.revokedReason ? <p className="mt-2 text-sm text-muted">{t('revokedBecause', { reason: item.revokedReason })}</p> : null}
      {asking ? (
        <form className="mt-3 flex flex-col gap-2" onSubmit={(e) => { e.preventDefault(); if (reason.trim().length >= 3) revoke.mutate(); }}>
          <label className="text-sm font-medium">
            {t('reason')}
            <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} maxLength={500} className="mt-1 block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent" />
          </label>
          <p className="text-xs text-muted">{t('reasonHint')}</p>
          {revoke.isError ? <Notice tone="error">{errorText(revoke.error)}</Notice> : null}
          <div className="flex gap-2">
            <Button variant="danger" pending={revoke.isPending} disabled={reason.trim().length < 3} onClick={() => revoke.mutate()}>{t('confirm')}</Button>
            <Button onClick={() => setAsking(false)}>{t('cancel')}</Button>
          </div>
        </form>
      ) : null}
    </li>
  );
}
