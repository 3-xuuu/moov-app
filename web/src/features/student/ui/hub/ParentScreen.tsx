'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { isApiError } from '@/shared/api/http';
import { LoadError } from '@/shared/ui/LoadError';
import { useNow } from '@/shared/useNow';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { SegmentedCode } from '../auth/SegmentedCode';
import { ParentEmailForm, useNeedsParentEmail } from '../child/ParentEmail';
import { useStudentMe } from '../useStudentMe';
import { ParentDashboard } from './ParentDashboard';
import { useParentStatus, useSendPinOtp, useSetPin, useUnlock, type ParentPinStatus } from './parent';
import { ArrowLeftIcon } from './icons';
import { BTN_NAVY, BTN_ORANGE, CARD, FOCUS, H2 } from './styles';

/**
 * Chế độ phụ huynh (Figma V4-01a, V4-01b, V4-02): nằm trong tài khoản của con, mở bằng PIN 4 số (plan GĐ2 mục 1, quyết định 2).
 * Chưa có PIN thì đặt (cần mã OTP gửi tới email); có PIN mà chưa mở khoá thì nhập PIN; mở khoá rồi mới thấy tổng quan học tập.
 * Mọi dữ liệu của phụ huynh chỉ tải SAU khi mở khoá, và bị xoá khỏi bộ nhớ khi khoá lại (máy dùng chung trong nhà).
 */
export function ParentScreen() {
  const t = useTranslations('student.parent');
  const me = useStudentMe();
  const status = useParentStatus();
  const [resetting, setResetting] = useState(false);
  const needsEmail = useNeedsParentEmail();
  // Phụ huynh mới (vào đây lúc chưa có PIN): đặt PIN xong thì mời tạo đăng nhập cho con. Bỏ qua hay đã mở form thì không mời lại.
  const [invite, setInvite] = useState<'none' | 'offer' | 'done'>('none');
  if (status.data && !status.data.hasPin && invite === 'none') setInvite('offer');

  if (me.isPending) return null;
  if (!me.data) {
    return (
      <div className={`mx-auto max-w-md p-6 text-center ${CARD}`}>
        <p className="text-base text-site-text-2">{t('signedOut')}</p>
        <Link href="/" className={`${BTN_ORANGE} mt-4`}>
          {t('signIn')}
        </Link>
      </div>
    );
  }
  // Bé đăng nhập bằng tên mà chưa có email bố mẹ: chưa có nơi gửi mã đặt PIN, nên mời thêm email trước.
  if (needsEmail) return <AddParentEmail />;
  if (status.isPending) return <p aria-hidden="true" className="mx-auto h-64 max-w-md animate-pulse rounded-[calc(24px*var(--tenant-radius-scale,1))] bg-site-lift motion-reduce:animate-none" />;
  if (status.isError) return <LoadError error={status.error} onRetry={() => status.refetch()} />;

  const data = status.data;
  if (!data.hasPin || resetting || data.resetRequired) return <PinSetup status={data} reset={data.hasPin ?? false} onDone={() => setResetting(false)} onCancel={data.hasPin && !data.resetRequired ? () => setResetting(false) : undefined} />;
  if (!data.unlocked) return <PinEntry status={data} onForgot={() => setResetting(true)} />;
  return <ParentDashboard emailHint={data.emailHint} invite={invite === 'offer'} onInviteDone={() => setInvite('done')} />;
}

function AddParentEmail() {
  const t = useTranslations('student.child.parentEmail');
  return (
    <Shell title={t('open')} text={t('parentArea')}>
      <ParentEmailForm />
    </Shell>
  );
}

