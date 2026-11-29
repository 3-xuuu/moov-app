'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import { useNow } from '@/shared/useNow';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Season = components['schemas']['SeasonAdmin'];

export const SEASONS_KEY = ['moov-admin', 'arena', 'seasons'] as const;

/** Instant của api thành giá trị cho ô `datetime-local` (giờ máy của người xem, không có múi giờ). */
function toLocalInput(iso: string | undefined): string {
  if (!iso) return '';
  const date = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

/** Ô `datetime-local` (giờ máy) thành Instant ISO gửi api; rỗng hay sai thì null. */
function fromLocalInput(value: FormDataEntryValue | null): string | null {
  const text = String(value ?? '');
  const time = new Date(text).getTime();
  return text && !Number.isNaN(time) ? new Date(time).toISOString() : null;
}

/**
 * Các mùa Đấu trường. Mùa không được chồng nhau (mùa hiện tại là mùa chứa thời điểm bây giờ); mùa đã bắt đầu không đổi được ngày bắt đầu; mùa đã có
 * trận hay điểm hạng không xoá được. Api kiểm lại mọi luật này, web chỉ nói trước cho người dùng đỡ bấm hỏng.
 */
export function SeasonsPanel() {
  const t = useTranslations('moovAdmin.arena.seasons');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const format = useFormatter();
  const now = useNow();
  const seasons = useQuery({ queryKey: SEASONS_KEY, queryFn: () => api.get<Season[]>('/api/moov-admin/arena/seasons'), staleTime: 0 });
  const [dialog, setDialog] = useState<{ kind: 'create' } | { kind: 'edit'; season: Season } | { kind: 'delete'; season: Season } | null>(null);
  const date = (iso: string | undefined) => (iso ? format.dateTime(new Date(iso), { dateStyle: 'medium', timeStyle: 'short' }) : '');

  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="max-w-[640px] text-sm text-muted">{t('help')}</p>
        <Button variant="primary" onClick={() => setDialog({ kind: 'create' })}>
          {t('add')}
        </Button>
      </div>
      <div className="mt-4">
        {seasons.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : seasons.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(seasons.error)}</Notice>
            <Button onClick={() => seasons.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : seasons.data.length === 0 ? (
          <Notice tone="info">{t('empty')}</Notice>
        ) : (
          <ul aria-label={t('list')} className="flex flex-col gap-3">
            {seasons.data.map((season) => {
              const upcoming = !season.current && now !== null && new Date(season.startsAt ?? 0).getTime() > now;
              return (
                <li key={season.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 rounded-[var(--radius-card)] border border-border bg-surface p-4">
                  <div className="min-w-0 flex-1">
                    <h2 className="flex flex-wrap items-center gap-2 text-base font-semibold">
                      {season.name}
                      <StatusPill tone={season.current ? 'positive' : upcoming ? 'accent' : 'neutral'}>{t(season.current ? 'current' : upcoming ? 'upcoming' : 'ended')}</StatusPill>
                    </h2>
                    <p className="num mt-0.5 text-[13px] text-muted">
                      {date(season.startsAt)} – {date(season.endsAt)}
                    </p>
                    <p className="num mt-0.5 text-[13px] text-muted">{t('usage', { matches: season.matches ?? 0, players: season.players ?? 0 })}</p>
                  </div>
                  <div className="flex gap-2">
                    <Button onClick={() => setDialog({ kind: 'edit', season })}>{t('edit', { name: season.name ?? '' })}</Button>
                    <Button variant="danger" onClick={() => setDialog({ kind: 'delete', season })}>
                      {t('delete', { name: season.name ?? '' })}
                    </Button>
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </div>
      {dialog?.kind === 'create' ? <SeasonDialog season={null} onClose={() => setDialog(null)} /> : null}
      {dialog?.kind === 'edit' ? <SeasonDialog season={dialog.season} onClose={() => setDialog(null)} /> : null}
      {dialog?.kind === 'delete' ? <DeleteSeasonDialog season={dialog.season} onClose={() => setDialog(null)} /> : null}
    </>
  );
}

function SeasonDialog({ season, onClose }: { season: Season | null; onClose: () => void }) {
  const t = useTranslations('moovAdmin.arena.seasons.dialog');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const creating = season === null;
  const now = useNow();
  const started = !creating && now !== null && new Date(season.startsAt ?? 0).getTime() <= now;
  const [rangeError, setRangeError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: (body: { name: string; startsAt: string; endsAt: string }) =>
      creating ? api.post<Season>('/api/moov-admin/arena/seasons', body) : api.put<Season>(`/api/moov-admin/arena/seasons/${season.id}`, body),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: SEASONS_KEY });
      onClose();
    },
  });

  function submit(form: FormData) {
    const startsAt = started ? (season?.startsAt ?? null) : fromLocalInput(form.get('startsAt'));
    const endsAt = fromLocalInput(form.get('endsAt'));
    if (!startsAt || !endsAt || new Date(endsAt).getTime() <= new Date(startsAt).getTime()) {
      setRangeError(t('rangeInvalid'));
      return;
    }
    setRangeError(null);
    save.mutate({ name: String(form.get('name') ?? '').trim(), startsAt, endsAt });
  }

  return (
    <FormDialog
      title={creating ? t('createTitle') : t('editTitle', { name: season.name ?? '' })}
      description={creating ? t('createDescription') : undefined}
      submitLabel={creating ? t('create') : t('save')}
      cancelLabel={t('cancel')}
      pending={save.isPending}
      error={rangeError ?? (save.isError ? errorText(save.error) : null)}
      onSubmit={submit}
      onCancel={onClose}
    >
      <TextField label={t('name')} name="name" required maxLength={60} defaultValue={season?.name ?? ''} autoFocus autoComplete="off" />
      <TextField
        label={t('startsAt')}
        hint={started ? t('startedHint') : undefined}
        name="startsAt"
        type="datetime-local"
        required={!started}
        disabled={started}
        defaultValue={toLocalInput(season?.startsAt)}
      />
      <TextField label={t('endsAt')} name="endsAt" type="datetime-local" required defaultValue={toLocalInput(season?.endsAt)} />
    </FormDialog>
  );
}

function DeleteSeasonDialog({ season, onClose }: { season: Season; onClose: () => void }) {
  const t = useTranslations('moovAdmin.arena.seasons.deleteDialog');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const remove = useMutation({
    mutationFn: () => api.del<void>(`/api/moov-admin/arena/seasons/${season.id}`),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: SEASONS_KEY });
      onClose();
    },
  });
  return (
    <ConfirmDialog
      title={t('title')}
      subtitle={season.name}
      confirmLabel={t('confirm')}
      cancelLabel={t('cancel')}
      pending={remove.isPending}
      error={remove.isError ? errorText(remove.error) : null}
      onConfirm={() => remove.mutate()}
      onCancel={onClose}
    >
      {t('text')}
    </ConfirmDialog>
  );
}
