'use client';

import { useTranslations } from 'next-intl';
import { TextField } from '@/shared/ui/TextField';

/** Hai ô mật khẩu mới dùng chung cho đặt mật khẩu và nhận lời mời. Giới hạn 8-64 ký tự trùng api (SetPasswordRequest). */
export function NewPasswordFields({ mismatch }: { mismatch: boolean }) {
  const t = useTranslations('auth.setPassword');
  return (
    <>
      <TextField label={t('password')} name="password" type="password" autoComplete="new-password" minLength={8} maxLength={64} required hint={t('passwordHint')} />
      <TextField label={t('confirm')} name="confirm" type="password" autoComplete="new-password" minLength={8} maxLength={64} required error={mismatch ? t('mismatch') : undefined} />
    </>
  );
}

/** @return mật khẩu nếu hai ô giống nhau, null nếu khác */
export function readNewPassword(form: FormData): string | null {
  const password = String(form.get('password') ?? '');
  return password === String(form.get('confirm') ?? '') ? password : null;
}
