'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useEffect, type ReactNode } from 'react';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { platformUrl } from '@/shared/urls';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { AdminContext } from './AdminContext';
import { signOutTo } from '@/features/auth/ui/signOut';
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
  const me = useQuery({ queryKey: ['admin', 'me'], queryFn: () => api.get<AdminMe>('/api/admin/me') });
  const signedOut = isApiError(me.error, 'UNAUTHENTICATED');

  useEffect(() => {
    if (signedOut) {
      const next = encodeURIComponent(window.location.href);
      window.location.assign(platformUrl(window.location.origin, `/login?next=${next}`));
    }
  }, [signedOut]);

  if (me.isSuccess && me.data.role) {
    return (
      <AdminContext
        value={{ ...center, name: center.name ?? me.data.centerName ?? center.slug, role: me.data.role, isMoov: me.data.centerKind === 'MOOV' }}
      >
        <AdminShell>{children}</AdminShell>
      </AdminContext>
    );
  }

  return (
    <main className="mx-auto flex min-h-dvh w-full max-w-[420px] flex-col justify-center gap-4 px-4">
      {me.isPending || signedOut ? (
        <p className="text-sm text-muted">{tCommon('loading')}</p>
      ) : isApiError(me.error, 'NOT_A_MEMBER') ? (
        <>
          <h1 className="text-2xl leading-8 font-semibold">{t('notMemberTitle')}</h1>
          <p>{t('notMemberBody', { name: center.name ?? center.slug })}</p>
          <Button
            variant="primary"
            className="self-start"
            onClick={() => signOutTo(platformUrl(window.location.origin, `/login?next=${encodeURIComponent(window.location.href)}`))}
          >
            {t('switchAccount')}
          </Button>
        </>
      ) : isApiError(me.error, 'CENTER_NOT_FOUND') ? (
        <h1 className="text-2xl leading-8 font-semibold">{t('notFound')}</h1>
      ) : (
        <>
          <h1 className="text-2xl leading-8 font-semibold">{center.name ?? center.slug}</h1>
          <Notice tone="error">{t('loadFailed')}</Notice>
          <Button className="self-start" onClick={() => me.refetch()}>
            {tCommon('retry')}
          </Button>
        </>
      )}
    </main>
  );
}
