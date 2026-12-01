'use client';

import { useMutation } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { ArrowRightIcon, ClockIcon, MailIcon, ShieldIcon } from '@/features/public-site/ui/icons';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { CountrySelect } from '@/shared/ui/CountrySelect';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useGuessedCountry } from '@/shared/useGuessedCountry';
import { AuthCentered, AuthPanel, AuthSplit } from './AuthShell';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */

type RegisterRequest = components['schemas']['RegisterCenterRequest'];
type Registered = components['schemas']['RegisteredCenter'];

/**
 * Đăng ký trung tâm (Figma v3): cột ảnh bên trái, form bên phải. Đăng ký xong thì cả màn đổi sang "Kiểm tra email của bạn".
 * C1: không còn ô địa chỉ app và ô ngôn ngữ; api sinh địa chỉ từ tên trung tâm và đặt ngôn ngữ theo quốc gia, nên form chỉ hỏi nước
 * (đoán sẵn theo múi giờ trình duyệt). Figma còn ô số điện thoại và nút gửi lại link sau 48 giây: api chưa có.
 */
export function RegisterCenterForm() {
  const t = useTranslations('auth.register');
  const tShell = useTranslations('auth.shell');
  const errorText = useErrorMessage();
  const [name, setName] = useState('');
  // Nước thanh toán (VN = VNPAY và VND, còn lại = PayPal và USD): người dùng chưa chọn thì dùng nước đoán theo múi giờ.
  const [picked, setPicked] = useState<string | null>(null);
  const guessed = useGuessedCountry();
  const country = picked ?? guessed;

  const register = useMutation({
    mutationFn: (body: RegisterRequest) => api.post<Registered>('/api/public/centers/register', body),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    register.mutate({
      centerName: name,
      ownerFullName: String(form.get('ownerFullName')),
      ownerEmail: String(form.get('ownerEmail')),
      billingCountry: country,
      acceptTerms: form.get('acceptTerms') === 'on',
    });
  }

  if (register.isSuccess) return <CheckEmail email={register.variables.ownerEmail} adminUrl={register.data.adminUrl ?? ''} onRetry={() => register.reset()} />;

  const formError = register.isError ? errorText(register.error) : undefined;

  return (
    <AuthSplit image="/site/auth-register-hd.webp" title={tShell('registerTitle')} points={[tShell('registerP1'), tShell('registerP2'), tShell('registerP3')]}>
      <AuthPanel title={t('title')} subtitle={t('subtitle')} cta="orange" wide>
        <form onSubmit={submit} className="flex flex-col gap-4">
          {formError ? <Notice tone="error">{formError}</Notice> : null}
          <TextField label={t('centerName')} name="centerName" value={name} onChange={(e) => setName(e.target.value)} minLength={2} maxLength={80} required autoFocus />
          <TextField label={t('ownerName')} name="ownerFullName" autoComplete="name" minLength={2} maxLength={120} required />
          <TextField label={t('ownerEmail')} name="ownerEmail" type="email" autoComplete="email" inputMode="email" maxLength={254} required hint={t('ownerEmailHint')} />
          <CountrySelect label={t('country')} name="billingCountry" value={country} onChange={setPicked} required hint={`${country ? `${country === 'VN' ? t('payVn') : t('payOther')} ` : ''}${t('countryHint')} ${t('addressNote')}`} />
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
