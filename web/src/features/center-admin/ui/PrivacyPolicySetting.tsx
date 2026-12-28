'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Policy = components['schemas']['PrivacyPolicy'];
type Mode = 'url' | 'text';

const KEY = ['admin', 'privacy-policy'] as const;
// Cùng giới hạn với api (PrivacyPolicyService).
const MAX_URL = 500;
const MAX_TEXT = 20_000;
const FIELD = 'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors placeholder:text-muted focus:border-accent aria-invalid:border-negative';

/** Chính sách bảo mật của trung tâm cho học sinh (V183): một link https hoặc chữ thuần, gỡ đi thì app dùng chính sách của Moov App. */
export function PrivacyPolicySetting() {
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const policy = useQuery({ queryKey: KEY, queryFn: () => api.get<Policy>('/api/admin/privacy-policy') });
  // Xét `data` chứ không xét `isError`: tải lại ngầm mà lỗi thì không gỡ form đang gõ.
  if (policy.data) return <PolicyForm saved={policy.data} />;
  if (policy.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  return (
    <div className="flex flex-col items-start gap-3">
      <Notice tone="error">{errorText(policy.error)}</Notice>
      <Button className="min-h-11" onClick={() => policy.refetch()}>
        {tCommon('retry')}
      </Button>
    </div>
  );
}

function PolicyForm({ saved }: { saved: Policy }) {
  const t = useTranslations('centerAdmin.branding.privacy');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const id = useId();
  const [mode, setMode] = useState<Mode>(saved.text ? 'text' : 'url');
  const [url, setUrl] = useState(saved.url ?? '');
  const [text, setText] = useState(saved.text ?? '');
  const value = (mode === 'url' ? url : text).trim();
  const angle = mode === 'text' && /[<>]/.test(text);
  const current = saved.url ?? (saved.text ? '/privacy-policy' : null);

  const save = useMutation({
    mutationFn: (body: components['schemas']['UpdatePrivacyPolicyRequest']) => api.put<Policy>('/api/admin/privacy-policy', body),
    onSuccess: (data) => {
      queryClient.setQueryData(KEY, data);
      if (!data.url && !data.text) {
        setUrl('');
        setText('');
      }
    },
  });
  const removed = save.isSuccess && !save.data.url && !save.data.text;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (value && !angle) save.mutate(mode === 'url' ? { url: value } : { text });
  }
  /** Sửa là xoá thông báo "Đã lưu" và lỗi cũ. */
  function edit(setter: (next: string) => void) {
    return (next: string) => {
      save.reset();
      setter(next);
    };
  }

  return (
    <form onSubmit={submit} noValidate className="flex min-w-0 flex-col gap-4">
      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      <fieldset className="flex flex-col gap-1 sm:flex-row sm:gap-6">
        <legend className="sr-only">{t('title')}</legend>
        {(['url', 'text'] as const).map((option) => (
          <label key={option} className="flex min-h-11 cursor-pointer items-center gap-3 text-sm font-medium">
            <input
              type="radio"
              name={`${id}-mode`}
              checked={mode === option}
              onChange={() => {
                save.reset();
                setMode(option);
              }}
              className="size-5 accent-[var(--accent)]"
            />
            {t(option === 'url' ? 'modeLink' : 'modeText')}
          </label>
        ))}
      </fieldset>
      {mode === 'url' ? (
        <div>
          <label htmlFor={`${id}-url`} className="mb-2 block text-sm font-medium">
            {t('url')}
          </label>
          <input id={`${id}-url`} type="url" inputMode="url" value={url} maxLength={MAX_URL} placeholder="https://" onChange={(e) => edit(setUrl)(e.target.value)} aria-describedby={`${id}-url-hint`} className={`${FIELD} h-11`} />
          <p id={`${id}-url-hint`} className="mt-1.5 text-xs text-muted">
            {t('urlHint')}
          </p>
        </div>
      ) : (
        <div>
          <label htmlFor={`${id}-text`} className="mb-2 block text-sm font-medium">
            {t('text')}
          </label>
          <textarea id={`${id}-text`} value={text} maxLength={MAX_TEXT} rows={12} onChange={(e) => edit(setText)(e.target.value)} aria-invalid={angle || undefined} aria-describedby={`${id}-text-hint`} className={`${FIELD} py-2`} />
          <p id={`${id}-text-hint`} className="num mt-1.5 text-xs text-muted">
            {t('textHint', { left: MAX_TEXT - text.length })}
          </p>
          {angle ? <p className="mt-1.5 text-xs text-negative">{t('noHtml')}</p> : null}
        </div>
      )}
      <div className="flex flex-wrap items-center justify-end gap-3">
        {current ? (
          <a href={current} target="_blank" rel="noopener" className="mr-auto inline-flex min-h-11 items-center text-sm font-medium text-accent-ink underline underline-offset-4">
            {t('view')}
          </a>
        ) : null}
        {save.isSuccess ? (
          <span role="status" className="text-sm text-positive">
            {removed ? t('removed') : t('saved')}
          </span>
        ) : null}
        {current ? (
          <Button className="min-h-11" variant="danger" disabled={save.isPending} onClick={() => window.confirm(t('removeConfirm')) && save.mutate({})}>
            {t('remove')}
          </Button>
        ) : null}
        <Button type="submit" className="min-h-11" variant="primary" pending={save.isPending} disabled={!value || angle}>
          {t('save')}
        </Button>
      </div>
    </form>
  );
}
