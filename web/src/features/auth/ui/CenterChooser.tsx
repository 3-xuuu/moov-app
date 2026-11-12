'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { centerUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { Button } from '@/shared/ui/Button';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { MoovMark } from '@/shared/ui/MoovMark';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type MyCenter = components['schemas']['MyCenter'];
type StaffProfile = components['schemas']['StaffProfile'];

/** Sau đăng nhập, khi tài khoản thuộc nhiều trung tâm (hoặc là nhân viên Moov): một dòng cho mỗi trung tâm. */
export function CenterChooser() {
  const t = useTranslations('auth.centers');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const origin = useOrigin();
  const centers = useQuery({ queryKey: ['me', 'centers'], queryFn: () => api.get<MyCenter[]>('/api/me/centers') });
  const me = useQuery({ queryKey: ['auth', 'me'], queryFn: () => api.get<StaffProfile>('/api/auth/me') });
  const isMoovAdmin = me.data?.platformRole === 'MOOV_ADMIN';
  const signedOut = isApiError(centers.error, 'UNAUTHENTICATED');

  // Hết phiên thì về trang đăng nhập, quay lại đây sau khi đăng nhập.
  useEffect(() => {
    if (signedOut) window.location.assign('/login');
  }, [signedOut]);

  if (centers.isPending || signedOut) {
    return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  }
  if (centers.isError) {
    return (
      <div className="flex flex-col gap-3">
        <Notice tone="error">{errorText(centers.error)}</Notice>
        <Button onClick={() => centers.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  if (centers.data.length === 0 && !isMoovAdmin) return <p>{t('empty')}</p>;

  return (
    <ul className="-my-2 divide-y divide-rule">
      {isMoovAdmin ? (
        <li>
          <Link
            href="/moov-admin"
            className="-mx-3 flex min-h-14 items-center gap-3 rounded-[var(--radius-control)] px-3 py-2 hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent"
          >
            <span className="flex size-8 shrink-0 items-center justify-center rounded-md bg-accent-soft">
              <MoovMark size={20} />
            </span>
            <span className="min-w-0 flex-1">
              <span className="block truncate font-medium">{t('moovAdmin')}</span>
              <span className="block truncate text-xs text-muted">{t('moovAdminHint')}</span>
            </span>
            <span aria-hidden="true" className="text-muted">
              →
            </span>
          </Link>
        </li>
      ) : null}
      {centers.data.map((center) => (
        <li key={center.slug}>
          <a
            href={origin && center.slug ? centerUrl(origin, center.slug, '/admin') : undefined}
            className="-mx-3 flex min-h-14 items-center gap-3 rounded-[var(--radius-control)] px-3 py-2 hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent"
          >
            <CenterAvatar name={center.name ?? ''} logoUrl={center.logoUrl} />
            <span className="min-w-0 flex-1">
              <span className="block truncate font-medium">{center.name}</span>
              <span className="block truncate text-xs text-muted">
                {center.kind === 'MOOV' ? t('library') : center.role === 'OWNER' ? t('owner') : t('teacher')}
              </span>
            </span>
            <span aria-hidden="true" className="text-muted">
              →
            </span>
          </a>
        </li>
      ))}
    </ul>
  );
}
