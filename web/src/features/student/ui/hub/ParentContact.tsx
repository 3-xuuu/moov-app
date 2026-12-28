'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useState } from 'react';
import { defaultLocale, isLocale, LANGUAGES, type Locale } from '@/i18n/config';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { LanguageOptions, useUiLocale } from '@/shared/ui/languageChoice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BTN_ORANGE, CARD, H2, KID_INPUT } from './styles';

type Contact = components['schemas']['ParentContactView'];
const KEY = ['student', 'parent', 'contact'] as const;

/**
 * Email riêng của phụ huynh cho Parent Pulse (Nhóm 11, K7a): thư theo sự kiện (xong chặng, thi thử, thi chứng chỉ), theo ngôn ngữ chọn ở đây. Phụ huynh tự nhập và đồng ý rõ ràng (ô chưa tick sẵn);
 * lưu là đồng ý nhận thư, "Ngừng nhận" là rút đồng ý. Email chỉ hiện dạng che.
 */
export function ParentContact() {
  const t = useTranslations('student.parent.contact');
  const uiLocale = useUiLocale();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const id = useId();
  const contact = useQuery({ queryKey: KEY, queryFn: () => api.get<Contact>('/api/student/parent/contact'), retry: false });
  const [email, setEmail] = useState('');
  const [locale, setLocale] = useState(uiLocale);
  const [agree, setAgree] = useState(false);
  const [editing, setEditing] = useState(false);
  const save = useMutation({
    mutationFn: () => api.put<Contact>('/api/student/parent/contact', { email: email.trim(), locale }),
    onSuccess: () => {
      setEditing(false);
      setEmail('');
      setAgree(false);
      void queryClient.invalidateQueries({ queryKey: KEY });
    },
  });
  const remove = useMutation({
    mutationFn: () => api.del('/api/student/parent/contact'),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: KEY }),
  });
  const configured = contact.data?.configured === true;
  const showForm = !configured || editing;

  return (
    <section aria-labelledby={`${id}-title`} className={`flex flex-col gap-3 p-5 ${CARD}`}>
      <div>
        <h2 id={`${id}-title`} className={H2}>{t('title')}</h2>
        <p className="mt-1 text-[15px] text-site-text-2">{t('lead')}</p>
      </div>
      {contact.isError ? <Notice tone="error">{errorText(contact.error)}</Notice> : null}
      {configured && !editing ? (
        <div className="flex flex-col gap-2">
          <p className="text-[15px] text-site-ink">{t('sendingTo', { email: contact.data?.maskedEmail ?? '', language: LANGUAGES[isLocale(contact.data?.locale) ? contact.data.locale : defaultLocale].name })}</p>
          <div className="flex flex-wrap gap-2">
            <button type="button" onClick={() => setEditing(true)} className="h-11 rounded-xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink">{t('change')}</button>
            <button type="button" disabled={remove.isPending} onClick={() => remove.mutate()} className="h-11 rounded-xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink">{t('stop')}</button>
          </div>
          {remove.isError ? <Notice tone="error">{errorText(remove.error)}</Notice> : null}
        </div>
      ) : null}
      {showForm && contact.isSuccess ? (
        <form
          className="flex flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            if (agree && email.trim()) save.mutate();
          }}
        >
          <label htmlFor={`${id}-email`} className="text-sm font-semibold text-site-ink">{t('emailLabel')}</label>
          <input id={`${id}-email`} type="email" inputMode="email" autoComplete="off" value={email} onChange={(e) => setEmail(e.target.value)} maxLength={254} className={KID_INPUT} />
          <label htmlFor={`${id}-locale`} className="text-sm font-semibold text-site-ink">{t('languageLabel')}</label>
          <select id={`${id}-locale`} value={locale} onChange={(e) => setLocale(e.target.value as Locale)} className={KID_INPUT}>
            <LanguageOptions />
          </select>
          <label className="flex cursor-pointer items-start gap-3 text-[15px]">
            <input type="checkbox" checked={agree} onChange={(e) => setAgree(e.target.checked)} className="mt-1 size-6 flex-none accent-site-navy" />
            <span>{t('consent')}</span>
          </label>
          {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
          <div className="flex flex-wrap gap-2">
            <button type="submit" disabled={!agree || !email.trim() || save.isPending} aria-busy={save.isPending || undefined} className={`${BTN_ORANGE} h-12 text-base disabled:opacity-60`}>{t('save')}</button>
            {editing ? <button type="button" onClick={() => setEditing(false)} className="h-12 rounded-xl border-2 border-site-lift bg-white px-4 font-display text-[15px] font-bold text-site-ink">{t('cancel')}</button> : null}
          </div>
        </form>
      ) : null}
    </section>
  );
}
