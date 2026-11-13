'use client';

import { useMutation } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useEffect, useId, useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { SegmentedCode } from './auth/SegmentedCode';
import { BTN_ORANGE, FOCUS } from './hub/styles';

type OtpSent = components['schemas']['OtpSent'];
type Session = components['schemas']['Session'];

/** Ô nhập lớn của các màn cửa vào (V3-02): cao 56px, chữ 18px (iOS không tự zoom khi chữ ≥ 16px). */
export const KID_INPUT =
  'h-14 w-full rounded-2xl border-2 border-site-lift bg-site-paper-2 px-4 text-lg text-site-ink placeholder:text-site-muted focus:border-site-cyan focus:bg-white focus:outline-none';

/**
 * Đăng nhập bằng SĐT hoặc email và mã 6 số (plan mục 4.5; Figma V3-02, V3-03), không mật khẩu. Hai bước trên cùng một
 * chỗ: nhập SĐT/email, rồi nhập mã. Gửi lại mã chỉ bấm được sau thời gian chờ api trả về (60 giây). Một ô cho cả SĐT và
 * email (api nhận cả hai) thay cho hai thẻ chọn của Figma: bớt một bước cho phụ huynh.
 */
export function StudentLogin({ onLoggedIn }: { onLoggedIn: (session: Session) => void }) {
  const t = useTranslations('student.login');
  const locale = useLocale();
  const errorText = useErrorMessage();
  const fieldId = useId();
  const [identifier, setIdentifier] = useState('');
  const [code, setCode] = useState('');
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
    mutationFn: () => api.post<Session>('/api/student/auth/otp/verify', { identifier: identifier.trim(), code, locale }),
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

  function submitCode(event: FormEvent) {
    event.preventDefault();
    verify.mutate();
  }

  if (!sent) {
    return (
      <form onSubmit={submitIdentifier} className="flex flex-col gap-4">
        <div>
          <h1 className="font-display text-[28px] leading-tight font-bold">{t('title')}</h1>
          <p className="mt-1 text-base text-site-text-2">{t('lead')}</p>
        </div>
        {request.isError ? <Notice tone="error">{errorText(request.error)}</Notice> : null}
        <div>
          <label htmlFor={fieldId} className="mb-2 block font-display text-[15px] font-semibold text-site-text-2">
            {t('identifier')}
          </label>
          <input
            id={fieldId}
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
            aria-describedby={`${fieldId}-hint`}
            placeholder="0912 345 678"
            className={KID_INPUT}
          />
          <p id={`${fieldId}-hint`} className="mt-2 text-sm text-site-muted">
            {t('identifierHint')}
          </p>
        </div>
        <button type="submit" disabled={request.isPending} aria-busy={request.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t('send')}
        </button>
        <p className="text-center text-sm text-site-muted">{t('footnote')}</p>
      </form>
    );
  }

  return (
    <form onSubmit={submitCode} className="flex flex-col gap-4">
      <div className="text-center">
        <h1 className="font-display text-[28px] leading-tight font-bold">{t('codeTitle')}</h1>
        <p className="num mt-1 text-base text-site-text-2">{t('codeSent', { to: identifier.trim() })}</p>
      </div>
      {verify.isError ? <Notice tone="error">{errorText(verify.error)}</Notice> : null}
      {request.isError ? <Notice tone="error">{errorText(request.error)}</Notice> : null}
      <SegmentedCode
        label={t('code')}
        groups={[1, 1, 1, 1, 1, 1]}
        display={code}
        tone={verify.isError ? 'error' : 'normal'}
        name="code"
        value={code}
        onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
        inputMode="numeric"
        autoComplete="one-time-code"
        pattern="[0-9]{6}"
        maxLength={6}
        required
        // Vào ô mã là gõ được ngay: màn hình đổi từ bước một sang bước hai sau khi bấm nút.
        autoFocus
      />
      <button type="submit" disabled={code.length !== 6 || verify.isPending} aria-busy={verify.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
        {t('verify')}
      </button>
      <div className="flex flex-wrap items-center justify-center gap-x-5 gap-y-1 text-[15px]">
        <button
          type="button"
          disabled={secondsLeft > 0 || request.isPending}
          onClick={() => request.mutate()}
          className={`num min-h-11 touch-manipulation font-display font-semibold text-site-navy disabled:text-site-muted ${FOCUS}`}
        >
          {secondsLeft > 0 ? t('resendIn', { time: `${Math.floor(secondsLeft / 60)}:${String(secondsLeft % 60).padStart(2, '0')}` }) : t('resend')}
        </button>
        <button
          type="button"
          onClick={() => {
            setSent(false);
            setCode('');
            verify.reset();
          }}
          className={`min-h-11 touch-manipulation font-display font-semibold text-site-navy underline underline-offset-4 ${FOCUS}`}
        >
          {t('change')}
        </button>
      </div>
    </form>
  );
}
