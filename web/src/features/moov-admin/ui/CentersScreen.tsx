'use client';

import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CenterStatusPill, type CenterStatus } from './CenterStatusPill';

type CenterPage = components['schemas']['PageResponseSummary'];

const PAGE_SIZE = 20;
const FILTERS: Array<CenterStatus | ''> = ['', 'ACTIVE', 'SUSPENDED', 'CLOSED'];

/** Danh sách trung tâm. Câu hỏi của màn hình: trung tâm nào, đang ở trạng thái gì, còn bao nhiêu credit. */
export function CentersScreen() {
  const t = useTranslations('moovAdmin');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState<CenterStatus | ''>('');
  const [page, setPage] = useState(0);

  const centers = useQuery({
    queryKey: ['moov-admin', 'centers', { query, status, page }],
    queryFn: () => api.get<CenterPage>('/api/moov-admin/centers', { q: query, status, page, size: PAGE_SIZE }),
    // Đổi trang hay bộ lọc vẫn giữ bảng cũ tới khi có dữ liệu mới: bảng không nháy trống.
    placeholderData: keepPreviousData,
  });

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setQuery(String(new FormData(event.currentTarget).get('q') ?? '').trim());
    setPage(0);
  }

  const rows = centers.data?.items ?? [];
  const total = centers.data?.total ?? 0;
  const from = total === 0 ? 0 : page * PAGE_SIZE + 1;
  const to = page * PAGE_SIZE + rows.length;

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('centers.title')}</h1>

      <div className="mt-5 flex max-w-[1120px] flex-col gap-4">
        <div className="flex flex-col gap-3 md:flex-row md:items-center md:justify-between">
          <div role="group" aria-label={t('centers.filterLabel')} className="-mx-1 flex gap-1 overflow-x-auto px-1">
            {FILTERS.map((value) => (
              <button
                key={value || 'all'}
                type="button"
                aria-pressed={status === value}
                onClick={() => {
                  setStatus(value);
                  setPage(0);
                }}
                className={`h-9 shrink-0 rounded-[var(--radius-control)] px-3 text-sm whitespace-nowrap ${
                  status === value ? 'bg-accent-soft font-medium text-accent-ink' : 'text-muted hover:bg-raised hover:text-ink'
                }`}
              >
                {value ? t(`status.${value}`) : t('centers.all')}
              </button>
            ))}
          </div>
          <form role="search" onSubmit={search} className="flex gap-2">
            <label className="sr-only" htmlFor="center-search">
              {t('centers.search')}
            </label>
            <input
              id="center-search"
              name="q"
              type="search"
              defaultValue={query}
              placeholder={t('centers.search')}
              className="h-9 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track md:w-72 md:text-sm"
            />
          </form>
        </div>

        {centers.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : centers.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(centers.error)}</Notice>
            <Button onClick={() => centers.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">
            {query || status ? t('centers.empty') : t('centers.none')}
          </p>
        ) : (
          <table className="w-full table-fixed border-collapse text-sm">
            <thead>
              <tr className="h-9 text-left text-xs text-muted">
                <th scope="col" className="font-normal">{t('centers.name')}</th>
                <th scope="col" className="hidden w-[140px] font-normal sm:table-cell">{t('centers.state')}</th>
                <th scope="col" className="hidden w-[120px] text-right font-normal md:table-cell">{t('centers.created')}</th>
                <th scope="col" className="w-[110px] text-right font-normal sm:w-[140px]">{t('centers.balance')}</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((center) => (
                <tr key={center.id} className="border-t border-rule hover:bg-raised/60">
                  <td className="py-3 pr-3">
                    <Link href={`/moov-admin/centers/${center.id}`} className="block truncate font-medium text-accent-ink hover:underline">
                      {center.name}
                    </Link>
                    <span className="block truncate text-[13px] text-muted">{center.slug}</span>
                    <span className="mt-1.5 block sm:hidden">
                      <CenterStatusPill status={center.status} />
                    </span>
                  </td>
                  <td className="hidden py-3 pr-3 sm:table-cell">
                    <CenterStatusPill status={center.status} />
                  </td>
                  <td className="num hidden py-3 pr-3 text-right text-muted md:table-cell">
                    {center.createdAt ? format.dateTime(new Date(center.createdAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—'}
                  </td>
                  <td className="num py-3 text-right font-medium">{format.number(center.creditBalance ?? 0)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}

        {total > 0 ? (
          <div className="flex items-center justify-between gap-3">
            <span className="num text-sm text-muted">{t('centers.range', { from, to, total })}</span>
            <span className="flex gap-2">
              <Button disabled={page === 0 || centers.isFetching} onClick={() => setPage((p) => p - 1)}>
                {t('centers.prev')}
              </Button>
              <Button disabled={to >= total || centers.isFetching} onClick={() => setPage((p) => p + 1)}>
                {t('centers.next')}
              </Button>
            </span>
          </div>
        ) : null}
      </div>
    </>
  );
}
