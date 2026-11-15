'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import type { FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { centerKey } from './queries';

type DirectoryModeration = components['schemas']['DirectoryModeration'];

/** Danh bạ công khai: Moov admin gỡ một trung tâm khỏi trang /parents (khi nội dung sai, rác) hoặc cho hiện lại. */
export function DirectoryPanel({ centerId }: { centerId: string }) {
  const t = useTranslations('moovAdmin.center.directory');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const key = [...centerKey(centerId), 'directory'] as const;
  const state = useQuery({
    queryKey: key,
    queryFn: () => api.get<DirectoryModeration>(`/api/moov-admin/centers/${encodeURIComponent(centerId)}/directory`),
  });
  const change = useMutation({
    mutationFn: (body: { blocked: boolean; reason: string }) =>
      api.put<DirectoryModeration>(`/api/moov-admin/centers/${encodeURIComponent(centerId)}/directory`, body),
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
