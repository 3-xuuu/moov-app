'use client';

import { useQuery } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';
import { AccountRow } from '@/features/auth/ui/AccountRow';
import { signOutTo } from '@/features/auth/ui/signOut';
import { useLoginRedirect } from '@/features/auth/ui/useLoginRedirect';
import { InboxBell } from '@/features/inbox/ui/InboxBell';
import { INBOX_PAGE, useUnreadCount } from '@/features/inbox/useInbox';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { loginUrl } from '@/shared/urls';
import { AppShell } from '@/shared/ui/AppShell';
import { ErrorScreen } from '@/shared/ui/ErrorScreen';
import { LocaleSelect } from '@/shared/ui/LocaleSelect';
import { ChartIcon, HomeIcon, LibraryIcon, ListIcon, MailIcon, PrinterIcon, ReceiptIcon, PlanetIcon, SettingsIcon, ShieldIcon, SwordsIcon, TicketIcon } from '@/shared/ui/icons';
import { FailureScreen } from '@/shared/ui/RouteErrorScreen';

type StaffProfile = components['schemas']['StaffProfile'];

const NAV = [
  { href: '/moov-admin', label: 'overview', icon: ChartIcon },
  { href: '/moov-admin/centers', label: 'centers', icon: HomeIcon },
  { href: '/moov-admin/topups', label: 'topups', icon: ReceiptIcon },
  { href: '/moov-admin/promo-codes', label: 'promoCodes', icon: TicketIcon },
  { href: '/moov-admin/invoices', label: 'invoices', icon: PrinterIcon },
  { href: '/moov-admin/announcements', label: 'announcements', icon: MailIcon },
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
  const tError = useTranslations('errorScreen');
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
        bell={(place) => <MoovBell place={place} />}
        fallbackTitle={pathname === INBOX_PAGE.moov ? t('inbox.title') : undefined}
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

  if (me.isPending || signedOut) {
    return (
      <main className="mx-auto flex min-h-dvh w-full max-w-[420px] flex-col justify-center px-4">
        <p className="text-sm text-muted">{tCommon('loading')}</p>
      </main>
    );
  }

  if (me.isSuccess) {
    return (
      <ErrorScreen
        skin="admin"
        kind="forbidden"
        title={t('gate.forbiddenTitle')}
        body={t('gate.forbiddenBody')}
        code={tError('code', { code: '403' })}
        action={{ label: t('gate.switchAccount'), onClick: () => signOutTo(loginUrl(window.location.href, false)) }}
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

/** Component riêng để chỉ hỏi số chưa đọc khi đã chắc là Moov admin (cổng còn đang kiểm tra thì chưa gọi). */
function MoovBell({ place }: { place: 'phone' | 'desktop' }) {
  const unread = useUnreadCount('moov');
  return <InboxBell area="moov" place={place} unread={unread} />;
}
