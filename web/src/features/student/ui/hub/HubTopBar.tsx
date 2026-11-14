'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useStudentMe } from '../useStudentMe';
import { CenterSwitcher } from './CenterSwitcher';
import { HomeIcon, MapIcon, TrophyIcon } from './icons';
import { useStudentProgress } from './queries';
import { FOCUS } from './styles';
import { StudentAvatar } from './StudentAvatar';

/** Thanh trên của các màn chính (V1-01 máy tính, V3-07 điện thoại). Chưa đăng nhập thì chỉ có tên trung tâm. */
export function HubTopBar({ slug, name, logoUrl }: { slug: string; name: string; logoUrl: string | null }) {
  const t = useTranslations('student.hub');
  const me = useStudentMe();
  const signedIn = !!me.data;

  return (
    <header className="sticky top-0 z-30 border-b-2 border-site-lift bg-white pt-[env(safe-area-inset-top)]">
      <div className="mx-auto flex h-16 w-full max-w-[1440px] items-center gap-3 px-4 sm:px-7 lg:h-[76px] lg:gap-6">
        <CenterSwitcher slug={slug} name={name} logoUrl={logoUrl} signedIn={signedIn} />
        {signedIn ? (
          <>
            <nav aria-label={t('nav')} className="hidden flex-1 items-center gap-1 lg:flex">
              <HubNavLinks />
            </nav>
            <div className="ml-auto flex items-center gap-2 lg:ml-0">
              <StatChips />
              <Link href="/me" aria-label={t('me')} className={`rounded-full ${FOCUS}`}>
                <StudentAvatar size={44} />
              </Link>
            </div>
          </>
        ) : null}
      </div>
    </header>
  );
}

function HubNavLinks() {
  const t = useTranslations('student.hub');
  const pathname = usePathname();
  // Chỉ hiện khi đã biết trung tâm bật bảng xếp hạng (đang tải hay lỗi thì chưa): không hiện rồi rút đi ở trung tâm tắt.
  // Mở thẳng đường dẫn ở trung tâm tắt thì api trả `enabled: false` và màn báo đã tắt.
  const showLeaderboard = useStudentProgress().data?.leaderboardEnabled === true;
  const item = (active: boolean) =>
    `flex h-11 items-center gap-2 rounded-xl border-b-[3px] px-3.5 font-display text-[15px] font-semibold transition-colors duration-150 ${FOCUS} ${
      active ? 'border-site-cyan bg-site-cyan-soft text-site-ink' : 'border-transparent text-site-text-2 hover:bg-site-paper'
    }`;
  return (
    <>
      <Link href="/" aria-current={pathname === '/' ? 'page' : undefined} className={item(pathname === '/')}>
        <HomeIcon size={18} />
        {t('home')}
      </Link>
      <Link href="/map" className={item(false)}>
        <MapIcon size={18} />
        {t('map')}
      </Link>
      {showLeaderboard ? (
        <Link href="/leaderboard" aria-current={pathname === '/leaderboard' ? 'page' : undefined} className={item(pathname === '/leaderboard')}>
          <TrophyIcon size={18} />
          {t('leaderboard')}
        </Link>
      ) : null}
    </>
  );
}

/** Chuỗi ngày và tổng XP (`GET /api/student/progress`). Chưa tải xong thì không hiện số (không hiện 0 giả). */
export function StatChips() {
  const t = useTranslations('student.hub');
  const format = useFormatter();
  const progress = useStudentProgress();
  if (!progress.data) return null;
  const chip = 'flex h-11 items-center gap-1.5 rounded-xl border-2 border-site-lift bg-site-paper-2 pr-3 pl-1.5 font-display text-[15px] font-bold text-site-ink';
  return (
    <>
      <span className={chip} title={t('streakTitle')}>
        <img src="/site/badge-streak.webp" alt="" width={30} height={30} className="size-[30px]" />
        <span className="num">{format.number(progress.data.streak ?? 0)}</span>
        <span className="sr-only">{t('streakLabel')}</span>
      </span>
      <span className={chip} title={t('xpTitle')}>
        <img src="/site/icon-energy.webp" alt="" width={30} height={30} className="size-[30px]" />
        <span className="num">{format.number(progress.data.xp ?? 0)}</span>
        <span className="sr-only">{t('xpLabel')}</span>
      </span>
    </>
  );
}
