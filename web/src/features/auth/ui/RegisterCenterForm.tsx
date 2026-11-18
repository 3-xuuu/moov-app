'use client';

import { useMutation } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { ArrowRightIcon, ClockIcon, MailIcon, ShieldIcon } from '@/features/public-site/ui/icons';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { SLUG_PATTERN, suggestSlug } from '@/shared/slug';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { AuthCentered, AuthPanel, AuthSplit } from './AuthShell';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */

type RegisterRequest = components['schemas']['RegisterCenterRequest'];
type Registered = components['schemas']['RegisteredCenter'];

const SLUG_ERRORS = new Set(['SLUG_TAKEN', 'SLUG_INVALID', 'SLUG_RESERVED']);

/**
 * Đăng ký trung tâm (Figma v3): cột ảnh bên trái, form bên phải, địa chỉ app là ô có đuôi tên miền. Đăng ký xong thì cả
 * màn đổi sang "Kiểm tra email của bạn". Figma còn ô số điện thoại, báo "địa chỉ còn trống" ngay khi gõ và nút gửi lại
 * link sau 48 giây: api chưa có (đăng ký không nhận số điện thoại, không có endpoint kiểm tra slug, đăng ký lại mới gửi
 * lại thư), nên form chưa có các phần đó.
 *
 * @param appDomain tên miền gốc (env APP_DOMAIN của server), để dựng địa chỉ app ngay khi gõ
 */
export function RegisterCenterForm({ appDomain }: { appDomain: string }) {
  const t = useTranslations('auth.register');
  const tShell = useTranslations('auth.shell');
  const uiLocale = useLocale();
  const errorText = useErrorMessage();
  const [name, setName] = useState('');
  const [slug, setSlug] = useState('');
  // Chưa sửa tay thì địa chỉ đi theo tên trung tâm; sửa tay rồi thì giữ nguyên.
  const [slugTouched, setSlugTouched] = useState(false);
  // Ngôn ngữ app học sinh của trung tâm; mặc định theo ngôn ngữ đang xem trang.
  const [locale, setLocale] = useState<'vi' | 'en'>(uiLocale === 'en' ? 'en' : 'vi');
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
      locale,
      acceptTerms: form.get('acceptTerms') === 'on',
    });
  }

  if (register.isSuccess) return <CheckEmail email={register.variables.ownerEmail} adminUrl={register.data.adminUrl ?? ''} onRetry={() => register.reset()} />;

  const slugError = isApiError(register.error) && SLUG_ERRORS.has(register.error.code) ? errorText(register.error) : undefined;
  const formError = register.isError && !slugError ? errorText(register.error) : undefined;

  return (
    <AuthSplit image="/site/auth-register-hd.webp" title={tShell('registerTitle')} points={[tShell('registerP1'), tShell('registerP2'), tShell('registerP3')]}>
      <AuthPanel title={t('title')} subtitle={t('subtitle')} cta="orange" wide>
        <form onSubmit={submit} className="flex flex-col gap-4">
          {formError ? <Notice tone="error">{formError}</Notice> : null}
          <TextField label={t('centerName')} name="centerName" value={name} onChange={(e) => setName(e.target.value)} minLength={2} maxLength={80} required autoFocus />
          <div>
            <label htmlFor="register-slug" className="mb-2 block text-sm font-medium">
              {t('slug')}
            </label>
            <div className="flex items-stretch overflow-hidden rounded-[var(--radius-control)] border border-control bg-surface focus-within:border-site-navy focus-within:ring-2 focus-within:ring-accent-track has-[input[aria-invalid=true]]:border-negative">
              <input
                id="register-slug"
                name="slug"
                value={shownSlug}
                onChange={(e) => {
                  setSlugTouched(true);
                  setSlug(e.target.value.toLowerCase());
                }}
                pattern={SLUG_PATTERN}
                maxLength={40}
                minLength={3}
                required
                autoCapitalize="none"
                autoCorrect="off"
                spellCheck={false}
                aria-invalid={slugError ? true : undefined}
                aria-describedby="register-slug-hint"
                className="min-w-0 flex-1 bg-transparent px-3 text-base font-semibold outline-none"
              />
              <span className="flex items-center bg-site-paper-2 px-3 font-mono text-sm text-site-muted">.{appDomain}</span>
            </div>
            <p id="register-slug-hint" className={`mt-1.5 text-xs ${slugError ? 'text-negative' : 'text-muted'}`}>
              {slugError ?? (address ? t('slugHint', { address }) : t('slugRules'))}
            </p>
          </div>
          <TextField label={t('ownerName')} name="ownerFullName" autoComplete="name" minLength={2} maxLength={120} required />
          <TextField label={t('ownerEmail')} name="ownerEmail" type="email" autoComplete="email" inputMode="email" maxLength={254} required hint={t('ownerEmailHint')} />
          <fieldset>
            <legend className="mb-2 text-sm font-medium">{t('locale')}</legend>
            <div role="radiogroup" className="inline-flex overflow-hidden rounded-[var(--radius-control)] border border-control">
              {(['vi', 'en'] as const).map((value) => (
                <button
                  key={value}
                  type="button"
                  role="radio"
                  aria-checked={locale === value}
                  onClick={() => setLocale(value)}
                  className={`h-11 px-5 text-sm font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-site-navy ${locale === value ? 'bg-site-night text-white' : 'bg-white text-site-text-2 hover:bg-site-paper-2'}`}
                >
                  {t(`locale_${value}`)}
                </button>
              ))}
            </div>
          </fieldset>
          <label className="flex min-h-11 items-start gap-3 text-sm">
            <input type="checkbox" name="acceptTerms" required className="mt-0.5 size-5 shrink-0 accent-[var(--site-night)]" />
            <span>
              {t('termsBefore')}{' '}
              <Link href="/terms?from=educators" target="_blank" className="font-semibold text-site-navy hover:underline">
                {t('termsLink')}
              </Link>{' '}
              {t('termsAnd')}{' '}
              <Link href="/privacy?from=educators" target="_blank" className="font-semibold text-site-navy hover:underline">
                {t('privacyLink')}
              </Link>{' '}
              {t('termsAfter')}
            </span>
          </label>
          <Button type="submit" variant="primary" pending={register.isPending} className="mt-1 w-full">
            {t('submit')}
            <ArrowRightIcon size={18} stroke={2.4} />
          </Button>
          <p className="text-center text-sm text-site-muted">
            {tShell('haveAccount')}{' '}
            <Link href="/login" className="font-semibold text-site-navy hover:underline">
              {t('signIn')}
            </Link>
          </p>
        </form>
      </AuthPanel>
    </AuthSplit>
  );
}