function Shell({ title, text, children }: { title: string; text: string; children: React.ReactNode }) {
  const t = useTranslations('student.parent');
  return (
    <div className="mx-auto flex w-full max-w-md flex-col gap-3">
      {/* Lối ra: PIN là cổng vào khu phụ huynh, không có nút này thì em (hay bố mẹ) nhập sai PIN không có đường về app học sinh ngoài thanh dưới. */}
      <Link href="/" className={`inline-flex h-11 w-fit items-center gap-1.5 rounded-xl px-3 font-display text-[15px] font-bold text-site-navy hover:bg-site-cyan-soft ${FOCUS}`}>
        <ArrowLeftIcon size={20} />
        {t('backToApp')}
      </Link>
      <div className={`flex flex-col items-center gap-4 p-6 text-center lg:p-8 ${CARD}`}>
        <img src="/site/mascot-hint.webp" alt="" width={268} height={480} className="h-32 w-auto" />
        <h1 className={H2}>{title}</h1>
        <p className="text-[15px] text-site-text-2">{text}</p>
        <div className="w-full">{children}</div>
      </div>
    </div>
  );
}

/** V4-01a: nhập PIN. Sai thì api đếm; sai nhiều thì khoá tạm vài phút (`lockedUntil`), sai quá nhiều trong ngày thì phải đặt lại bằng OTP. */
function PinEntry({ status, onForgot }: { status: ParentPinStatus; onForgot: () => void }) {
  const t = useTranslations('student.parent');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const unlock = useUnlock();
  const [pin, setPin] = useState('');
  const lockedUntil = status.lockedUntil ? new Date(status.lockedUntil) : null;
  // Giờ theo phút (không đọc Date.now() lúc render): hết khoá tạm thì ô nhập mở lại trong vòng một phút.
  const now = useNow();
  const locked = lockedUntil !== null && (now === null || lockedUntil.getTime() > now);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pin.length !== 4) return;
    unlock.mutate(pin, { onError: () => setPin('') });
  }

  return (
    <Shell title={t('enter.title')} text={t('enter.text')}>
      <form onSubmit={submit} className="flex flex-col items-stretch gap-4">
        <SegmentedCode
          label={t('pin')}
          groups={[1, 1, 1, 1]}
          display={'•'.repeat(pin.length)}
          tone={unlock.isError ? 'error' : 'normal'}
          value={pin}
          inputMode="numeric"
          autoComplete="off"
          maxLength={4}
          disabled={locked || unlock.isPending}
          onChange={(event) => setPin(event.target.value.replace(/\D/g, '').slice(0, 4))}
        />
        {locked && lockedUntil ? (
          <Notice tone="warning">{t('enter.locked', { time: format.dateTime(lockedUntil, { hour: '2-digit', minute: '2-digit' }) })}</Notice>
        ) : unlock.isError && !isApiError(unlock.error, 'PIN_RESET_REQUIRED') ? (
          <p role="alert" className="text-sm text-site-red-ink">
            {errorText(unlock.error)}
          </p>
        ) : null}
        <button type="submit" disabled={pin.length !== 4 || locked || unlock.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t('enter.submit')}
        </button>
        <button type="button" onClick={onForgot} className={`h-11 rounded-lg font-display text-[15px] font-bold text-site-navy hover:underline ${FOCUS}`}>
          {t('enter.forgot')}
        </button>
      </form>
    </Shell>
  );
}

/**
 * V4-01b: đặt PIN lần đầu, hoặc đặt lại khi quên hay bị khoá cả ngày. Hai bước: gửi mã OTP tới email của tài khoản, rồi nhập mã và PIN
 * mới hai lần. Api từ chối PIN dễ đoán (1111, 1234...). PIN là của phụ huynh: em không biết email này thì không đặt lại được.
 */
