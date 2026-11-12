'use client';

import { useTranslations } from 'next-intl';
import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';
import { AccountRow } from '@/features/auth/ui/AccountRow';
import { signOutTo } from '@/features/auth/ui/signOut';
import { platformUrl } from '@/shared/urls';
import { AppShell } from '@/shared/ui/AppShell';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';
import { BookIcon, BrushIcon, HomeIcon, ImageIcon, ListIcon, TicketIcon, UsersIcon } from '@/shared/ui/icons';
import { useAdminSession, type CenterRole } from './AdminContext';

/** Mỗi mục là một màn hình riêng. `minRole`: vai trò thấp nhất thấy mục này (api vẫn kiểm tra lại). */
type NavItem = { href: string; label: 'overview' | 'courses' | 'media' | 'codes' | 'teachers' | 'branding' | 'directory'; icon: () => ReactNode; minRole: CenterRole };

const NAV: NavItem[] = [
  { href: '/admin', label: 'overview', icon: HomeIcon, minRole: 'TEACHER' },
  { href: '/admin/courses', label: 'courses', icon: BookIcon, minRole: 'TEACHER' },
  { href: '/admin/media', label: 'media', icon: ImageIcon, minRole: 'TEACHER' },
  { href: '/admin/codes', label: 'codes', icon: TicketIcon, minRole: 'TEACHER' },
  { href: '/admin/teachers', label: 'teachers', icon: UsersIcon, minRole: 'OWNER' },
  { href: '/admin/branding', label: 'branding', icon: BrushIcon, minRole: 'OWNER' },
  { href: '/admin/directory', label: 'directory', icon: ListIcon, minRole: 'OWNER' },
];

const RANK: Record<CenterRole, number> = { TEACHER: 0, OWNER: 1 };

/** Khung khu quản trị trung tâm: đầu sidebar là logo và tên app của trung tâm, cùng vai trò của người đang đăng nhập. */
export function AdminShell({ children }: { children: ReactNode }) {
  const t = useTranslations('centerAdmin');
  const session = useAdminSession();
  const pathname = usePathname();
  const items = NAV.filter((item) => RANK[session.role] >= RANK[item.minRole]).map((item) => ({
    href: item.href,
    label: t(`nav.${item.label}`),
    icon: item.icon,
    // Trang con (/admin/codes/<lô>) vẫn sáng mục cha, trừ Tổng quan: /admin là tiền tố của mọi trang.
    active: pathname === item.href || pathname.endsWith(item.href) || (item.href !== '/admin' && pathname.includes(`${item.href}/`)),
  }));

  return (
    <AppShell
      scope={
        <span className="flex items-center gap-2.5">
          <CenterAvatar name={session.name} logoUrl={session.logoUrl} />
          <span className="min-w-0">
            <span className="block truncate font-semibold">{session.name}</span>
            <span className="block truncate text-xs text-muted">{t(`role.${session.role}`)}</span>
          </span>
        </span>
      }
      mobileTitle={
        <>
          <CenterAvatar name={session.name} logoUrl={session.logoUrl} size={28} />
          <span className="truncate">{session.name}</span>
        </>
      }
      navLabel={t('nav.label')}
      menuLabels={{ open: t('nav.menu'), close: t('nav.close') }}
      items={items}
      footer={<AccountRow onSignOut={() => signOutTo(platformUrl(window.location.origin, '/login'))} />}
    >
      {children}
    </AppShell>
  );
}
