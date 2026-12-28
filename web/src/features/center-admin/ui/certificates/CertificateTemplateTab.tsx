'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useState } from 'react';
import { api, apiBytes } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useImageLimit } from '@/shared/api/useImageLimit';
import { contrast, WHITE } from '@/shared/brand';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { Switch } from '@/shared/ui/Switch';
import { TextField } from '@/shared/ui/TextField';
import { LanguageOptions, useUiLocale } from '@/shared/ui/languageChoice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type View = components['schemas']['CertificateTemplateView'];
type Form = components['schemas']['CertificateTemplateRequest'];
const KEY = ['admin', 'certificates', 'template'] as const;
const PATH = '/api/admin/certificates/template';
/** Màu mặc định của PDF (`CertificatePdf`), chỉ để ô chọn màu hiện đúng khi chưa đặt. */
const DEFAULT_COLORS = { primaryColor: '#12214d', accentColor: '#fa991a' } as const;
const CARD = 'flex flex-col gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4';

/** Mẫu chứng chỉ của trung tâm (một mẫu chung, bố cục cố định): chữ, màu, logo, điểm, người ký, chữ ký, con dấu. Xem thử PDF trước khi lưu. */
export function CertificateTemplateTab() {
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const view = useQuery({ queryKey: KEY, queryFn: () => api.get<View>(PATH), staleTime: 0 });
  if (view.isPending) return <p className="mt-5 text-sm text-muted">{tCommon('loading')}</p>;
  if (view.isError) {
    return (
      <div className="mt-5 flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(view.error)}</Notice>
        <Button onClick={() => view.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  return <Editor view={view.data} />;
}

function Editor({ view }: { view: View }) {
  const t = useTranslations('centerAdmin.certificates.template');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  // Chỉ nạp một lần: tải ảnh lên làm truy vấn đổi, không được xoá chữ đang gõ.
  const [form, setForm] = useState<Form>(() => ({
    titleEn: view.titleEn ?? '',
    titleVi: view.titleVi ?? '',
    statementEn: view.statementEn ?? '',
    statementVi: view.statementVi ?? '',
    primaryColor: view.primaryColor ?? '',
    accentColor: view.accentColor ?? '',
    showLogo: view.showLogo ?? false,
    showScore: view.showScore ?? true,
    signerName: view.signerName ?? '',
    signerTitle: view.signerTitle ?? '',
  }));
  const set = <K extends keyof Form>(key: K, value: Form[K]) => {
    save.reset();
    setForm((current) => ({ ...current, [key]: value }));
  };
  const save = useMutation({
    mutationFn: () => api.put<View>(PATH, form),
    onSuccess: (data) => queryClient.setQueryData(KEY, data),
  });
  // PDF xem thử có đủ sáu ngôn ngữ (B29), chọn sẵn ngôn ngữ đang dùng.
  const [previewLang, setPreviewLang] = useState<string>(useUiLocale());
  const previewId = useId();
  const preview = useMutation({
    mutationFn: (lang: string) => apiBytes(`${PATH}/preview?lang=${lang}`, { method: 'POST', json: form }),
    onSuccess: ({ data }, lang) => {
      const url = URL.createObjectURL(new Blob([data], { type: 'application/pdf' }));
      const link = document.createElement('a');
      link.href = url;
      link.download = `certificate-preview-${lang}.pdf`;
      link.click();
      URL.revokeObjectURL(url);
    },
  });

  const text = (key: 'titleEn' | 'titleVi' | 'statementEn' | 'statementVi' | 'signerName' | 'signerTitle', maxLength: number) => (
    <TextField label={t(key)} value={form[key] ?? ''} maxLength={maxLength} onChange={(e) => set(key, e.target.value)} />
  );

  return (
    <form
      className="mt-5 flex max-w-[720px] flex-col gap-4"
      role="tabpanel"
      onSubmit={(event) => {
        event.preventDefault();
        save.mutate();
      }}
    >
      <p className="text-sm text-muted">{t('note')}</p>

      <section className={CARD}>
        <h2 className="text-base font-semibold">{t('texts')}</h2>
        <p className="text-xs text-muted">{t('blankDefault')}</p>
        {text('titleEn', 60)}
        {text('titleVi', 60)}
        {text('statementEn', 120)}
        {text('statementVi', 120)}
      </section>

      <section className={CARD}>
        <h2 className="text-base font-semibold">{t('colors')}</h2>
        {(['primaryColor', 'accentColor'] as const).map((key) => (
          <ColorField key={key} label={t(key)} value={form[key] ?? ''} fallback={DEFAULT_COLORS[key]} onChange={(value) => set(key, value)} />
        ))}
      </section>

      <section className={CARD}>
        <h2 className="text-base font-semibold">{t('show')}</h2>
        <Switch label={t('showLogo')} hint={view.hasLogo ? undefined : t('noLogo')} checked={form.showLogo ?? false} onChange={(value) => set('showLogo', value)} />
        <Switch label={t('showScore')} checked={form.showScore ?? true} onChange={(value) => set('showScore', value)} />
      </section>

      <section className={CARD}>
        <h2 className="text-base font-semibold">{t('signer')}</h2>
        {text('signerName', 80)}
        {text('signerTitle', 80)}
        <ImageSlot slot="signature" uploaded={view.hasSignature ?? false} />
        <ImageSlot slot="stamp" uploaded={view.hasStamp ?? false} />
      </section>

      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      {preview.isError ? <Notice tone="error">{errorText(preview.error)}</Notice> : null}
      {save.isSuccess ? <Notice tone="success">{t('saved')}</Notice> : null}
      <div className="flex flex-wrap items-end gap-2">
        <Button type="submit" variant="primary" pending={save.isPending}>{t('save')}</Button>
        <div>
          <label htmlFor={previewId} className="mb-1 block text-xs font-medium text-muted">{t('previewLanguage')}</label>
          <select id={previewId} value={previewLang} onChange={(e) => setPreviewLang(e.target.value)} className="block h-11 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track lg:h-10">
            <LanguageOptions />
          </select>
        </div>
        <Button pending={preview.isPending} onClick={() => preview.mutate(previewLang)}>{t('previewPdf')}</Button>
      </div>
    </form>
  );
}

function ColorField({ label, value, fallback, onChange }: { label: string; value: string; fallback: string; onChange: (value: string) => void }) {
  const t = useTranslations('centerAdmin.certificates.template');
  const id = useId();
  // Chữ trên chứng chỉ in nền trắng: dưới 3:1 là khó đọc kể cả ở cỡ lớn.
  const pale = value !== '' && contrast(value, WHITE) < 3;
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">{label}</label>
      <div className="flex flex-wrap items-center gap-3">
        <input id={id} type="color" value={value || fallback} onChange={(e) => onChange(e.target.value)} className="h-11 w-16 cursor-pointer rounded-[var(--radius-control)] border border-control bg-surface p-1" />
        {value ? <Button variant="ghost" onClick={() => onChange('')}>{t('defaultColor')}</Button> : null}
      </div>
      {pale ? <p className="mt-1.5 text-xs text-negative">{t('lightColor')}</p> : null}
    </div>
  );
}

/** Ảnh lưu ở kho riêng tư và được tải lên ngay khi chọn; muốn xem thì bấm "Xem thử PDF". */
function ImageSlot({ slot, uploaded }: { slot: 'signature' | 'stamp'; uploaded: boolean }) {
  const t = useTranslations('centerAdmin.certificates.template');
  const limit = useImageLimit('certificate');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const id = useId();
  const change = useMutation({
    mutationFn: (file: File | null) => {
      if (!file) return api.del<View>(`${PATH}/images/${slot}`);
      const body = new FormData();
      body.append('file', file);
      return api.putForm<View>(`${PATH}/images/${slot}`, body);
    },
    onSuccess: (data) => queryClient.setQueryData(KEY, data),
  });
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">{t(slot)}</label>
      <div className="flex flex-wrap items-center gap-3">
        <input
          id={id}
          type="file"
          accept="image/png,image/jpeg"
          disabled={change.isPending}
          onChange={(e) => {
            const file = e.target.files?.[0];
            e.target.value = '';
            if (file) change.mutate(file);
          }}
          className="max-w-full text-sm file:mr-3 file:h-10 file:cursor-pointer file:rounded-[var(--radius-control)] file:border file:border-control file:bg-surface file:px-3 file:text-sm file:font-medium"
        />
        <span className="text-sm text-muted">{uploaded ? t('uploaded') : t('missing')}</span>
        {uploaded ? <Button variant="ghost" pending={change.isPending} onClick={() => change.mutate(null)}>{t('remove')}</Button> : null}
      </div>
      <p className="mt-1.5 text-xs text-muted">{t('imageHint', { size: limit.size })}</p>
      {change.isError ? <Notice tone="error">{errorText(change.error)}</Notice> : null}
    </div>
  );
}
