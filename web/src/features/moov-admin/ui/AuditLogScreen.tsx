'use client';

import { useInfiniteQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type AuditPage = components['schemas']['PageResponseEntry'];
type AuditEntry = components['schemas']['Entry'];

const PAGE_SIZE = 50;

/** Nhật ký thao tác, mới nhất trước. Câu hỏi của màn hình: ai đã làm gì, lúc nào. */
export function AuditLogScreen() {
  const t = useTranslations('moovAdmin.audit');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const log = useInfiniteQuery({
    queryKey: ['moov-admin', 'audit-log'],
    queryFn: ({ pageParam }) => api.get<AuditPage>('/api/moov-admin/audit-log', { page: pageParam, size: PAGE_SIZE }),
    initialPageParam: 0,
    getNextPageParam: (last) => {
      const page = last.page ?? 0;
      return (page + 1) * PAGE_SIZE < (last.total ?? 0) ? page + 1 : undefined;
    },
  });
  const rows = log.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const total = log.data?.pages[0]?.total ?? 0;

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
      <div className="mt-6 max-w-[1120px]">
        {log.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : log.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(log.error)}</Notice>
            <Button onClick={() => log.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty')}</p>
        ) : (
          <>
            <table className="w-full table-fixed border-collapse text-sm">
              <thead>
                <tr className="h-9 text-left text-xs text-muted">
                  <th scope="col" className="w-[140px] font-normal">{t('when')}</th>
                  <th scope="col" className="font-normal">{t('action')}</th>
                  <th scope="col" className="hidden font-normal md:table-cell">{t('detail')}</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((entry) => (
                  <AuditRow key={entry.id} entry={entry} />
                ))}
              </tbody>
            </table>
            {log.hasNextPage ? (
              <div className="mt-3 flex items-center justify-between">
                <span className="num text-sm text-muted">{t('shown', { shown: rows.length, total })}</span>
                <Button onClick={() => log.fetchNextPage()} pending={log.isFetchingNextPage}>
                  {t('loadMore')}
                </Button>
              </div>
            ) : null}
          </>
        )}
      </div>
    </>
  );
}

function AuditRow({ entry }: { entry: AuditEntry }) {
  const t = useTranslations('moovAdmin.audit');
  const format = useFormatter();
  const action = entry.action ?? '';
  // Key của next-intl không chứa dấu chấm: center.status_change tra ở actions.center_status_change.
  const key = `actions.${action.replaceAll('.', '_')}`;
  const label = t.has(key) ? t(key) : action;
  const detail = entry.payload === undefined || entry.payload === null ? '' : JSON.stringify(entry.payload);
  const target = [entry.targetType, entry.targetId].filter(Boolean).join(' ');

  return (
    <tr className="border-t border-rule align-top">
      <td className="num py-2.5 pr-3 text-muted">
        {entry.createdAt ? format.dateTime(new Date(entry.createdAt), { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' }) : '—'}
      </td>
      <td className="py-2.5 pr-3">
        <span className="block font-medium">{label}</span>
        <span className="block truncate text-[13px] text-muted">{target || '—'}</span>
        {/* Điện thoại: chi tiết xuống dòng ba, không bị bỏ. */}
        {detail ? <span className="mt-1 block truncate text-[13px] text-muted md:hidden">{detail}</span> : null}
      </td>
      <td className="hidden py-2.5 md:table-cell">
        <span className="block truncate text-[13px] text-muted" title={detail}>
          {detail || '—'}
        </span>
      </td>
    </tr>
  );
}
