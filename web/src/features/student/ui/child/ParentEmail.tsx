'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useId, useState, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { FAMILY_PROFILES_KEY } from '../family/family';
import { BTN_NAVY, BTN_ORANGE, CARD, KID_INPUT } from '../hub/styles';
import { PARENT_KEY } from '../hub/keys';
import { useResendCountdown } from '../useResendCountdown';
import { STUDENT_ME_KEY, useStudentMe, type StudentSession } from '../useStudentMe';
import { stopSessionReads } from './childAuth';
import { LABEL, OtpField, PasswordField, TEXT_BUTTON } from './fields';

type OtpSent = components['schemas']['OtpSent'];

/** Bé đăng nhập bằng tên mà chưa có email bố mẹ (Nhóm 19): chỉ lúc đó mới mời thêm. */
export function useNeedsParentEmail(): boolean {
  const student = useStudentMe().data?.student;
  return !!student?.username && student.hasParentEmail === false;
}

/** Thẻ ở màn Em. Thêm xong thì thẻ ở lại báo đã xong (tới khi rời màn). */
export function ParentEmailCard() {
  const t = useTranslations('student.child.parentEmail');
  const needs = useNeedsParentEmail();
  const [open, setOpen] = useState(false);
  const [done, setDone] = useState(false);
  if (!needs && !done) return null;
  return (
    <section aria-labelledby="me-parent-email" className={`p-4 ${CARD}`}>
      <h2 id="me-parent-email" className="font-display text-base font-bold text-site-ink">
        {t('title')}
      </h2>
      {done ? (
        <p role="status" className="mt-1 text-[15px] text-site-text-2">
          {t('done')}
        </p>
      ) : (
        <>
          <p className="mt-1 text-[15px] text-site-text-2">{t('lead')}</p>
          {open ? (
            <div className="mt-3">
              <ParentEmailForm onDone={() => setDone(true)} />
              <button type="button" onClick={() => setOpen(false)} className={`${TEXT_BUTTON} mt-2 w-full`}>
                {t('later')}
              </button>
            </div>
          ) : (
            <button type="button" onClick={() => setOpen(true)} className={`${BTN_NAVY} mt-3 w-full`}>
              {t('open')}
            </button>
          )}
        </>
      )}
    </section>
  );
}

/**
 * `PARENT_EMAIL_EXISTS` mà hồ sơ đang đăng nhập đã có email: lần gắn trước mất câu trả lời, hay gắn ở tab khác. Coi là xong (trả phiên mới), không thì form kẹt mãi.
 * Lỗi khác ném ra nguyên, kể cả mất mạng lúc hỏi lại.
 */
async function sessionIfLinked(error: unknown): Promise<StudentSession> {
  if (!isApiError(error, 'PARENT_EMAIL_EXISTS')) throw error;
  const session = await api.get<StudentSession>('/api/student/auth/me');
  if (!session.student?.hasParentEmail) throw error;
  return session;
}

/**
 * Hai bước: email của bố mẹ (gửi mã), rồi mã trong hộp thư đó và mật khẩu của bé. Đòi cả mật khẩu vì máy đang mở sẵn chưa đủ để gắn email vào tài khoản.
 */
export function ParentEmailForm({ onDone }: { onDone?: () => void }) {
  const t = useTranslations('student.child.parentEmail');
  const tLogin = useTranslations('student.login');
  const locale = useLocale();
  const queryClient = useQueryClient();
  const id = useId();
  const [email, setEmail] = useState('');
  const [sent, setSent] = useState(false);
  const [code, setCode] = useState('');
  const [password, setPassword] = useState('');
  const countdown = useResendCountdown();

  /** Ở đây (không ở `mutate`): form bị gỡ ngay khi phiên mới báo đã có email. */
  async function finish(session: StudentSession) {
    onDone?.();
    await stopSessionReads(queryClient);
    // Câu trả lời về sau khi em đã đăng xuất (hay bạn khác đã vào) thì không ghi đè phiên đang có.
    queryClient.setQueryData<StudentSession | null>(STUDENT_ME_KEY, (now) => (now?.student?.id === session.student?.id ? session : now));
    // Khu phụ huynh và danh sách hồ sơ vừa đổi: đã có email để gửi mã đặt PIN.
    void queryClient.invalidateQueries({ queryKey: PARENT_KEY });
    void queryClient.invalidateQueries({ queryKey: FAMILY_PROFILES_KEY });
  }

  const request = useMutation({
    mutationFn: async () => {
      try {
        return { otp: await api.post<OtpSent>('/api/student/parent-email/otp', { email: email.trim(), locale }) };
      } catch (error) {
        return { linked: await sessionIfLinked(error) };
      }
    },
    gcTime: 0,
    networkMode: 'always',
    onSuccess: async ({ otp, linked }) => {
      if (linked) return finish(linked);
      setSent(true);
      countdown.start(otp.resendAfterSeconds);
    },
  });
  const link = useMutation({
    mutationFn: () => api.post<StudentSession>('/api/student/parent-email', { email: email.trim(), code, password }).catch(sessionIfLinked),
    gcTime: 0,
    networkMode: 'always',
    onSuccess: finish,
  });
  const wrong = isApiError(link.error, 'LOGIN_INVALID');

  if (!sent) {
    return (
      <form
        onSubmit={(event: FormEvent) => {
          event.preventDefault();
          request.mutate();
        }}
      >
        <fieldset disabled={request.isPending} className="flex min-w-0 flex-col gap-3 text-left">
          {request.isError ? <ErrorNotice error={request.error} /> : null}
          <div>
            <label htmlFor={id} className={LABEL}>
              {t('email')}
            </label>
            <input
              id={id}
              name="parent-email"
              type="email"
              autoComplete="email"
              inputMode="email"
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              maxLength={254}
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder={tLogin('identifierPlaceholder')}
              className={KID_INPUT}
            />
          </div>
          <button type="submit" disabled={!email.trim() || request.isPending} aria-busy={request.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
            {tLogin('send')}
          </button>
        </fieldset>
      </form>
    );
  }

  return (
    <form
      onSubmit={(event: FormEvent) => {
        event.preventDefault();
        link.mutate();
      }}
    >
      <fieldset disabled={link.isPending} className="flex min-w-0 flex-col gap-3 text-left">
        <p role="status" className="text-[15px] break-words text-site-text-2">
          {tLogin('codeSent', { to: email.trim() })}
        </p>
        {link.isError ? <ErrorNotice error={link.error} message={wrong ? t('wrongPassword') : undefined} /> : null}
        {request.isError ? <ErrorNotice error={request.error} /> : null}
        <OtpField label={tLogin('code')} value={code} onChange={setCode} invalid={isApiError(link.error, 'OTP_INVALID')} autoFocus />
        <PasswordField label={t('password')} value={password} onChange={setPassword} autoComplete="current-password" invalid={wrong} />
        <button type="submit" disabled={code.length !== 6 || password.length !== 6 || link.isPending} aria-busy={link.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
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
              link.reset();
              request.reset();
            }}
            className={TEXT_BUTTON}
          >
            {tLogin('change')}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
