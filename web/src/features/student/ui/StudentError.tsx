'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useId, useState, type FormEvent, type ReactNode } from 'react';
import { api, isApiError } from '@/shared/api/http';
import { cleanCode } from '@/shared/passCode';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { ArrowRightIcon } from './hub/icons';
import { BTN_ORANGE, FOCUS, KID_INPUT } from './hub/styles';

/**
 * Lỗi của API học bài, một chỗ chung (AGENTS.md, mục Giao diện), đặt trong thẻ trắng của màn gọi nó:
 * - 409 OTHER_DEVICE_ACTIVE (V3-13): hỏi "Học trên máy này?" rồi gọi `claim`.
 * - 409 DEVICE_NOT_REGISTERED: dẫn tới Thiết bị ở menu Em.
 * - 403 ENROLLMENT_EXPIRED (V3-15): báo tiến độ vẫn giữ, ô nhập mã gia hạn chuyển sang màn kích hoạt.
 * - lỗi khác: câu báo theo `code`.
 * `onResolved` chạy sau khi đổi máy xong, để màn hình tải lại. `onRetry` chỉ truyền khi đây là lỗi TẢI: lỗi khác khi đó có nút Thử lại.
 */
export function StudentError({ error, onResolved, onRetry }: { error: unknown; onResolved?: () => void; onRetry?: () => void }) {
  const t = useTranslations('student.learn.error');
  const queryClient = useQueryClient();
  const claim = useMutation({
    mutationFn: () => api.post<void>('/api/student/devices/current/claim'),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['student'] });
      onResolved?.();
    },
  });

  if (isApiError(error, 'OTHER_DEVICE_ACTIVE')) {
    return (
      <State icon={<DeviceSwitch />} title={t('otherDeviceTitle')} text={t('otherDevice')}>
        <p className="rounded-xl bg-site-paper-2 px-4 py-3 text-[15px] text-site-text-2">{t('otherDeviceNote')}</p>
        {claim.isError ? <ErrorNotice error={claim.error} /> : null}
        <button type="button" disabled={claim.isPending} aria-busy={claim.isPending} onClick={() => claim.mutate()} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t('claim')}
        </button>
        <Link href="/" className={`mx-auto inline-flex min-h-11 items-center font-display font-bold text-site-navy ${FOCUS}`}>
          {t('later')}
        </Link>
      </State>
    );
  }
  if (isApiError(error, 'DEVICE_NOT_REGISTERED')) {
    return (
      <State icon={<DeviceSwitch />} title={t('notRegisteredTitle')} text={t('notRegisteredText')}>
        <Link href="/me" className={`${BTN_ORANGE} w-full`}>
          {t('toDevices')}
        </Link>
      </State>
    );
  }
  if (isApiError(error, 'ENROLLMENT_EXPIRED')) return <Expired />;
  return onRetry ? <LoadError error={error} onRetry={onRetry} /> : <ErrorNotice error={error} />;
}

function State({ icon, title, text, children }: { icon: ReactNode; title: string; text: string; children: ReactNode }) {
  return (
    <div role="alert" className="flex flex-col gap-4 text-center">
      <div className="flex justify-center">{icon}</div>
      <div>
        <p className="font-display text-2xl leading-tight font-bold text-site-ink">{title}</p>
        <p className="mt-1.5 text-base text-site-text-2">{text}</p>
      </div>
      <div className="flex flex-col gap-3 text-left">{children}</div>
    </div>
  );
}

/**
 * Khoá hết hạn (V3-15): tiến độ giữ nguyên (api giữ dòng `enrollments`, gia hạn kéo dài chính dòng đó). Ô nhập chuyển mã
 * sang màn kích hoạt (`/activate?code=`), nơi duy nhất gọi api kích hoạt. Mã của khoá khác thì mở khoá đó.
 */
function Expired() {
  const t = useTranslations('student.learn.error');
  const router = useRouter();
  const inputId = useId();
  const [code, setCode] = useState('');
  const clean = cleanCode(code);
  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (clean) router.push(`/activate?code=${encodeURIComponent(clean)}`);
  };
  return (
    <State icon={<Hourglass />} title={t('expiredTitle')} text={t('expiredText')}>
      <p className="rounded-xl border-2 border-positive bg-pill-positive-bg px-4 py-3 font-display text-[15px] font-semibold text-pill-positive-ink">{t('progressKept')}</p>
      <form onSubmit={submit} className="flex flex-col gap-3">
        <label htmlFor={inputId} className="font-display text-[15px] font-semibold text-site-text-2">
          {t('renewLabel')}
        </label>
        <input
          id={inputId}
          value={code}
          onChange={(event) => setCode(event.target.value)}
          aria-describedby={`${inputId}-hint`}
          autoComplete="off"
          autoCapitalize="characters"
          spellCheck={false}
          maxLength={24}
          placeholder="XXXX-XXXX-XXXX-XXXX"
          className={`${KID_INPUT} font-display tracking-[0.06em] uppercase`}
        />
        <p id={`${inputId}-hint`} className="text-sm text-site-muted">
          {t('renewHint')}
        </p>
        <button type="submit" disabled={!clean} className={`${BTN_ORANGE} w-full disabled:opacity-60`}>
          {t('renew')}
          <ArrowRightIcon size={20} stroke={2.5} />
        </button>
      </form>
    </State>
  );
}

function DeviceSwitch() {
  const phone = (tone: string) => (
    <span className={`grid size-16 place-items-center rounded-2xl ${tone}`}>
      <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true">
        <rect width="14" height="20" x="5" y="2" rx="2" />
        <path d="M12 18h.01" />
      </svg>
    </span>
  );
  return (
    <span aria-hidden="true" className="flex items-center gap-3">
      {phone('bg-site-paper-2 text-site-navy')}
      <ArrowRightIcon size={22} stroke={2.5} className="text-site-orange" />
      {phone('border-2 border-site-orange bg-site-orange-soft text-site-orange-ink')}
    </span>
  );
}

function Hourglass() {
  return (
    <span aria-hidden="true" className="grid size-16 place-items-center rounded-2xl bg-site-orange-soft text-site-orange-ink">
      <svg width="30" height="30" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <path d="M5 22h14M5 2h14M17 22v-4.172a2 2 0 0 0-.586-1.414L12 12l-4.414 4.414A2 2 0 0 0 7 17.828V22M7 2v4.172a2 2 0 0 0 .586 1.414L12 12l4.414-4.414A2 2 0 0 0 17 6.172V2" />
      </svg>
    </span>
  );
}
