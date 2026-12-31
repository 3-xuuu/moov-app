'use client';

import { useMutation } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useId, useState, type FormEvent, type ReactNode } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useLocalFlag } from '@/shared/useLocalFlag';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { SegmentedCode } from './auth/SegmentedCode';
import { ChildLogin } from './child/ChildLogin';
import { unlessAborted, useRequestAbort } from './child/childAuth';
import { BTN_ORANGE, FOCUS, KID_INPUT } from './hub/styles';
import { ProfilePicker } from './family/ProfilePicker';
import { useResendCountdown } from './useResendCountdown';

type OtpSent = components['schemas']['OtpSent'];
type Session = components['schemas']['Session'];

/** Chỉ lựa chọn "Bố mẹ" hay "Bé" được nhớ trên máy; tên đăng nhập thì không (máy ở lớp dùng chung). */
const CHILD_KEY = 'moov:login-as-child';

/**
 * Đăng nhập của app học sinh, hai lựa chọn: "Bố mẹ" (email và mã 6 số, plan mục 4.5; Figma V3-02, V3-03) và "Bé" (tên đăng nhập và mật khẩu 6 số, Nhóm 19, chủ dự án chốt
 * 31/12, thay "chỉ email" của 19/11). Lần đầu mở sẵn "Bố mẹ", sau đó theo lần trước. Không có đăng nhập bằng SĐT hay Zalo.
 */
export function StudentLogin({ onLoggedIn, signUpHref }: { onLoggedIn: (session: Session) => void; signUpHref?: string }) {
  const t = useTranslations('student.child');
  const tLogin = useTranslations('student.login');
  const [remembered, remember] = useLocalFlag(CHILD_KEY);
  // Lựa chọn đang dùng nằm ở state: trình duyệt không ghi được localStorage thì bấm "Bé" vẫn phải có tác dụng. localStorage chỉ để nhớ cho lần sau.
  const [chosen, setChosen] = useState<boolean | null>(null);
  const child = chosen ?? remembered;
  const choose = (value: boolean) => {
    setChosen(value);
    remember(value);
  };

  const choice = (value: boolean, label: string) => (
    <button
      type="button"
      aria-pressed={child === value}
      onClick={() => choose(value)}
      className={`min-h-12 flex-1 touch-manipulation rounded-xl border-b-[3px] font-display text-base font-bold ${FOCUS} ${
        child === value ? 'border-site-cyan bg-white text-site-ink' : 'border-transparent text-site-text-2'
      }`}
    >
      {label}
    </button>
  );
  const header = (
    <div className="flex flex-col gap-3">
      <h1 className="font-display text-[28px] leading-tight font-bold">{tLogin('title')}</h1>
      <div role="group" aria-label={t('who')} className="flex gap-2 rounded-2xl bg-site-paper-2 p-1">
        {choice(false, t('parent'))}
        {choice(true, t('kid'))}
      </div>
    </div>
  );

  return child ? <ChildLogin header={header} onLoggedIn={onLoggedIn} signUpHref={signUpHref} /> : <EmailLogin header={header} onLoggedIn={onLoggedIn} />;
}

/** "Bố mẹ": hai bước trên cùng một chỗ, nhập email rồi nhập mã. Gửi lại mã chỉ bấm được sau thời gian chờ api trả về (60 giây). */
function EmailLogin({ header, onLoggedIn }: { header: ReactNode; onLoggedIn: (session: Session) => void }) {
  const t = useTranslations('student.login');
  const locale = useLocale();
  const fieldId = useId();
  const [identifier, setIdentifier] = useState('');
  const [code, setCode] = useState('');
  const [sent, setSent] = useState(false);
  const { secondsLeft, time, start } = useResendCountdown();

  const request = useMutation({
    mutationFn: () => api.post<OtpSent>('/api/student/auth/otp', { identifier: identifier.trim(), locale }),
    onSuccess: (result) => {
      setSent(true);
      start(result.resendAfterSeconds);
    },
  });
  // Rời form (ví dụ bấm "Em chưa có tài khoản") thì bỏ: câu trả lời muộn sẽ đặt cookie của phụ huynh đè lên tài khoản bé vừa tạo.
  const verifyRequest = useRequestAbort();
  const verify = useMutation({
    mutationFn: () => {
      const signal = verifyRequest.start();
      return unlessAborted(signal, () => api.post<Session>('/api/student/auth/otp/verify', { identifier: identifier.trim(), code, locale }, signal));
    },
    gcTime: 0,
    // Gia đình nhiều con: api chưa cấp phiên học, chỉ trả danh sách hồ sơ (student rỗng) để chọn.
    onSuccess: (session) => {
      if (!session) return;
      if (!session.student && session.profiles && session.profiles.length > 0) return;
      onLoggedIn(session);
    },
  });

  function submitIdentifier(event: FormEvent) {
    event.preventDefault();
    request.mutate();
  }

  function submitCode(event: FormEvent) {
    event.preventDefault();
    verify.mutate();
  }

  if (verify.data && !verify.data.student && verify.data.profiles && verify.data.profiles.length > 0) {
    return <ProfilePicker profiles={verify.data.profiles.map((p) => ({ id: p.id ?? '', name: p.name ?? null, avatar: p.avatar ?? null }))} onPicked={onLoggedIn} />;
  }

  if (!sent) {
    return (
      <form onSubmit={submitIdentifier} className="flex flex-col gap-4">
        {header}
        <p className="-mt-2 text-base text-site-text-2">{t('lead')}</p>
        {request.isError ? <ErrorNotice error={request.error} /> : null}
        <div>
          <label htmlFor={fieldId} className="mb-2 block font-display text-[15px] font-semibold text-site-text-2">
            {t('identifier')}
          </label>
          <input
            id={fieldId}
            name="identifier"
            type="email"
            autoComplete="email"
            inputMode="email"
            autoCapitalize="none"
            autoCorrect="off"
            spellCheck={false}
            maxLength={254}
            required
            value={identifier}
            onChange={(e) => setIdentifier(e.target.value)}
            aria-describedby={`${fieldId}-hint`}
            placeholder={t('identifierPlaceholder')}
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
        <Link href="/buy" className={`text-center text-sm font-semibold text-site-navy underline ${FOCUS}`}>
          {t('buy')}
        </Link>
      </form>
    );
  }

  return (
    <form onSubmit={submitCode} className="flex flex-col gap-4">
      <div className="text-center">
        <h1 className="font-display text-[28px] leading-tight font-bold">{t('codeTitle')}</h1>
        <p className="num mt-1 text-base text-site-text-2">{t('codeSent', { to: identifier.trim() })}</p>
      </div>
      {verify.isError ? <ErrorNotice error={verify.error} /> : null}
      {request.isError ? <ErrorNotice error={request.error} /> : null}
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
          {secondsLeft > 0 ? t('resendIn', { time }) : t('resend')}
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
