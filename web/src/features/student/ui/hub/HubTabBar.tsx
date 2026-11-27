'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';
import { useStudentMe } from '../useStudentMe';
import { QuestBadge } from './HubTopBar';
import { HomeIcon, MapIcon, QuestIcon, TrophyIcon } from './icons';
import { useStudentProgress } from './queries';
import { StudentAvatar } from './StudentAvatar';

/** Thanh dưới trên điện thoại và tablet (V3-07): Trang chủ, Bản đồ, Xếp hạng (chỉ khi trung tâm bật), Em. Máy tính dùng thanh trên. Chỉ hiện khi đã đăng nhập. */
export function HubTabBar() {
  const t = useTranslations('student.hub');
  const me = useStudentMe();
  const pathname = usePathname();
  const progress = useStudentProgress();
  if (!me.data) return null;

  return (
    <nav aria-label={t('nav')} className="fixed inset-x-0 bottom-0 z-30 border-t-2 border-site-lift bg-white pb-[env(safe-area-inset-bottom)] lg:hidden">
      <ul className="mx-auto flex h-[72px] max-w-xl items-stretch justify-around px-2">
        {/* Chờ biết trung tâm có bật bảng xếp hạng rồi mới vẽ các mục: vẽ 4 mục rồi rút còn 3 làm các mục nhảy chỗ dưới ngón tay. */}
        {progress.isPending ? null : (
          <>
            <Tab href="/" active={pathname === '/'} label={t('home')} icon={<HomeIcon size={24} />} />
            <Tab href="/map" active={false} label={t('map')} icon={<MapIcon size={24} />} />
            <Tab href="/quests" active={pathname === '/quests'} label={t('quests')} icon={<QuestIcon size={24} />} badge={<QuestBadge />} />
            {progress.data?.leaderboardEnabled === true ? (
              <Tab href="/leaderboard" active={pathname === '/leaderboard'} label={t('leaderboard')} icon={<TrophyIcon size={24} />} />
            ) : null}
            <Tab href="/me" active={pathname === '/me' || pathname === '/profile'} label={t('me')} icon={<StudentAvatar size={28} />} />
          </>
        )}
      </ul>
    </nav>
  );
}

function Tab({ href, active, label, icon, badge }: { href: string; active: boolean; label: string; icon: ReactNode; badge?: ReactNode }) {
  return (
    <li className="flex flex-1">
      <Link
        href={href}
        aria-current={active ? 'page' : undefined}
        className={`m-1 flex flex-1 touch-manipulation flex-col items-center justify-center gap-0.5 rounded-2xl font-display text-xs font-semibold focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${
          active ? 'bg-site-cyan-soft text-site-ink' : 'text-site-text-2'
        }`}
      >
        <span className="relative">
          {icon}
          {badge ? <span className="absolute -top-1.5 -right-2.5">{badge}</span> : null}
        </span>
        {label}
      </Link>
    </li>
  );
}