/** "Kiểm tra email của bạn": hiện sau khi đăng ký. Cùng màn dù email đã có tài khoản hay chưa (không lộ email nào có tài khoản). */
function CheckEmail({ email, adminUrl, onRetry }: { email: string; adminUrl: string; onRetry: () => void }) {
  const t = useTranslations('auth.register.done');
  const rows = [
    { icon: <ClockIcon size={18} />, text: t('rowExpiry') },
    { icon: <MailIcon size={18} />, text: t('rowSpam') },
    { icon: <ShieldIcon size={18} />, text: t('rowReady', { url: adminUrl }) },
  ];
  return (
    <AuthCentered>
      <div role="status" className="w-full max-w-[520px] rounded-3xl border border-site-line bg-white p-6 text-center shadow-[0_1px_2px_rgba(15,23,42,0.04),0_16px_40px_rgba(15,23,42,0.06)] sm:p-9">
        <img src="/site/mascot-sent.webp" alt="" width={473} height={480} className="mx-auto h-[150px] w-auto" />
        <h1 className="mt-3 font-display text-[30px] leading-[1.15] font-extrabold tracking-[-0.01em]">{t('title')}</h1>
        <p className="mt-2 text-[15px] leading-[1.55] text-site-muted">{t('lead')}</p>
        <p className="font-semibold break-all text-site-text">{email}</p>
        <ul className="mt-6 flex flex-col gap-3 text-left text-sm leading-[1.5] text-site-text-2">
          {rows.map((row) => (
            <li key={row.text} className="flex items-start gap-3">
              <span className="mt-0.5 shrink-0 text-site-muted">{row.icon}</span>
              <span className="break-words">{row.text}</span>
            </li>
          ))}
        </ul>
        <a href={`mailto:${email}`} className="mt-7 inline-flex h-12 w-full items-center justify-center gap-2 rounded-[10px] bg-site-night font-display text-[15px] font-extrabold text-white transition-colors hover:bg-black focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy">
          <MailIcon size={18} />
          {t('openMail')}
        </a>
        <p className="mt-5 text-sm text-site-muted">
          {t('wrongEmail')}{' '}
          <button type="button" onClick={onRetry} className="font-semibold text-site-navy hover:underline">
            {t('registerAgain')}
          </button>
        </p>
      </div>
    </AuthCentered>
  );
}
