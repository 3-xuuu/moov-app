'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import type { ReactNode } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { loginUrl, platformUrl } from '@/shared/urls';
import { ErrorScreen } from '@/shared/ui/ErrorScreen';
import { FailureScreen } from '@/shared/ui/RouteErrorScreen';
import { AdminContext } from './AdminContext';
import { signOutTo } from '@/features/auth/ui/signOut';
import { useLoginRedirect } from '@/features/auth/ui/useLoginRedirect';
import { AdminShell } from './AdminShell';

type AdminMe = components['schemas']['AdminMe'];

/**
 * Cổng của khu quản trị: ai đang đăng nhập và có thuộc trung tâm này không. Quyền thật kiểm tra ở api mỗi request
 * (CenterAccess); ở đây chỉ để chọn màn hình đúng: chưa đăng nhập thì về trang đăng nhập rồi quay lại, không thuộc
 * trung tâm thì nói rõ, thay vì để từng khối báo lỗi 403.
 */
/** `center.name` vắng khi endpoint công khai không có trung tâm (trung tâm MOOV): lấy tên từ `/api/admin/me`. */
export function AdminGate({ center, children }: { center: { slug: string; name?: string; logoUrl?: string }; children: ReactNode }) {
  const t = useTranslations('centerAdmin.gate');
  const tCommon = useTranslations('common');
  const tError = useTranslations('errorScreen');
  const me = useQuery({ queryKey: ['admin', 'me'], queryFn: () => api.get<AdminMe>('/api/admin/me') });
  const signedOut = isApiError(me.error, 'UNAUTHENTICATED');

  useLoginRedirect(signedOut, true);

  if (me.isSuccess && me.data.role) {
    return (
      <AdminContext
        value={{ ...center, name: center.name ?? me.data.centerName ?? center.slug, role: me.data.role, isMoov: me.data.centerKind === 'MOOV', country: me.data.centerCountry ?? null }}
      >
        <AdminShell>{children}</AdminShell>
      </AdminContext>
    );
  }

  if (me.isPending || signedOut) {
    return (
      <main className="mx-auto flex min-h-dvh w-full max-w-[420px] flex-col justify-center px-4">
        <p className="text-sm text-muted">{tCommon('loading')}</p>
      </main>
    );
  }

  if (isApiError(me.error, 'NOT_A_MEMBER')) {
    return (
      <ErrorScreen
        skin="admin"
        kind="forbidden"
        title={t('notMemberTitle')}
        body={t('notMemberBody', { name: center.name ?? center.slug })}
        code={tError('code', { code: '403' })}
        action={{ label: t('switchAccount'), onClick: () => signOutTo(loginUrl(window.location.href, true)) }}
      />
    );
  }

  if (isApiError(me.error, 'CENTER_NOT_FOUND')) {
    return (
      <ErrorScreen
        skin="admin"
        kind="noCenter"
        title={tError('noCenter.title')}
        body={tError('noCenter.body')}
        code={tError('code', { code: '404' })}
        // Chỉ tới được đây sau khi trình duyệt hỏi api, nên `window` có thật.
        action={{ label: tError('findCenter'), href: platformUrl(window.location.origin, '/parents') }}
      />
    );
  }

  return (
    <FailureScreen
      skin="admin"
      error={me.error}
      onRetry={() => me.refetch()}
      code={isApiError(me.error) && me.error.status > 0 ? String(me.error.status) : undefined}
    />
  );
}
