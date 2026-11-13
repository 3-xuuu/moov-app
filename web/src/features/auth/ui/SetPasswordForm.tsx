'use client';

import { useMutation } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { NewPasswordFields, readNewPassword } from './NewPasswordFields';

/** Đặt mật khẩu bằng link trong email (chào mừng chủ trung tâm, Moov admin, quên mật khẩu). */
export function SetPasswordForm({ token }: { token: string | undefined }) {
  const t = useTranslations('auth.setPassword');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [mismatch, setMismatch] = useState(false);
  const save = useMutation({
    mutationFn: (password: string) => api.post<void>('/api/auth/set-password', { token, password }),
  });

  if (!token) return <Notice tone="error">{t('missingToken')}</Notice>;

  if (save.isSuccess) {
    return (
      <div className="flex flex-col gap-4">
        <Notice tone="success">{t('done')}</Notice>
        <Link href="/login" className="text-sm font-semibold text-site-navy hover:underline">
          {tCommon('signIn')}
        </Link>
      </div>
    );
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const password = readNewPassword(new FormData(event.currentTarget));
    setMismatch(password === null);
    if (password !== null) save.mutate(password);
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4">
      {save.isError ? <Notice tone="error">{errorText(save.error)}</Notice> : null}
      <NewPasswordFields mismatch={mismatch} />
      <Button type="submit" variant="primary" pending={save.isPending} className="mt-2 w-full">
        {t('submit')}
        <ArrowRightIcon size={18} stroke={2.4} />
      </Button>
    </form>
  );
}
