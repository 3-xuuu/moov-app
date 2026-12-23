'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useId, useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { countryName } from '@/shared/countries';
import { platformUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { Button } from '@/shared/ui/Button';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { Notice } from '@/shared/ui/Notice';
import { SettingsRow } from '@/shared/ui/SettingsRow';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from './AdminContext';
import { DIRECTORY_KEY } from './directoryKey';

type Settings = components['schemas']['DirectorySettings'];

// Cùng giới hạn với api (DirectoryController): kiểm tra trước để người dùng thấy lỗi ngay tại ô.
const MAX_DESCRIPTION = 500;
const MAX_SUBJECT_LENGTH = 40;
const HAS_ANGLE = /[<>]/;

/** Danh bạ công khai (chỉ chủ trung tâm). Câu hỏi của màn hình: phụ huynh có tìm thấy trung tâm mình trên trang Moov không. */
export function DirectoryScreen() {
  const t = useTranslations('centerAdmin.directory');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const settings = useQuery({ queryKey: DIRECTORY_KEY, queryFn: () => api.get<Settings>('/api/admin/directory') });

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[640px] text-sm text-muted">{t('subtitle')}</p>
      <div className="mt-8 max-w-[1040px]">
        {settings.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : settings.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(settings.error)}</Notice>
            <Button onClick={() => settings.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (
          <DirectoryForm saved={settings.data} />
        )}
      </div>
    </>
  );
}

function parseSubjects(text: string): string[] {
  return text
    .split(',')
    .map((subject) => subject.trim())
    .filter(Boolean);
}

/** Các ô đang sửa là state nháp, lấy giá trị đã lưu một lần lúc mở (như BrandingScreen). */
function DirectoryForm({ saved }: { saved: Settings }) {
  const t = useTranslations('centerAdmin.directory');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const session = useAdminSession();
  const origin = useOrigin();
  const descriptionId = useId();
  const country = countryName(saved.country ?? '', useLocale());
  const [listed, setListed] = useState(saved.listed ?? false);
  const [description, setDescription] = useState(saved.description ?? '');
  const [subjectsText, setSubjectsText] = useState((saved.subjects ?? []).join(', '));

  // Số môn tối đa là setting của Moov (directory.max_subjects), api gửi kèm cấu hình.
  const maxSubjects = saved.maxSubjects ?? 6;
  const subjects = parseSubjects(subjectsText);
  const angle = HAS_ANGLE.test(description) || HAS_ANGLE.test(subjectsText);
  const subjectsInvalid = subjects.length > maxSubjects || subjects.some((subject) => subject.length > MAX_SUBJECT_LENGTH);
  const incomplete = listed && description.trim() === '';
  const invalid = angle || subjectsInvalid || incomplete;

  const save = useMutation({
    mutationFn: () => api.put<Settings>('/api/admin/directory', { listed, description: description.trim() || null, subjects }),
    onSuccess: (data) => queryClient.setQueryData(DIRECTORY_KEY, data),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!invalid) save.mutate();
  }

  return (
    <div className="flex flex-col gap-8">
      <SettingsRow title={t('section')} hint={t('sectionHint')}>
        <form onSubmit={submit} className="flex flex-col gap-5">
          {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
          {saved.blocked ? <Notice tone="error">{t('blocked')}</Notice> : null}
          <label className="flex min-h-11 cursor-pointer items-center gap-3 rounded-[var(--radius-control)] bg-raised px-3 py-2">
            <input type="checkbox" checked={listed} onChange={(e) => setListed(e.target.checked)} className="size-5 accent-[var(--accent)]" />
            <span className="text-sm font-medium">{t('listed')}</span>
            <span className={`ml-auto rounded-full px-2.5 py-1 text-xs font-medium ${listed ? 'bg-pill-positive-bg text-pill-positive-ink' : 'bg-pill-neutral-bg text-pill-neutral-ink'}`}>
              {listed ? t('listedOn') : t('listedOff')}
            </span>
          </label>
          <div>
            <label htmlFor={descriptionId} className="mb-2 block text-sm font-medium">
              {t('description')}
            </label>
            <textarea
              id={descriptionId}
              name="description"
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              maxLength={MAX_DESCRIPTION}
              rows={4}
              aria-describedby={`${descriptionId}-hint`}
              className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none transition-colors placeholder:text-muted focus:border-accent"
            />
            <p id={`${descriptionId}-hint`} className="num mt-1.5 text-xs text-muted">
              {t('descriptionHint', { left: MAX_DESCRIPTION - description.length })}
            </p>
          </div>
          <div>
            <p className="mb-1 text-sm font-medium">{t('country')}</p>
            <p className="text-base">{country}</p>
            <p className="mt-1.5 text-xs text-muted">
              {t.rich('countryHint', {
                link: (chunks) => (
                  <Link href="/admin/branding" className="font-medium text-accent-ink underline underline-offset-4">
                    {chunks}
                  </Link>
                ),
              })}
            </p>
          </div>
          <TextField
            label={t('subjects')}
            name="subjects"
            value={subjectsText}
            onChange={(e) => setSubjectsText(e.target.value)}
            hint={subjectsInvalid ? undefined : t('subjectsHint', { max: maxSubjects })}
            error={subjectsInvalid ? t('tooManySubjects', { max: maxSubjects }) : undefined}
          />
          {angle ? <Notice tone="error">{t('noHtml')}</Notice> : incomplete ? <Notice tone="info">{t('needed')}</Notice> : null}
          <div className="flex items-center justify-end gap-3">
            {save.isSuccess ? (
              <span role="status" className="text-sm text-positive">
                {t('saved')}
              </span>
            ) : null}
            <Button type="submit" variant="primary" pending={save.isPending} disabled={invalid}>
              {t('save')}
            </Button>
          </div>
        </form>
      </SettingsRow>
      <div className="border-t border-border" />
      <SettingsRow title={t('preview')} hint={t('previewHint')}>
        <div className="flex max-w-[400px] flex-col gap-3 rounded-[var(--radius-card)] bg-raised p-5">
          <div className="flex items-center gap-3">
            <CenterAvatar name={session.name} logoUrl={session.logoUrl} size={48} />
            <div className="min-w-0">
              <p className="text-base font-semibold break-words">{session.name}</p>
              <p className="text-sm text-muted">{country}</p>
            </div>
          </div>
          <p className="text-sm break-words text-ink">{description.trim() || t('previewDescription')}</p>
          {subjects.length > 0 ? (
            <ul className="flex flex-wrap gap-1.5">
              {subjects.slice(0, maxSubjects).map((subject, index) => (
                // Nháp có thể trùng tên môn, nên khoá kèm vị trí.
                <li key={`${index}-${subject}`} className="rounded-full bg-surface px-2.5 py-1 text-xs font-medium">
                  {subject}
                </li>
              ))}
            </ul>
          ) : null}
        </div>
        {origin && saved.listed && !saved.blocked ? (
          <a href={platformUrl(origin, '/parents')} className="mt-4 inline-block text-sm font-medium text-accent-ink underline underline-offset-4">
            {t('viewPublic')}
          </a>
        ) : null}
      </SettingsRow>
    </div>
  );
}
