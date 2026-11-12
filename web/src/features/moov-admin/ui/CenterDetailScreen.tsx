'use client';

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { centerUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CenterStatusPill, isCenterStatus, type CenterStatus } from './CenterStatusPill';

type Summary = components['schemas']['Summary'];
type LedgerPage = components['schemas']['LedgerPage'];
type Entry = components['schemas']['EntryView'];

const LEDGER_SIZE = 20;
const STATUSES: CenterStatus[] = ['ACTIVE', 'SUSPENDED', 'CLOSED'];

/** Một trung tâm. Câu hỏi của màn hình: trung tâm này còn bao nhiêu credit, và tiền vào ra thế nào. */
export function CenterDetailScreen({ centerId }: { centerId: string }) {
  const t = useTranslations('moovAdmin.center');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const origin = useOrigin();
  const center = useQuery({
    queryKey: ['moov-admin', 'center', centerId],
    queryFn: () => api.get<Summary>(`/api/moov-admin/centers/${centerId}`),
  });

  if (center.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (center.isError) {
    return (
      <div className="flex max-w-[420px] flex-col items-start gap-3">
        <BackLink />
        <Notice tone="error">{errorText(center.error)}</Notice>
      </div>
    );
  }

  const data = center.data;
  return (
    <>
      <BackLink />
      <div className="mt-3 flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-3">
            <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{data.name}</h1>
            <CenterStatusPill status={data.status} />
          </div>
          <p className="mt-1 text-sm text-muted">
            {data.slug}
            {data.createdAt ? ` · ${t('registered', { date: format.dateTime(new Date(data.createdAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) })}` : ''}
          </p>
        </div>
        {origin && data.slug ? (
          <a href={centerUrl(origin, data.slug, '/admin')} className="inline-flex h-10 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium hover:bg-raised">
            {t('openAdmin')}
          </a>
        ) : null}
      </div>

      <div className="mt-6 grid max-w-[1120px] items-start gap-6 lg:grid-cols-[minmax(0,1fr)_340px]">
        <CreditPanel centerId={centerId} balance={data.creditBalance ?? 0} />
        <div className="flex flex-col gap-6">
          <StatusPanel centerId={centerId} current={isCenterStatus(data.status) ? data.status : undefined} />
          <DirectoryPanel centerId={centerId} />
        </div>
      </div>
    </>
  );
}

function BackLink() {
  const t = useTranslations('moovAdmin.center');
  return (
    <Link href="/moov-admin" className="text-sm text-muted hover:text-ink">
      ← {t('back')}
    </Link>
  );
}

function CreditPanel({ centerId, balance }: { centerId: string; balance: number }) {
  const t = useTranslations('moovAdmin.center');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  // Mỗi lần mở form một requestId mới. Gửi lại (bấm đúp, mạng lỗi) giữ nguyên id, nên api chỉ ghi sổ một lần.
  const [requestId, setRequestId] = useState<string | null>(null);
  const [posted, setPosted] = useState<string | null>(null);

  const ledger = useInfiniteQuery({
    queryKey: ['moov-admin', 'ledger', centerId],
    queryFn: ({ pageParam }) => api.get<LedgerPage>(`/api/moov-admin/centers/${centerId}/credit-ledger`, { page: pageParam, size: LEDGER_SIZE }),
    initialPageParam: 0,
    getNextPageParam: (last) => {
      const page = last.entries?.page ?? 0;
      return (page + 1) * LEDGER_SIZE < (last.entries?.total ?? 0) ? page + 1 : undefined;
    },
  });

  const adjust = useMutation({
    mutationFn: (body: { delta: number; note: string; requestId: string }) => api.post<Entry>(`/api/moov-admin/centers/${centerId}/credit-adjustments`, body),
    onSuccess: (entry) => {
      setRequestId(null);
      setPosted(t('adjusted', { delta: signed(entry.delta ?? 0, format.number), balance: format.number(entry.balanceAfter ?? 0) }));
      void queryClient.invalidateQueries({ queryKey: ['moov-admin'] });
    },
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!requestId) return;
    const form = new FormData(event.currentTarget);
    adjust.mutate({ delta: Number(form.get('delta')), note: String(form.get('note')).trim(), requestId });
  }

  const entries = ledger.data?.pages.flatMap((page) => page.entries?.items ?? []) ?? [];
  const total = ledger.data?.pages[0]?.entries?.total ?? 0;

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h2 className="text-sm text-muted">{t('balance')}</h2>
          <p className="mt-1">
            <span className="num text-[32px] leading-10 font-semibold">{format.number(balance)}</span>
            <span className="ml-1.5 text-sm text-muted">{t('credits')}</span>
          </p>
        </div>
        {requestId ? null : (
          <Button
            variant="primary"
            onClick={() => {
              setPosted(null);
              adjust.reset();
              setRequestId(crypto.randomUUID());
            }}
          >
            {t('adjust')}
          </Button>
        )}
      </div>

      {posted ? (
        <div className="mt-4">
          <Notice tone="success">{posted}</Notice>
        </div>
      ) : null}

      {requestId ? (
        <form onSubmit={submit} className="mt-5 rounded-[var(--radius-card)] bg-raised p-4">
          <h3 className="text-sm font-semibold">{t('adjust')}</h3>
          {adjust.isError ? (
            <div className="mt-3">
              <Notice tone="error">{errorText(adjust.error)}</Notice>
            </div>
          ) : null}
          <div className="mt-3 grid gap-4 sm:grid-cols-[160px_minmax(0,1fr)]">
            <TextField label={t('delta')} name="delta" type="number" inputMode="numeric" step={1} min={-1_000_000} max={1_000_000} required hint={t('deltaHint')} autoFocus />
            <TextField label={t('note')} name="note" minLength={3} maxLength={500} required hint={t('noteHint')} />
          </div>
          <div className="mt-4 flex justify-end gap-2">
            <Button variant="ghost" onClick={() => setRequestId(null)}>
              {t('cancel')}
            </Button>
            <Button type="submit" variant="primary" pending={adjust.isPending}>
              {t('submit')}
            </Button>
          </div>
        </form>
      ) : null}

      <h2 className="mt-8 text-base font-semibold">{t('ledger')}</h2>
      {ledger.isPending ? (
        <p className="mt-3 text-sm text-muted">{tCommon('loading')}</p>
      ) : ledger.isError ? (
        <div className="mt-3 flex flex-col items-start gap-3">
          <Notice tone="error">{errorText(ledger.error)}</Notice>
          <Button onClick={() => ledger.refetch()}>{tCommon('retry')}</Button>
        </div>
      ) : entries.length === 0 ? (
        <p className="mt-3 rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('ledgerEmpty')}</p>
      ) : (
        <>
          <table className="mt-2 w-full table-fixed border-collapse text-sm">
            <thead>
              <tr className="h-9 text-left text-xs text-muted">
                <th scope="col" className="hidden w-[150px] font-normal sm:table-cell">{t('when')}</th>
                <th scope="col" className="font-normal">{t('type')}</th>
                <th scope="col" className="w-[88px] text-right font-normal">{t('change')}</th>
                <th scope="col" className="hidden w-[96px] text-right font-normal sm:table-cell">{t('after')}</th>
              </tr>
            </thead>
            <tbody>
              {entries.map((entry) => (
                <LedgerRow key={entry.id} entry={entry} />
              ))}
            </tbody>
          </table>
          {ledger.hasNextPage ? (
            <div className="mt-3 flex items-center justify-between">
              <span className="num text-sm text-muted">{t('shown', { shown: entries.length, total })}</span>
              <Button onClick={() => ledger.fetchNextPage()} pending={ledger.isFetchingNextPage}>
                {t('loadMore')}
              </Button>
            </div>
          ) : null}
        </>
      )}
    </section>
  );
}

