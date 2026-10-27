'use client';

import { useMutation } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useState, type FormEvent, type ReactNode } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { SLUG, suggestSlug } from '@/shared/slug';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { AuthPanel } from './AuthShell';

type RegisterRequest = components['schemas']['RegisterCenterRequest'];
type Registered = components['schemas']['RegisteredCenter'];

const SLUG_ERRORS = new Set(['SLUG_TAKEN', 'SLUG_INVALID', 'SLUG_RESERVED']);

/**
 * Đăng ký trung tâm. Màn hình rộng có thêm cột xem trước: địa chỉ app và icon của nó đổi ngay khi gõ tên, nên chủ trung
 * tâm thấy thứ mình sắp có trước khi bấm tạo.
 *
 * @param appDomain tên miền gốc (env APP_DOMAIN của server), để dựng địa chỉ app ngay khi gõ
 * @param footer    dòng dưới form (link sang trang đăng nhập), dựng ở server
 */
export function RegisterCenterForm({ appDomain, footer }: { appDomain: string; footer: ReactNode }) {
  const t = useTranslations('auth.register');
  const locale = useLocale();
  const errorText = useErrorMessage();
  const [name, setName] = useState('');
  const [slug, setSlug] = useState('');
  // Chưa sửa tay thì địa chỉ đi theo tên trung tâm; sửa tay rồi thì giữ nguyên.
  const [slugTouched, setSlugTouched] = useState(false);
  const shownSlug = slugTouched ? slug : suggestSlug(name);
  const address = shownSlug ? `${shownSlug}.${appDomain}` : null;

  const register = useMutation({
    mutationFn: (body: RegisterRequest) => api.post<Registered>('/api/public/centers/register', body),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    register.mutate({
      centerName: name,
      slug: shownSlug,
      ownerFullName: String(form.get('ownerFullName')),
      ownerEmail: String(form.get('ownerEmail')),
      locale: locale === 'en' ? 'en' : 'vi',
      acceptTerms: form.get('acceptTerms') === 'on',
    });
  }

  const slugError = isApiError(register.error) && SLUG_ERRORS.has(register.error.code) ? errorText(register.error) : undefined;
  const formError = register.isError && !slugError ? errorText(register.error) : undefined;

  return (
    // Lưới vừa khít hai cột rồi canh giữa: hai lề ngoài bằng nhau.
    <div className="grid items-start gap-10 lg:grid-cols-[420px_300px] lg:justify-center lg:gap-16">
      <AuthPanel title={t('title')} subtitle={t('subtitle')} footer={footer}>
        {register.isSuccess ? (
          <div className="flex flex-col gap-3" role="status">
            <h2 className="text-lg font-semibold">{t('doneTitle')}</h2>
            <p>{t('doneBody', { name, email: register.variables.ownerEmail })}</p>
            <p className="text-muted">{t('doneAddress', { url: register.data.adminUrl ?? '' })}</p>
          </div>
        ) : (
          <form onSubmit={submit} className="flex flex-col gap-4">
            {formError ? <Notice tone="error">{formError}</Notice> : null}
            <TextField label={t('centerName')} name="centerName" value={name} onChange={(e) => setName(e.target.value)} maxLength={200} required autoFocus />
            <TextField
              label={t('slug')}
              name="slug"
              value={shownSlug}
              onChange={(e) => {
                setSlugTouched(true);
                setSlug(e.target.value.toLowerCase());
              }}
              pattern={SLUG.source}
              maxLength={40}
              minLength={3}
              required
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              hint={address ? t('slugHint', { address }) : t('slugRules')}
              error={slugError}
            />
            <TextField label={t('ownerName')} name="ownerFullName" autoComplete="name" maxLength={120} required />
            <TextField
              label={t('ownerEmail')}
              name="ownerEmail"
              type="email"
              autoComplete="email"
              inputMode="email"
              maxLength={254}
              required
              hint={t('ownerEmailHint')}
            />
            <label className="flex min-h-11 items-start gap-3 text-sm">
              <input type="checkbox" name="acceptTerms" required className="mt-0.5 size-5 shrink-0 accent-[var(--primary)]" />
              <span>{t('terms')}</span>
            </label>
            <Button type="submit" variant="primary" pending={register.isPending} className="mt-2 w-full">
              {t('submit')}
            </Button>
          </form>
        )}
      </AuthPanel>
      <AppPreview name={name.trim()} address={address} appDomain={appDomain} />
    </div>
  );
}

/**
 * Thứ trung tâm sắp có: một app ở địa chỉ riêng, icon của nó trên màn hình chính. Vẽ bằng code từ chính dữ liệu đang gõ
 * (chưa có logo thì icon là chữ cái đầu trên màu Moov, đúng như app hiện ra trước khi trung tâm tải logo lên).
 */
function AppPreview({ name, address, appDomain }: { name: string; address: string | null; appDomain: string }) {
  const t = useTranslations('auth.register.preview');
  const shownName = name || t('placeholderName');
  const label = shownName.length > 12 ? `${shownName.slice(0, 11)}…` : shownName;

  return (
    <figure className="sticky top-8 hidden lg:block" aria-label={t('label')}>
      <div className="mx-auto w-[300px] rounded-[36px] border border-border bg-surface p-3">
        <div className="rounded-[26px] bg-raised px-5 pt-4 pb-16">
          <p className="mx-auto w-fit max-w-full truncate rounded-full bg-surface px-3 py-1.5 text-center text-xs text-muted">
            {address ?? `…${appDomain}`}
          </p>
          <div className="mx-auto mt-12 flex w-[88px] flex-col items-center gap-2">
            <span aria-hidden="true" className="flex size-[64px] items-center justify-center rounded-[16px] bg-accent text-2xl font-semibold text-white">
              {shownName.charAt(0).toUpperCase()}
            </span>
            <span className="w-full truncate text-center text-xs">{label}</span>
          </div>
        </div>
      </div>
      <figcaption className="mx-auto mt-5 max-w-[300px] text-sm text-muted">{t('caption')}</figcaption>
    </figure>
  );
}
