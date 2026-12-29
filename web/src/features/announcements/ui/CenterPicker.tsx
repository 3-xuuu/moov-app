'use client';

import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useState, type Ref } from 'react';
import { CenterStatusPill } from '@/features/moov-admin/ui/CenterStatusPill';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { LoadError } from '@/shared/ui/LoadError';
import { useDebounced } from '@/shared/useDebounced';

export type PickedCenter = { id: string; name: string };
/** Trần của api (`AnnouncementService.MAX_CENTERS`). */
export const MAX_CENTERS = 200;
const PAGE_SIZE = 20;

/** Tìm rồi tích trung tâm nhận; những trung tâm đã chọn đứng thành thẻ, bấm để bỏ. */
export function CenterPicker({ picked, onChange, error, searchRef }: { picked: PickedCenter[]; onChange: (next: PickedCenter[]) => void; error?: string; searchRef?: Ref<HTMLInputElement> }) {
  const t = useTranslations('moovAdmin.announcements.picker');
  const tCommon = useTranslations('common');
  const id = useId();
  const [query, setQuery] = useState('');
  const q = useDebounced(query.trim(), 300);
  const centers = useQuery({
    queryKey: ['moov-admin', 'centers', 'pick', q],
    queryFn: () => api.get<components['schemas']['PageResponseSummary']>('/api/moov-admin/centers', { q, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
  });
  const rows = centers.data?.items ?? [];
  const more = (centers.data?.total ?? 0) - rows.length;
  const full = picked.length >= MAX_CENTERS;
  const has = (centerId: string) => picked.some((center) => center.id === centerId);
  const remove = (centerId: string) => onChange(picked.filter((center) => center.id !== centerId));

  return (
    <div className="flex flex-col gap-2">
      <p className="num text-sm text-muted" role="status">
        {t('selected', { n: picked.length, max: MAX_CENTERS })}
      </p>
      {picked.length > 0 ? (
        <ul aria-label={t('chosen')} className="flex max-h-40 flex-wrap gap-2 overflow-y-auto">
          {picked.map((center) => (
            <li key={center.id} className="max-w-full">
              <button
                type="button"
                aria-label={t('remove', { name: center.name })}
                onClick={() => remove(center.id)}
                className="flex min-h-11 max-w-full touch-manipulation items-center gap-2 rounded-full bg-accent-soft px-4 text-sm text-accent-ink [overflow-wrap:anywhere] focus-visible:outline-2 focus-visible:outline-accent"
              >
                <span className="min-w-0 text-left">{center.name}</span>
                <span aria-hidden="true">×</span>
              </button>
            </li>
          ))}
        </ul>
      ) : null}
      {error ? (
        <p role="alert" className="text-sm text-negative">
          {error}
        </p>
      ) : null}
      <label htmlFor={id} className="text-sm font-medium">
        {t('search')}
      </label>
      <input
        id={id}
        ref={searchRef}
        type="search"
        value={query}
        onChange={(event) => setQuery(event.target.value)}
        // Enter ở ô tìm không được gửi cả biểu mẫu soạn.
        onKeyDown={(event) => {
          if (event.key === 'Enter') event.preventDefault();
        }}
        className="h-11 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
      />
      {centers.isError ? <LoadError error={centers.error} onRetry={() => void centers.refetch()} /> : null}
      {centers.isPending ? <p className="text-sm text-muted">{tCommon('loading')}</p> : null}
      {centers.data && rows.length === 0 ? <p className="text-sm text-muted">{t('none')}</p> : null}
      {rows.length > 0 ? (
        <ul aria-label={t('results')} className="max-h-64 divide-y divide-rule overflow-y-auto rounded-[var(--radius-control)] border border-border">
          {rows.map((center) => {
            const centerId = center.id ?? '';
            const checked = has(centerId);
            return (
              <li key={centerId}>
                <label className="flex min-h-11 cursor-pointer items-center gap-3 px-3 py-2 hover:bg-raised has-disabled:cursor-not-allowed has-disabled:opacity-60">
                  <input
                    type="checkbox"
                    checked={checked}
                    disabled={!checked && full}
                    onChange={() => (checked ? remove(centerId) : onChange([...picked, { id: centerId, name: center.name ?? centerId }]))}
                    className="size-5 shrink-0 accent-[var(--primary)]"
                  />
                  <span className="min-w-0 flex-1 [overflow-wrap:anywhere]">
                    <span className="block text-sm font-medium">{center.name}</span>
                    <span className="block text-xs text-muted">{center.slug}</span>
                  </span>
                  {center.status && center.status !== 'ACTIVE' ? <CenterStatusPill status={center.status} /> : null}
                </label>
              </li>
            );
          })}
        </ul>
      ) : null}
      {full ? <p className="text-sm text-muted">{t('full', { max: MAX_CENTERS })}</p> : null}
      {more > 0 ? <p className="text-sm text-muted">{t('more', { n: more })}</p> : null}
    </div>
  );
}
