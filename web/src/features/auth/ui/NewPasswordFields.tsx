'use client';

import { useTranslations } from 'next-intl';
import { PasswordField } from './PasswordField';

/** Hai ô mật khẩu mới dùng chung cho đặt mật khẩu và nhận lời mời. Giới hạn 8-64 ký tự trùng api (SetPasswordRequest). */
export function NewPasswordFields({ mismatch }: { mismatch: boolean }) {
  const t = useTranslations('auth.setPassword');
  return (
    <>
      <PasswordField label={t('password')} name="password" autoComplete="new-password" minLength={8} maxLength={64} strength autoFocus />
      <PasswordField label={t('confirm')} name="confirm" autoComplete="new-password" minLength={8} maxLength={64} error={mismatch ? t('mismatch') : undefined} />
    </>
  );
}

/** @return mật khẩu nếu hai ô giống nhau, null nếu khác */
export function readNewPassword(form: FormData): string | null {
  const password = String(form.get('password') ?? '');
  return password === String(form.get('confirm') ?? '') ? password : null;
}
