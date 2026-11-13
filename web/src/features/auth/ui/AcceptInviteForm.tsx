'use client';

import { useMutation } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { api, isApiError } from '@/shared/api/http';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { NewPasswordFields, readNewPassword } from './NewPasswordFields';

/**
 * Nhận lời mời vào trung tâm. `needsPassword` (trong link của email) chỉ là gợi ý có hiện ô mật khẩu hay không; api mới
 * quyết định: trả PASSWORD_REQUIRED thì form hiện ô mật khẩu và người dùng gửi lại.
 */
export function AcceptInviteForm({ token, needsPassword }: { token: string | undefined; needsPassword: boolean }) {
  const t = useTranslations('auth.acceptInvite');
  const tSet = useTranslations('auth.setPassword');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [mismatch, setMismatch] = useState(false);
  const accept = useMutation({
    mutationFn: (password: string | undefined) => api.post<void>('/api/auth/accept-invite', { token, password }),
  });
  const askPassword = needsPassword || isApiError(accept.error, 'PASSWORD_REQUIRED');

  if (!token) return <Notice tone="error">{tSet('missingToken')}</Notice>;

  if (accept.isSuccess) {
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
    if (!askPassword) {
      accept.mutate(undefined);
      return;
    }
    const password = readNewPassword(new FormData(event.currentTarget));
    setMismatch(password === null);
    if (password !== null) accept.mutate(password);
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4">
      <p className="text-sm">{askPassword ? t('subtitleNew') : t('subtitleExisting')}</p>
      {accept.isError ? <Notice tone="error">{errorText(accept.error)}</Notice> : null}
      {askPassword ? <NewPasswordFields mismatch={mismatch} /> : null}
      <Button type="submit" variant="primary" pending={accept.isPending} className="mt-2 w-full">
        {t('submit')}
        <ArrowRightIcon size={18} stroke={2.4} />
      </Button>
    </form>
  );
}
