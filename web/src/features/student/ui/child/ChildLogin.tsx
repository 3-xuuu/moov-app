'use client';

import { useMutation } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRef, useState, type FormEvent, type ReactNode } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { BTN_NAVY, BTN_ORANGE } from '../hub/styles';
import { useResendCountdown } from '../useResendCountdown';
import type { StudentSession } from '../useStudentMe';
import { holdTempPassword, isAnswerLost, signInAfterLostAnswer, unlessAborted, useRequestAbort, withAttempt, type Credentials } from './childAuth';
import { OtpField, PasswordField, TEXT_BUTTON, UsernameField } from './fields';

type OtpSent = components['schemas']['OtpSent'];

/**
 * Bé đăng nhập bằng tên và 6 số (Nhóm 19). Không điền sẵn và không nhớ tên trên máy: máy ở lớp dùng chung. Mọi mutation mang mật khẩu hay mã đặt `gcTime: 0` và đọc giá trị từ
 * state (không truyền qua `mutate`), để chúng không nằm lại trong cache của TanStack Query.
 *
 * Đang gửi thì khoá cả form (`fieldset`), và `networkMode: 'always'` để mất mạng báo lỗi ngay thay vì treo form tới lúc có mạng.
 */
export function ChildLogin({ header, onLoggedIn, signUpHref }: { header: ReactNode; onLoggedIn: (session: StudentSession) => void; signUpHref?: string }) {
  const t = useTranslations('student.child');
  const tActivate = useTranslations('student.activate');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [forgot, setForgot] = useState(false);
  const request = useRequestAbort();

  const login = useMutation({
    mutationFn: () => {
      const signal = request.start();
      // Chụp lúc gửi: `onSuccess` thấy state của lần render mới nhất, không chắc còn là thứ đã gửi.
      const sent = password;
      return unlessAborted(signal, async () => {
        const session = await api.post<StudentSession>('/api/student/auth/login', { username: username.trim(), password: sent }, signal);
        return { session, temporary: session.student?.mustChangePassword ? sent : null };
      });
    },
    gcTime: 0,
    networkMode: 'always',
    onSuccess: (done) => {
      if (!done) return;
      const { session, temporary } = done;
      // Mật khẩu tạm của thầy cô: giữ trong bộ nhớ để màn đặt mật khẩu mới khỏi hỏi lại. Đặt TRƯỚC khi báo đã vào, vì màn đó hiện ra ngay.
      if (temporary) holdTempPassword(session.student?.id, temporary);
      onLoggedIn(session);
    },
    // Gõ lại từ đầu 6 số, không phải xoá từng số.
    onError: () => setPassword(''),
  });

  if (forgot) {
    return (
      <ForgotPassword
        initialUsername={username}
        onLoggedIn={onLoggedIn}
        onBack={(name) => {
          setUsername(name);
          setPassword('');
          setForgot(false);
          login.reset();
        }}
      />
    );
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    login.mutate();
  }
  const wrong = isApiError(login.error, 'LOGIN_INVALID');

  return (
    <form onSubmit={submit}>
      <fieldset disabled={login.isPending} className="flex min-w-0 flex-col gap-4">
        {header}
        {login.isError ? (
          <ErrorNotice error={login.error}>
            {isApiError(login.error, 'LOGIN_RESET_REQUIRED') ? (
              <button type="button" onClick={() => setForgot(true)} className={`${BTN_NAVY} mt-2 w-full`}>
                {t('forgot.open')}
              </button>
            ) : null}
          </ErrorNotice>
        ) : null}
        <UsernameField value={username} onChange={setUsername} invalid={wrong} />
        <PasswordField label={t('password')} value={password} onChange={setPassword} autoComplete="current-password" invalid={wrong} />
        <button type="submit" disabled={!username.trim() || password.length !== 6 || login.isPending} aria-busy={login.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t('signIn')}
        </button>
        <button type="button" onClick={() => setForgot(true)} className={`${TEXT_BUTTON} mx-auto`}>
          {t('forgot.link')}
        </button>
        {/* Trang chủ: tài khoản tạo bằng mã thẻ ở `/activate`. Ở chính trang đó đã có nút riêng. */}
        {signUpHref ? (
          <Link href={signUpHref} className={`${BTN_NAVY} w-full`}>
            {tActivate('noAccount')}
          </Link>
        ) : null}
      </fieldset>
    </form>
  );
}

/**
 * Quên mật khẩu: tên đăng nhập, rồi mã trong hộp thư bố mẹ và mật khẩu mới, xong là vào luôn. Api luôn trả như nhau, nên câu ở bước mã cũng luôn như nhau: không nói tên có
 * thật hay không, và chỉ cả hai đường (email bố mẹ, hoặc nhờ thầy cô).
 */