function PinSetup({ status, reset, onDone, onCancel }: { status: ParentPinStatus; reset: boolean; onDone: () => void; onCancel?: () => void }) {
  const t = useTranslations('student.parent');
  const errorText = useErrorMessage();
  const sendOtp = useSendPinOtp();
  const setPinMutation = useSetPin();
  const [code, setCode] = useState('');
  const [pin, setPin] = useState('');
  const [again, setAgain] = useState('');
  const [mismatch, setMismatch] = useState(false);

  // Xong đặt PIN: trạng thái làm mới thành "đã mở khoá"; thoát chế độ đặt lại để vào thẳng tổng quan.
  useEffect(() => {
    if (setPinMutation.isSuccess) onDone();
  }, [setPinMutation.isSuccess, onDone]);

  // Đã gửi mã ít nhất một lần: từ đó hiện ô nhập mã (một lần gửi lại lỗi không đưa em về bước đầu). Gửi lại sau `resendAfterSeconds`
  // (api giữ hạn mức): mã hết hạn hay gõ sai thì không phải tải lại trang.
  const [sent, setSent] = useState(false);
  const [canResend, setCanResend] = useState(false);
  const timer = useRef<number | undefined>(undefined);
  useEffect(() => () => window.clearTimeout(timer.current), []);
  const otpError = sendOtp.error;
  function send() {
    setCanResend(false);
    sendOtp.mutate(undefined, {
      onSuccess: (data) => {
        setSent(true);
        window.clearTimeout(timer.current);
        timer.current = window.setTimeout(() => setCanResend(true), (data.resendAfterSeconds ?? 60) * 1000);
      },
      onError: () => setCanResend(true),
    });
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pin !== again) {
      setMismatch(true);
      return;
    }
    setMismatch(false);
    setPinMutation.mutate({ code, pin });
  }

  const title = reset ? t('setup.resetTitle') : t('setup.title');
  return (
    <Shell title={title} text={sent ? t('setup.sentText', { email: status.emailHint ?? '' }) : t('setup.text', { email: status.emailHint ?? '' })}>
      {!sent ? (
        <div className="flex flex-col gap-3">
          <button type="button" disabled={sendOtp.isPending} onClick={send} className={`${BTN_NAVY} w-full disabled:opacity-60`}>
            {t('setup.sendCode')}
          </button>
          {otpError ? (
            <p role="alert" className="text-sm text-site-red-ink">
              {errorText(otpError)}
            </p>
          ) : null}
          {onCancel ? (
            <button type="button" onClick={onCancel} className={`h-11 rounded-lg font-display text-[15px] font-bold text-site-navy hover:underline ${FOCUS}`}>
              {t('setup.back')}
            </button>
          ) : null}
        </div>
      ) : (
        <form onSubmit={submit} className="flex flex-col items-center gap-4">
          <SegmentedCode label={t('setup.code')} groups={[1, 1, 1, 1, 1, 1]} display={code} value={code} inputMode="numeric" autoComplete="one-time-code" maxLength={6} onChange={(event) => setCode(event.target.value.replace(/\D/g, '').slice(0, 6))} />
          <SegmentedCode label={t('setup.newPin')} groups={[1, 1, 1, 1]} display={'•'.repeat(pin.length)} value={pin} inputMode="numeric" autoComplete="off" maxLength={4} onChange={(event) => setPin(event.target.value.replace(/\D/g, '').slice(0, 4))} />
          <SegmentedCode label={t('setup.againPin')} groups={[1, 1, 1, 1]} display={'•'.repeat(again.length)} tone={mismatch ? 'error' : 'normal'} value={again} inputMode="numeric" autoComplete="off" maxLength={4} onChange={(event) => setAgain(event.target.value.replace(/\D/g, '').slice(0, 4))} />
          {mismatch ? (
            <p role="alert" className="text-sm text-site-red-ink">
              {t('setup.mismatch')}
            </p>
          ) : null}
          {setPinMutation.isError ? (
            <p role="alert" className="text-sm text-site-red-ink">
              {errorText(setPinMutation.error)}
            </p>
          ) : null}
          <button type="submit" disabled={code.length !== 6 || pin.length !== 4 || again.length !== 4 || setPinMutation.isPending} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
            {t('setup.submit')}
          </button>
          <button type="button" disabled={!canResend || sendOtp.isPending} onClick={send} className={`h-11 rounded-lg font-display text-[15px] font-bold text-site-navy hover:underline disabled:opacity-50 ${FOCUS}`}>
            {canResend ? t('setup.resend') : t('setup.resendWait')}
          </button>
          {otpError ? (
            <p role="alert" className="text-sm text-site-red-ink">
              {errorText(otpError)}
            </p>
          ) : null}
        </form>
      )}
    </Shell>
  );
}
