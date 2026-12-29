'use client';

import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';
import { AccountRow } from '@/features/auth/ui/AccountRow';
import { InboxBell } from '@/features/inbox/ui/InboxBell';
import { INBOX_PAGE, useUnreadCount } from '@/features/inbox/useInbox';
import { signOutTo } from '@/features/auth/ui/signOut';
import { platformUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { AppShell } from '@/shared/ui/AppShell';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { LocaleSelect } from '@/shared/ui/LocaleSelect';
import { BookIcon, BrushIcon, ChartIcon, ChevronDownIcon, GlobeIcon, HomeIcon, ImageIcon, LibraryIcon, ListIcon, MailIcon, StageIcon, StudentIcon, ReceiptIcon, TicketIcon, UsersIcon, WalletIcon } from '@/shared/ui/icons';
import { useAdminSession, type CenterRole } from './AdminContext';
import { useIssueOptions } from './issueOptions';

/** Mỗi mục là một màn hình riêng. `minRole`: vai trò thấp nhất thấy mục này (api vẫn kiểm tra lại). */
/** `centersOnly`: không hiện ở trung tâm MOOV (mẫu khoá học do Moov admin soạn ở khu Moov admin, trung tâm MOOV không dùng mẫu). */
type NavItem = {
  href: string;
  label: 'overview' | 'courses' | 'templates' | 'media' | 'codes' | 'students' | 'writings' | 'capstones' | 'certificates' | 'teachers' | 'wallet' | 'branding' | 'directory' | 'worlds' | 'showcase' | 'shop' | 'revenue' | 'announcements';
  icon: () => ReactNode;
  minRole: CenterRole;
  centersOnly?: boolean;
};

const NAV: NavItem[] = [
  { href: '/admin', label: 'overview', icon: HomeIcon, minRole: 'TEACHER' },
  { href: '/admin/courses', label: 'courses', icon: BookIcon, minRole: 'TEACHER' },
  { href: '/admin/templates', label: 'templates', icon: LibraryIcon, minRole: 'TEACHER', centersOnly: true },
  { href: '/admin/worlds', label: 'worlds', icon: GlobeIcon, minRole: 'TEACHER', centersOnly: true },
  { href: '/admin/codes', label: 'codes', icon: TicketIcon, minRole: 'TEACHER' },
  { href: '/admin/students', label: 'students', icon: StudentIcon, minRole: 'TEACHER', centersOnly: true },
  // Trung tâm MOOV không có học sinh (api 404).
  { href: '/admin/announcements', label: 'announcements', icon: MailIcon, minRole: 'TEACHER', centersOnly: true },
  { href: '/admin/showcase', label: 'showcase', icon: StageIcon, minRole: 'TEACHER' },
  { href: '/admin/exam-writings', label: 'writings', icon: ListIcon, minRole: 'TEACHER', centersOnly: true },
  { href: '/admin/capstones', label: 'capstones', icon: StageIcon, minRole: 'TEACHER', centersOnly: true },
  { href: '/admin/certificates', label: 'certificates', icon: ListIcon, minRole: 'OWNER', centersOnly: true },
  { href: '/admin/teachers', label: 'teachers', icon: UsersIcon, minRole: 'OWNER' },
  // Trung tâm MOOV không dùng credit (api 404 WALLET_NOT_FOUND).
  { href: '/admin/wallet', label: 'wallet', icon: WalletIcon, minRole: 'OWNER', centersOnly: true },
  // Cửa hàng khoá cho phụ huynh (Nhóm 11): tiền của phụ huynh về tài khoản của trung tâm, nên chỉ chủ trung tâm; trung tâm MOOV là kho giáo trình, không bán.
  { href: '/admin/shop', label: 'shop', icon: ReceiptIcon, minRole: 'OWNER', centersOnly: true },
  { href: '/admin/shop/revenue', label: 'revenue', icon: ChartIcon, minRole: 'OWNER', centersOnly: true },
  { href: '/admin/media', label: 'media', icon: ImageIcon, minRole: 'TEACHER' },
  { href: '/admin/branding', label: 'branding', icon: BrushIcon, minRole: 'OWNER' },
  { href: '/admin/directory', label: 'directory', icon: ListIcon, minRole: 'OWNER' },
];

const RANK: Record<CenterRole, number> = { TEACHER: 0, OWNER: 1 };

/**
 * Khung khu quản trị trung tâm (V5-01): sidebar navy với dấu Moov App, thanh trên có số credit (chỉ OWNER: api chỉ cho
 * OWNER xem số dư), trung tâm đang mở và vai trò. Thứ tự mục theo Figma.
 */
export function AdminShell({ children }: { children: ReactNode }) {
  const t = useTranslations('centerAdmin');
  const session = useAdminSession();
  const pathname = usePathname();
  const waiting = useWaiting(session.role === 'OWNER');
  const unread = useUnreadCount('center');
  const items = NAV.filter((item) => RANK[session.role] >= RANK[item.minRole] && !(item.centersOnly && session.isMoov)).map((item) => ({
    href: item.href,
    label: t(`nav.${item.label}`),
    icon: item.icon,
    badge: waiting[item.label],
    badgeLabel: waiting[item.label] ? t('nav.waiting', { n: waiting[item.label] ?? 0 }) : undefined,
    // Trang con (/admin/codes/<lô>) vẫn sáng mục cha, trừ Tổng quan: /admin là tiền tố của mọi trang.
    active: pathname.endsWith(item.href) || (item.href !== '/admin' && pathname.includes(`${item.href}/`) && !(item.label === 'shop' && pathname.endsWith('/admin/shop/revenue'))),
  }));

  return (
    <AppShell
      product={{ name: 'Moov App', area: t('area') }}
      navLabel={t('nav.label')}
      menuLabels={{ open: t('nav.menu'), close: t('nav.close') }}
      items={items}
      bell={(place) => <InboxBell area="center" place={place} unread={unread} />}
      fallbackTitle={pathname.endsWith(INBOX_PAGE.center) ? t('inbox.title') : undefined}
      topRight={
        <>
          <LocaleSelect />
          {session.role === 'OWNER' ? <CreditChip href={session.isMoov ? '/admin/codes' : '/admin/wallet'} /> : null}
          <CenterChip name={session.name} logoUrl={session.logoUrl} />
          <span className="rounded-full bg-accent-soft px-2.5 py-1 text-xs font-semibold text-accent-ink">{t(`role.${session.role}`)}</span>
        </>
      }
      footer={<AccountRow subtitle={t(`role.${session.role}`)} onSignOut={() => signOutTo(platformUrl(window.location.origin, '/login'))} />}
    >
      {children}
    </AppShell>
  );
}

/** Số đỏ ở menu: dự án chờ chấm (giáo viên trở lên) và yêu cầu chứng chỉ chờ duyệt (chủ trung tâm). Hỏi lại mỗi phút khi tab đang mở. */
function useWaiting(owner: boolean): Partial<Record<NavItem['label'], number>> {
  const projects = useQuery({
    queryKey: ['admin', 'capstones', 'waiting'],
    queryFn: () => api.get<components['schemas']['PageResponseCapstoneQueueItem']>('/api/admin/reports/capstones', { size: 1 }),
    staleTime: 30_000,
    refetchInterval: 60_000,
    retry: false,
  });
  const requests = useQuery({
    queryKey: ['admin', 'certificates', 'requests', 'waiting'],
    queryFn: () => api.get<components['schemas']['PageResponseCertificateRequestItem']>('/api/admin/certificates/requests', { size: 1 }),
    enabled: owner,
    staleTime: 30_000,
    refetchInterval: 60_000,
    retry: false,
  });
  return { capstones: projects.data?.total, certificates: requests.data?.total };
}

/** Số credit còn lại (`useIssueOptions`, chung với form tạo lô mã); bấm để mở Ví. */
function CreditChip({ href }: { href: string }) {
  const t = useTranslations('centerAdmin');
  const format = useFormatter();
  const options = useIssueOptions();
  if (!options.data) return null;
  return (
    <Link
      href={href}
      className="flex h-[38px] items-center gap-2 rounded-lg border border-site-orange-line bg-site-orange-soft px-3 text-[13px] text-site-orange-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
    >
      <WalletIcon />
      {t('credit')}
      <b className="num text-[15px]">{format.number(options.data.creditBalance ?? 0)}</b>
    </Link>
  );
}

/** Trung tâm đang mở; bấm để sang trang chọn trung tâm của tài khoản (trang Moov). */
function CenterChip({ name, logoUrl }: { name: string; logoUrl?: string | null }) {
  const t = useTranslations('centerAdmin');
  const origin = useOrigin();
  const href = origin ? platformUrl(origin, '/centers') : null;
  const body = (
    <>
      <CenterAvatar name={name} logoUrl={logoUrl} size={26} />
      <span className="max-w-48 truncate">{name}</span>
      <ChevronDownIcon />
    </>
  );
  const cls = 'flex h-[38px] items-center gap-2 rounded-lg border border-border bg-surface pr-2.5 pl-1.5 text-[13px] font-semibold text-ink';
  if (!href) return <span className={cls}>{body}</span>;
  return (
    <a href={href} aria-label={t('switchCenter', { name })} className={`${cls} hover:bg-raised focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary`}>
      {body}
    </a>
  );
}
