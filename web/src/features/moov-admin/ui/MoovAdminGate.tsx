'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { usePathname } from 'next/navigation';
import { useEffect, type ReactNode } from 'react';
import { AccountRow } from '@/features/auth/ui/AccountRow';
import { signOutTo } from '@/features/auth/ui/signOut';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { AppShell } from '@/shared/ui/AppShell';
import { Button } from '@/shared/ui/Button';
import { HomeIcon, ListIcon, SettingsIcon } from '@/shared/ui/icons';
import { MoovMark } from '@/shared/ui/MoovMark';
import { Notice } from '@/shared/ui/Notice';

type StaffProfile = components['schemas']['StaffProfile'];

const NAV = [
  { href: '/moov-admin', label: 'centers', icon: HomeIcon },
  { href: '/moov-admin/settings', label: 'settings', icon: SettingsIcon },
  { href: '/moov-admin/audit-log', label: 'auditLog', icon: ListIcon },
] as const;

/**
 * Cổng của khu Moov admin. Quyền thật do api quy định (SecurityConfig: hasRole MOOV_ADMIN cho /api/moov-admin/**); ở đây
 * chỉ chọn màn hình: chưa đăng nhập thì về trang đăng nhập rồi quay lại, không phải nhân viên Moov thì nói rõ.
 */
export function MoovAdminGate({ children }: { children: ReactNode }) {
  const t = useTranslations('moovAdmin');
  const tCommon = useTranslations('common');
  const pathname = usePathname();
  const me = useQuery({ queryKey: ['auth', 'me'], queryFn: () => api.get<StaffProfile>('/api/auth/me') });
  const signedOut = isApiError(me.error, 'UNAUTHENTICATED');

  useEffect(() => {
    if (signedOut) window.location.assign(`/login?next=${encodeURIComponent(window.location.href)}`);
  }, [signedOut]);

  if (me.isSuccess && me.data.platformRole === 'MOOV_ADMIN') {
    const items = NAV.map((item) => ({
      href: item.href,
      label: t(`nav.${item.label}`),
      icon: item.icon,
      // Danh sách trung tâm cũng sáng khi đang xem một trung tâm.
      active: item.href === '/moov-admin' ? pathname === '/moov-admin' || pathname.startsWith('/moov-admin/centers') : pathname.startsWith(item.href),
    }));
    return (
      <AppShell
        scope={
          <span className="flex items-center gap-2.5 font-semibold">
            <MoovMark />
            {t('product')}
          </span>
        }
        mobileTitle={
          <>
            <MoovMark />
            {t('product')}
          </>
        }
        navLabel={t('nav.label')}
        menuLabels={{ open: t('nav.menu'), close: t('nav.close') }}
        items={items}
        footer={<AccountRow onSignOut={() => signOutTo('/login')} />}
      >
        {children}
      </AppShell>
    );
  }

  return (
    <main className="mx-auto flex min-h-dvh w-full max-w-[420px] flex-col justify-center gap-4 px-4">
      {me.isPending || signedOut ? (
        <p className="text-sm text-muted">{tCommon('loading')}</p>
      ) : me.isSuccess ? (
        <>
          <h1 className="text-2xl leading-8 font-semibold">{t('gate.forbiddenTitle')}</h1>
          <p>{t('gate.forbiddenBody')}</p>
          <Button variant="primary" className="self-start" onClick={() => signOutTo(`/login?next=${encodeURIComponent(window.location.href)}`)}>
            {t('gate.switchAccount')}
          </Button>
        </>
      ) : (
        <>
          <Notice tone="error">{t('gate.loadFailed')}</Notice>
          <Button className="self-start" onClick={() => me.refetch()}>
            {tCommon('retry')}
          </Button>
        </>
      )}
    </main>
  );
}