/** Dấu nằm trong chữ (+5, −3), không trong màu: cộng hay trừ đều in mực thường (style app-screen). */
function signed(value: number, formatNumber: (n: number) => string): string {
  return value > 0 ? `+${formatNumber(value)}` : `−${formatNumber(Math.abs(value))}`;
}

function LedgerRow({ entry }: { entry: Entry }) {
  const t = useTranslations('moovAdmin.center');
  const format = useFormatter();
  const type = entry.type;
  const label = type === 'TOPUP' || type === 'MANUAL_ADJUST' || type === 'CODE_ISSUE' || type === 'CODE_CANCEL_REFUND' ? t(`types.${type}`) : (type ?? '—');
  const when = entry.createdAt
    ? format.dateTime(new Date(entry.createdAt), { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' })
    : '—';
  return (
    <tr className="border-t border-rule align-top">
      <td className="num hidden py-2.5 pr-3 whitespace-nowrap text-muted sm:table-cell">{when}</td>
      <td className="py-2.5 pr-3">
        <span className="block truncate">{label}</span>
        {entry.note ? <span className="block truncate text-[13px] text-muted">{entry.note}</span> : null}
        {/* Điện thoại: thời điểm xuống dòng dưới, không bị bỏ. */}
        <span className="num block text-[13px] text-muted sm:hidden">{when}</span>
      </td>
      <td className="num py-2.5 text-right font-medium">{signed(entry.delta ?? 0, format.number)}</td>
      <td className="num hidden py-2.5 text-right text-muted sm:table-cell">{format.number(entry.balanceAfter ?? 0)}</td>
    </tr>
  );
}

function StatusPanel({ centerId, current }: { centerId: string; current: CenterStatus | undefined }) {
  const t = useTranslations('moovAdmin');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const choices = STATUSES.filter((s) => s !== current);
  const [picked, setPicked] = useState<CenterStatus | null>(null);
  // Đổi xong thì trạng thái vừa chọn thành trạng thái hiện tại và rời khỏi danh sách: khi đó về lựa chọn đầu.
  const next = picked && choices.includes(picked) ? picked : (choices[0] ?? 'ACTIVE');

  const change = useMutation({
    mutationFn: (body: { status: CenterStatus; reason: string }) => api.patch<{ status?: string }>(`/api/moov-admin/centers/${centerId}/status`, body),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['moov-admin'] }),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    change.mutate({ status: next, reason: String(new FormData(event.currentTarget).get('reason')).trim() });
  }

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 className="text-base font-semibold">{t('center.statusSection')}</h2>
      <p className="mt-1 text-sm text-muted">{t('center.statusHint')}</p>
      <form onSubmit={submit} className="mt-4 flex flex-col gap-4">
        {change.isError ? <Notice tone="error">{errorText(change.error)}</Notice> : null}
        {change.isSuccess ? <Notice tone="success">{t('center.statusChanged', { status: t(`status.${change.variables.status}`) })}</Notice> : null}
        <div>
          <label htmlFor="center-status" className="mb-2 block text-sm font-medium">
            {t('center.newStatus')}
          </label>
          <select
            id="center-status"
            value={next}
            onChange={(e) => {
              const value = e.target.value;
              if (isCenterStatus(value)) setPicked(value);
            }}
            className="h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base sm:text-sm"
          >
            {choices.map((s) => (
              <option key={s} value={s}>
                {t(`status.${s}`)}
              </option>
            ))}
          </select>
        </div>
        <TextField label={t('center.reason')} name="reason" minLength={3} maxLength={500} required hint={t('center.reasonHint')} />
        <Button type="submit" pending={change.isPending} className="self-end">
          {t('center.changeStatus')}
        </Button>
      </form>
    </section>
  );
}