function ForgotPassword({ initialUsername, onBack, onLoggedIn }: { initialUsername: string; onBack: (username: string) => void; onLoggedIn: (session: StudentSession) => void }) {
  const t = useTranslations('student.child.forgot');
  const tLogin = useTranslations('student.login');
  const locale = useLocale();
  const [username, setUsername] = useState(initialUsername);
  const [sent, setSent] = useState(false);
  const [code, setCode] = useState('');
  const [password, setPassword] = useState('');
  const countdown = useResendCountdown();
  /** Các lần đặt lại mật khẩu mất câu trả lời: mã có thể đã bị chính lần đó dùng. */
  const lost = useRef<Credentials[]>([]);
  const resetRequest = useRequestAbort();

  const request = useMutation({
    mutationFn: () => api.post<OtpSent>('/api/student/auth/password/forgot', { username: username.trim(), locale }),
    gcTime: 0,
    networkMode: 'always',
    onSuccess: (result) => {
      setSent(true);
      countdown.start(result.resendAfterSeconds);
    },
  });
  /**
   * Vào được bằng số của một lần gửi trước mà em vừa gõ số khác: đổi sang số vừa gõ rồi mới báo đã vào, không thì lần sau em gõ số đó lại sai. Đổi chưa được thì đăng xuất luôn:
   * để phiên lại thì tải lại trang là vào app bằng số em không ngờ.
   */
  async function switchPassword(currentPassword: string, sent: Credentials, signal: AbortSignal) {
    try {
      await api.post<void>('/api/student/password', { currentPassword, password: sent.password }, signal);
    } catch (error) {
      // Server có thể đã đổi rồi: nhớ cả số này để lần bấm sau vẫn vào được.
      if (isAnswerLost(error)) lost.current = withAttempt(lost.current, sent);
      await api.post<void>('/api/student/auth/logout').catch(() => undefined);
      throw error;
    }
  }
  const reset = useMutation({
    mutationFn: () => {
      const signal = resetRequest.start();
      const sent: Credentials = { username: username.trim(), password };
      return unlessAborted(signal, async () => {
        try {
          return await api.post<StudentSession>('/api/student/auth/password/reset', { username: sent.username, code, password: sent.password }, signal);
        } catch (error) {
          if (isAnswerLost(error)) {
            lost.current = withAttempt(lost.current, sent);
          } else if (isApiError(error, 'OTP_EXPIRED') || isApiError(error, 'OTP_INVALID')) {
            // Lần trước đã đặt được mật khẩu mà mất câu trả lời thì mã không còn: vào bằng mật khẩu đã gửi lúc đó.
            const mine = await signInAfterLostAnswer(lost.current.filter((attempt) => attempt.username === sent.username), signal);
            if (mine) {
              if (mine.password !== sent.password) await switchPassword(mine.password, sent, signal);
              return mine.session;
            }
          }
          throw error;
        }
      });
    },
    gcTime: 0,
    networkMode: 'always',
    onSuccess: (session) => {
      if (session) onLoggedIn(session);
    },
  });

  const back = (
    <button type="button" onClick={() => onBack(username)} className={`${TEXT_BUTTON} mx-auto`}>
      {t('back')}
    </button>
  );
  const title = <h1 className="text-center font-display text-[28px] leading-tight font-bold">{t('title')}</h1>;

  if (!sent) {
    return (
      <form
        onSubmit={(event) => {
          event.preventDefault();
          request.mutate();
        }}
      >
        <fieldset disabled={request.isPending} className="flex min-w-0 flex-col gap-4">
          <div>
            {title}
            <p className="mt-1 text-center text-base text-site-text-2">{t('lead')}</p>
          </div>
          {request.isError ? <ErrorNotice error={request.error} /> : null}
          <UsernameField value={username} onChange={setUsername} />
          <button type="submit" disabled={!username.trim() || request.isPending} aria-busy={request.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
            {t('send')}
          </button>
          {back}
        </fieldset>
      </form>
    );
  }

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        reset.mutate();
      }}
    >
      <fieldset disabled={reset.isPending} className="flex min-w-0 flex-col gap-4">
        <div>
          {title}
          <p role="status" className="mt-2 text-center text-base text-site-text-2">
            {t('sent')}
          </p>
        </div>
        {reset.isError ? <ErrorNotice error={reset.error} /> : null}
        {request.isError ? <ErrorNotice error={request.error} /> : null}
        <OtpField label={tLogin('code')} value={code} onChange={setCode} invalid={isApiError(reset.error, 'OTP_INVALID')} autoFocus />
        <PasswordField label={t('newPassword')} hint={t('passwordHint')} value={password} onChange={setPassword} autoComplete="new-password" invalid={isApiError(reset.error, 'PASSWORD_WEAK')} />
        <button type="submit" disabled={code.length !== 6 || password.length !== 6 || reset.isPending} aria-busy={reset.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t('submit')}
        </button>
        <div className="flex flex-wrap items-center justify-center gap-x-5 gap-y-1 text-[15px]">
          <button type="button" disabled={countdown.secondsLeft > 0 || request.isPending} onClick={() => request.mutate()} className={`num ${TEXT_BUTTON} no-underline disabled:text-site-muted`}>
            {countdown.secondsLeft > 0 ? tLogin('resendIn', { time: countdown.time }) : tLogin('resend')}
          </button>
          <button
            type="button"
            onClick={() => {
              setSent(false);
              setCode('');
              setPassword('');
              reset.reset();
              request.reset();
            }}
            className={TEXT_BUTTON}
          >
            {t('change')}
          </button>
        </div>
        {back}
      </fieldset>
    </form>
  );
}
