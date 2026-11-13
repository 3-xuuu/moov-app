'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';
import { useStudentMe } from '../useStudentMe';
import { HomeIcon, MapIcon } from './icons';
import { mapCourseId, useStudentHome } from './queries';
import { StudentAvatar } from './StudentAvatar';

/** Thanh dưới trên điện thoại và tablet (V3-07): Trang chủ, Bản đồ, Em. Máy tính dùng thanh trên. Chỉ hiện khi đã đăng nhập. */
export function HubTabBar() {
  const t = useTranslations('student.hub');
  const me = useStudentMe();
  const pathname = usePathname();
  const home = useStudentHome();
  if (!me.data) return null;
  const mapId = mapCourseId(home.data);

  return (
    <nav aria-label={t('nav')} className="fixed inset-x-0 bottom-0 z-30 border-t-2 border-site-lift bg-white pb-[env(safe-area-inset-bottom)] lg:hidden">
      <ul className="mx-auto flex h-[72px] max-w-xl items-stretch justify-around px-2">
        <Tab href="/" active={pathname === '/'} label={t('home')} icon={<HomeIcon size={24} />} />
        {mapId ? <Tab href={`/courses/${mapId}`} active={false} label={t('map')} icon={<MapIcon size={24} />} /> : null}
        <Tab href="/me" active={pathname === '/me'} label={t('me')} icon={<StudentAvatar size={28} />} />
      </ul>
    </nav>
  );
}

function Tab({ href, active, label, icon }: { href: string; active: boolean; label: string; icon: ReactNode }) {
  return (
    <li className="flex flex-1">
      <Link
        href={href}
        aria-current={active ? 'page' : undefined}
        className={`m-1 flex flex-1 touch-manipulation flex-col items-center justify-center gap-0.5 rounded-2xl font-display text-xs font-semibold focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${
          active ? 'bg-site-cyan-soft text-site-ink' : 'text-site-text-2'
        }`}
      >
        {icon}
        {label}
      </Link>
    </li>
  );
}
