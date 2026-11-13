'use client';

import { useMutation } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import type { FormEvent } from 'react';
import { api } from '@/shared/api/http';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

/** Api luôn trả 202, dù email có tài khoản hay không: câu báo cũng không nói email đó có tồn tại. */
export function ForgotPasswordForm() {
  const t = useTranslations('auth.forgot');
  const errorText = useErrorMessage();
  const forgot = useMutation({ mutationFn: (email: string) => api.post<void>('/api/auth/forgot-password', { email }) });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    forgot.mutate(String(new FormData(event.currentTarget).get('email')));
  }

  if (forgot.isSuccess) return <Notice tone="success">{t('done', { email: forgot.variables })}</Notice>;

  return (
    <form onSubmit={submit} className="flex flex-col gap-4">
      {forgot.isError ? <Notice tone="error">{errorText(forgot.error)}</Notice> : null}
      <TextField label={t('email')} name="email" type="email" autoComplete="email" inputMode="email" required autoFocus />
      <Button type="submit" variant="primary" pending={forgot.isPending} className="mt-2 w-full">
        {t('submit')}
        <ArrowRightIcon size={18} stroke={2.4} />
      </Button>
    </form>
  );
}
