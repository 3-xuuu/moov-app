'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { SubmittedProject } from '../capstones/CapstonesScreen';

type Item = components['schemas']['CertificateRequestItem'];
type Page = components['schemas']['PageResponseCertificateRequestItem'];
const PAGE_SIZE = 10;
const KEY = ['admin', 'certificates'] as const;

export function usePendingRequests(page: number) {
  return useQuery({ queryKey: [...KEY, 'requests', page], queryFn: () => api.get<Page>('/api/admin/certificates/requests', { page, size: PAGE_SIZE }), staleTime: 0, placeholderData: (previous) => previous });
}

/** Yêu cầu cấp chứng chỉ đang chờ (gửi trước đứng trước): mỗi thẻ đủ thông tin để cấp hoặc trả lại cho phụ huynh kèm lý do. */
export function CertificateRequestsTab() {
  const t = useTranslations('centerAdmin.certificates');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [page, setPage] = useState(0);
  const list = usePendingRequests(page);
  const total = list.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  // Duyệt xong yêu cầu cuối của trang cuối: lùi về trang còn yêu cầu.
  if (list.data && !list.isPlaceholderData && page >= pages) setPage(pages - 1);
  return (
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
          <p className="text-sm text-muted">{t('requests.empty')}</p>
        ) : (
          <ul className="flex flex-col gap-4">
            {(list.data?.items ?? []).map((item) => (
              <RequestCard key={`${item.id}:${item.holderName}`} item={item} />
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

function RequestCard({ item }: { item: Item }) {
  const t = useTranslations('centerAdmin.certificates');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const [viewing, setViewing] = useState(false);
  const [returning, setReturning] = useState(false);
  const [reason, setReason] = useState('');
  const done = () => void queryClient.invalidateQueries({ queryKey: KEY });
  // Gửi đúng tên đang hiện: phụ huynh vừa sửa thì máy chủ từ chối và danh sách tải lại tên mới.
  const approve = useMutation({ mutationFn: () => api.post<unknown>(`/api/admin/certificates/requests/${item.id}/approve`, { holderName: item.holderName }), onSettled: done });
  const sendBack = useMutation({ mutationFn: () => api.post<unknown>(`/api/admin/certificates/requests/${item.id}/return`, { reason: reason.trim() }), onSuccess: done });
  const day = (iso: string | undefined) => (iso ? format.dateTime(new Date(iso), { dateStyle: 'medium' }) : '');
  const project =
    item.capstoneStatus === 'NOT_REQUIRED'
      ? t('requests.examOnly')
      : item.capstoneStatus === 'APPROVED'
        ? t('requests.projectValue', { score: item.capstoneScore ?? 0, date: day(item.capstoneApprovedAt) })
        : t('requests.projectMissing');
  const rows: [string, ReactNode][] = [
    [t('requests.course'), item.courseTitle],
    [t('requests.lessons'), `${item.lessonsDone ?? 0}/${item.lessonsTotal ?? 0}`],
    [t('requests.exam'), item.examScore == null ? '–' : t('requests.examValue', { score: item.examScore, pass: item.passScore ?? 0 })],
    [t('requests.project'), project],
    [t('requests.grade'), item.grade ? t(`grades.${item.grade as 'PASS' | 'GOOD' | 'EXCELLENT'}`) : '–'],
  ];
  return (
    <li className="rounded-[var(--radius-card)] border border-border bg-surface p-4">
      <p className="text-lg font-semibold">{item.holderName}</p>
      <p className="num text-xs text-muted">
        {item.nickname ? `${t('requests.nickname', { name: item.nickname })} · ` : ''}
        {t('requests.sent', { date: item.requestedAt ? format.dateTime(new Date(item.requestedAt), { dateStyle: 'medium', timeStyle: 'short' }) : '' })}
      </p>
      <dl className="num mt-3 grid grid-cols-[minmax(110px,160px)_1fr] gap-x-3 gap-y-1 text-sm">
        {rows.map(([label, value]) => (
          <div key={label} className="contents">
            <dt className="text-muted">{label}</dt>
            <dd>{value}</dd>
          </div>
        ))}
      </dl>
      {item.capstoneId ? (
        <div className="mt-3 flex flex-col items-start gap-3">
          <Button aria-expanded={viewing} onClick={() => setViewing(!viewing)}>{t(viewing ? 'requests.hide' : 'requests.view')}</Button>
          {viewing ? <SubmittedProject id={item.capstoneId} /> : null}
        </div>
      ) : null}
      {item.eligible ? null : <div className="mt-3"><Notice tone="error">{t('requests.notEligible')}</Notice></div>}
      {approve.isError ? <div className="mt-3"><Notice tone="error">{errorText(approve.error)}</Notice></div> : null}
      {sendBack.isError ? <div className="mt-3"><Notice tone="error">{errorText(sendBack.error)}</Notice></div> : null}
      {returning ? (
        <form
          className="mt-3 flex flex-col gap-2"
          onSubmit={(event) => {
            event.preventDefault();
            if (reason.trim().length >= 3) sendBack.mutate();
          }}
        >
          <label className="text-sm font-medium">
            {t('requests.reason')}
            <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} maxLength={500} className="mt-1 block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent" />
          </label>
          <div className="flex flex-wrap gap-2">
            <Button type="submit" variant="primary" disabled={reason.trim().length < 3} pending={sendBack.isPending}>{t('requests.confirmReturn')}</Button>
            <Button type="button" onClick={() => setReturning(false)}>{t('cancel')}</Button>
          </div>
        </form>
      ) : (
        <div className="mt-3 flex flex-wrap gap-2">
          <Button variant="primary" disabled={!item.eligible} pending={approve.isPending} onClick={() => approve.mutate()}>{t('requests.approve')}</Button>
          <Button onClick={() => setReturning(true)}>{t('requests.sendBack')}</Button>
        </div>
      )}
    </li>
  );
}
