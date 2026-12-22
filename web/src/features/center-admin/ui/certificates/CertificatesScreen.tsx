'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CertificateRequestsTab, usePendingRequests } from './CertificateRequestsTab';
import { CertificateTemplateTab } from './CertificateTemplateTab';

type Item = components['schemas']['CertificateAdminItem'];
type Page = components['schemas']['PageResponseCertificateAdminItem'];
const PAGE_SIZE = 10;
const KEY = ['admin', 'certificates'] as const;
const TABS = ['requests', 'issued', 'template'] as const;

/** Chứng chỉ (Nhóm 11, K6; chưa có frame Figma): chỉ chủ trung tâm. Tab chờ duyệt (mở đầu tiên), tab đã cấp (mới nhất trước; sửa tên hay thu hồi đều kèm lý do) và tab mẫu chứng chỉ. */
export function CertificatesScreen() {
  const t = useTranslations('centerAdmin.certificates');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [tab, setTab] = useState<(typeof TABS)[number]>('requests');
  const waiting = usePendingRequests(0).data?.total ?? 0;
  // Mở tab mẫu rồi thì giữ nó: chuyển tab không được xoá chữ đang gõ.
  const [templateOpened, setTemplateOpened] = useState(false);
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
      <div role="tablist" aria-label={t('title')} className="mt-5 flex gap-1 border-b border-border">
        {TABS.map((item) => (
          <button
            key={item}
            type="button"
            role="tab"
            aria-selected={tab === item}
            onClick={() => {
              setTab(item);
              if (item === 'template') setTemplateOpened(true);
            }}
            className={`-mb-px h-11 border-b-2 px-4 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-accent ${tab === item ? 'border-accent text-ink' : 'border-transparent text-muted hover:text-ink'}`}
          >
            {t(`tabs.${item}`)}
            {item === 'requests' && waiting > 0 ? <span className="num ml-1.5 rounded-full bg-negative px-1.5 py-0.5 text-xs font-bold text-white">{waiting}</span> : null}
          </button>
        ))}
      </div>
      {templateOpened ? <div hidden={tab !== 'template'}><CertificateTemplateTab /></div> : null}
      {tab === 'requests' ? <CertificateRequestsTab /> : null}
      {tab === 'issued' ? (
      <>
      <div className="mt-5" role="tabpanel">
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
  const [renaming, setRenaming] = useState(false);
  const [name, setName] = useState('');
  const [renameReason, setRenameReason] = useState('');
  const rename = useMutation({
    mutationFn: () => api.patch<Item>(`/api/admin/certificates/${item.id}/name`, { holderName: name.trim(), reason: renameReason.trim() }),
    onSuccess: () => {
      setRenaming(false);
      void queryClient.invalidateQueries({ queryKey: KEY });
    },
  });
  const renameReady = name.trim().length >= 2 && renameReason.trim().length >= 3;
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
          {revoked ? <StatusPill tone="negative">{t('revoked')}</StatusPill> : (
            <>
              <Button onClick={() => { setName(item.holderName ?? ''); setRenameReason(''); setAsking(false); setRenaming(true); }}>{t('rename')}</Button>
              <Button variant="danger" onClick={() => { setRenaming(false); setAsking(true); }}>{t('revoke')}</Button>
            </>
          )}
        </div>
      </div>
      {revoked && item.revokedReason ? <p className="mt-2 text-sm text-muted">{t('revokedBecause', { reason: item.revokedReason })}</p> : null}
      {renaming ? (
        <form className="mt-3 flex flex-col gap-2" onSubmit={(e) => { e.preventDefault(); if (renameReady) rename.mutate(); }}>
          <TextField label={t('renameName')} value={name} maxLength={80} autoComplete="off" onChange={(e) => setName(e.target.value)} />
          <TextField label={t('renameReason')} value={renameReason} maxLength={500} onChange={(e) => setRenameReason(e.target.value)} />
          {rename.isError ? <Notice tone="error">{errorText(rename.error)}</Notice> : null}
          <div className="flex gap-2">
            <Button type="submit" variant="primary" pending={rename.isPending} disabled={!renameReady}>{t('renameSave')}</Button>
            <Button onClick={() => setRenaming(false)}>{t('cancel')}</Button>
          </div>
        </form>
      ) : null}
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
