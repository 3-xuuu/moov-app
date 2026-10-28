'use client';

import { useMutation } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useEffect, useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type OtpSent = components['schemas']['OtpSent'];
type Session = components['schemas']['Session'];

/**
 * Đăng nhập bằng SĐT hoặc email và mã 6 số (plan mục 4.5), không mật khẩu. Hai bước trên cùng một chỗ: nhập SĐT/email, rồi
 * nhập mã. Gửi lại mã chỉ bấm được sau thời gian chờ api trả về (60 giây).
 */
export function StudentLogin({ onLoggedIn }: { onLoggedIn: (session: Session) => void }) {
  const t = useTranslations('student.login');
  const locale = useLocale();
  const errorText = useErrorMessage();
  const [identifier, setIdentifier] = useState('');
  const [sent, setSent] = useState(false);
  const [secondsLeft, setSecondsLeft] = useState(0);

  const request = useMutation({
    mutationFn: () => api.post<OtpSent>('/api/student/auth/otp', { identifier: identifier.trim(), locale }),
    onSuccess: (result) => {
      setSent(true);
      setSecondsLeft(result.resendAfterSeconds ?? 60);
    },
  });
  const verify = useMutation({
    mutationFn: (code: string) => api.post<Session>('/api/student/auth/otp/verify', { identifier: identifier.trim(), code, locale }),
    onSuccess: onLoggedIn,
  });

  // Đếm ngược để mở lại nút gửi mã. Chỉ chạy khi còn thời gian chờ.
  useEffect(() => {
    if (secondsLeft <= 0) return;
    const timer = setTimeout(() => setSecondsLeft((s) => s - 1), 1000);
    return () => clearTimeout(timer);
  }, [secondsLeft]);

  function submitIdentifier(event: FormEvent) {
    event.preventDefault();
    request.mutate();
  }

  function submitCode(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    verify.mutate(String(new FormData(event.currentTarget).get('code')).trim());
  }

  if (!sent) {
    return (
      <form onSubmit={submitIdentifier} className="flex flex-col gap-4">
        <h2 className="text-lg font-semibold">{t('title')}</h2>
        {request.isError ? <Notice tone="error">{errorText(request.error)}</Notice> : null}
        <TextField
          label={t('identifier')}
          name="identifier"
          autoComplete="username"
          inputMode="email"
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          maxLength={254}
          required
          value={identifier}
          onChange={(e) => setIdentifier(e.target.value)}
          hint={t('identifierHint')}
        />
        <Button type="submit" variant="primary" className="h-11" pending={request.isPending}>
          {t('send')}
        </Button>
      </form>
    );
  }

  return (
    <form onSubmit={submitCode} className="flex flex-col gap-4">
      <h2 className="text-lg font-semibold">{t('codeTitle')}</h2>
      <p className="text-sm text-muted">{t('codeSent', { to: identifier.trim() })}</p>
      {verify.isError ? <Notice tone="error">{errorText(verify.error)}</Notice> : null}
      {request.isError ? <Notice tone="error">{errorText(request.error)}</Notice> : null}
      <TextField
        label={t('code')}
        name="code"
        inputMode="numeric"
        autoComplete="one-time-code"
        pattern="[0-9]{6}"
        maxLength={6}
        required
        // Vào ô mã là gõ được ngay: màn hình đổi từ bước một sang bước hai sau khi bấm nút.
        autoFocus
        className="[&_input]:text-center [&_input]:text-2xl [&_input]:tracking-[0.4em]"
      />
      <Button type="submit" variant="primary" className="h-11" pending={verify.isPending}>
        {t('verify')}
      </Button>
      <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
        <Button variant="ghost" className="h-11" disabled={secondsLeft > 0} pending={request.isPending} onClick={() => request.mutate()}>
          {secondsLeft > 0 ? t('resendIn', { seconds: secondsLeft }) : t('resend')}
        </Button>
        <Button variant="ghost" className="h-11" onClick={() => { setSent(false); verify.reset(); }}>
          {t('change')}
        </Button>
      </div>
    </form>
  );
}
