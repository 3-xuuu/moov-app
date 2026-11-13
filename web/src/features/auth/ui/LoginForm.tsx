'use client';

import { useMutation } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import type { FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { centerUrl, safeNext } from '@/shared/urls';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { PasswordField } from './PasswordField';

type StaffProfile = components['schemas']['StaffProfile'];
type MyCenter = components['schemas']['MyCenter'];

/**
 * Đăng nhập rồi chọn chỗ đến: link `next` (trang quản trị vừa đòi đăng nhập), hoặc trang quản trị của trung tâm duy
 * nhất, hoặc trang chọn trung tâm khi có nhiều (và luôn với nhân viên Moov).
 */
export function LoginForm({ next }: { next?: string }) {
  const t = useTranslations('auth.login');
  const errorText = useErrorMessage();

  const login = useMutation({
    mutationFn: async (body: { email: string; password: string }) => {
      const profile = await api.post<StaffProfile>('/api/auth/login', body);
      const origin = window.location.origin;
      const target = safeNext(next, origin);
      if (target) return target;
      const centers = await api.get<MyCenter[]>('/api/me/centers');
      const only = centers.length === 1 && profile.platformRole !== 'MOOV_ADMIN' ? centers[0] : undefined;
      return only?.slug ? centerUrl(origin, only.slug, '/admin') : '/centers';
    },
    // Trang đích có thể ở subdomain khác: chuyển hẳn trang, không dùng router của Next.
    onSuccess: (target) => window.location.assign(target),
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    login.mutate({ email: String(form.get('email')), password: String(form.get('password')) });
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-4" noValidate={false}>
      {login.isError ? <Notice tone="error">{errorText(login.error)}</Notice> : null}
      {login.isSuccess ? <Notice>{t('redirecting')}</Notice> : null}
      <TextField label={t('email')} name="email" type="email" autoComplete="email" inputMode="email" required autoFocus />
      <PasswordField
        label={t('password')}
        name="password"
        autoComplete="current-password"
        labelAside={
          <Link href="/forgot-password" className="text-sm font-semibold text-site-navy hover:underline">
            {t('forgot')}
          </Link>
        }
      />
      <Button type="submit" variant="primary" pending={login.isPending || login.isSuccess} className="mt-2 w-full">
        {t('submit')}
        <ArrowRightIcon size={18} stroke={2.4} />
      </Button>
    </form>
  );
}