type DirectoryModeration = components['schemas']['DirectoryModeration'];

/** Danh bạ công khai: Moov admin gỡ một trung tâm khỏi trang /parents (khi nội dung sai, rác) hoặc cho hiện lại. */
function DirectoryPanel({ centerId }: { centerId: string }) {
  const t = useTranslations('moovAdmin.center.directory');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const key = ['moov-admin', 'center', centerId, 'directory'] as const;
  const state = useQuery({ queryKey: key, queryFn: () => api.get<DirectoryModeration>(`/api/moov-admin/centers/${centerId}/directory`) });
  const change = useMutation({
    mutationFn: (body: { blocked: boolean; reason: string }) => api.put<DirectoryModeration>(`/api/moov-admin/centers/${centerId}/directory`, body),
    onSuccess: (data) => queryClient.setQueryData(key, data),
  });

  if (!state.data) return null;
  const blocked = state.data.blocked ?? false;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    change.mutate({ blocked: !blocked, reason: String(new FormData(form).get('reason')).trim() }, { onSuccess: () => form.reset() });
  }

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 className="text-base font-semibold">{t('section')}</h2>
      <p className="mt-1 text-sm text-muted">{blocked ? t('stateBlocked') : state.data.listed ? t('stateListed') : t('stateHidden')}</p>
      <form onSubmit={submit} className="mt-4 flex flex-col gap-4">
        {change.isError ? <Notice tone="error">{errorText(change.error)}</Notice> : null}
        {change.isSuccess ? <Notice tone="success">{t('changed')}</Notice> : null}
        <TextField label={t('reason')} name="reason" minLength={3} maxLength={500} required hint={t('reasonHint')} />
        <Button type="submit" variant={blocked ? 'secondary' : 'danger'} pending={change.isPending} className="self-end">
          {blocked ? t('unblock') : t('block')}
        </Button>
      </form>
    </section>
  );
}
