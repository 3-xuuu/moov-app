'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';
import { AccountRow } from '@/features/auth/ui/AccountRow';
import { signOutTo } from '@/features/auth/ui/signOut';
import { useLoginRedirect } from '@/features/auth/ui/useLoginRedirect';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { loginUrl } from '@/shared/urls';
import { AppShell } from '@/shared/ui/AppShell';
import { Button } from '@/shared/ui/Button';
import { LocaleSelect } from '@/shared/ui/LocaleSelect';
import { ChartIcon, HomeIcon, LibraryIcon, ListIcon, PrinterIcon, ReceiptIcon, PlanetIcon, SettingsIcon, ShieldIcon, SwordsIcon, TicketIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';

type StaffProfile = components['schemas']['StaffProfile'];

const NAV = [
  { href: '/moov-admin', label: 'overview', icon: ChartIcon },
  { href: '/moov-admin/centers', label: 'centers', icon: HomeIcon },
  { href: '/moov-admin/topups', label: 'topups', icon: ReceiptIcon },
  { href: '/moov-admin/promo-codes', label: 'promoCodes', icon: TicketIcon },
  { href: '/moov-admin/invoices', label: 'invoices', icon: PrinterIcon },
  { href: '/moov-admin/templates', label: 'templates', icon: LibraryIcon },
  { href: '/moov-admin/worlds', label: 'worlds', icon: PlanetIcon },
  { href: '/moov-admin/arena', label: 'arena', icon: SwordsIcon },
  { href: '/moov-admin/settings', label: 'settings', icon: SettingsIcon },
  { href: '/moov-admin/limits', label: 'limits', icon: ShieldIcon },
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

  useLoginRedirect(signedOut, false);

  if (me.isSuccess && me.data.platformRole === 'MOOV_ADMIN') {
    const items = NAV.map((item) => ({
      href: item.href,
      label: t(`nav.${item.label}`),
      icon: item.icon,
      // Tổng quan chỉ sáng ở đúng trang của nó; mục khác sáng cả ở trang con (Trung tâm khi xem một trung tâm).
      active: item.href === '/moov-admin' ? pathname === '/moov-admin' : pathname.startsWith(item.href),
    }));
    return (
      <AppShell
        product={{ name: 'Moov App', area: t('area') }}
        navLabel={t('nav.label')}
        menuLabels={{ open: t('nav.menu'), close: t('nav.close') }}
        items={items}
        topRight={
          <>
            <LocaleSelect />
            <span className="rounded-full bg-accent-soft px-2.5 py-1 text-xs font-semibold text-accent-ink">{t('product')}</span>
          </>
        }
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
          <Button variant="primary" className="self-start" onClick={() => signOutTo(loginUrl(window.location.href, false))}>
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
