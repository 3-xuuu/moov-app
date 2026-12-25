'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { AskParentsDialog } from '../ai/AskParentsDialog';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useState, type ReactNode } from 'react';
import { useAiStatus } from '../ai/ai';
import { shown, type AppLayout } from '@/shared/appLayout';
import { useStudentBrand } from '../brandContext';
import { useStudentMe } from '../useStudentMe';
import { CenterBrand } from './CenterBrand';
import { BellIcon, ClipboardIcon, HomeIcon, MapIcon, QuestIcon, SwordsIcon, TrophyIcon } from './icons';
import { useUnreadCount } from './notifications';
import { useStudentProgress } from './queries';
import { claimableCount, useStudentQuests } from './quests';
import { FOCUS } from './styles';
import { StudentAvatar } from './StudentAvatar';

/** Thanh trên của các màn chính (V1-01 máy tính, V3-07 điện thoại). Chưa đăng nhập thì chỉ có logo trung tâm. */
export function HubTopBar({ name, logoUrl }: { slug?: string; name: string; logoUrl: string | null }) {
  const t = useTranslations('student.hub');
  const me = useStudentMe();
  const pathname = usePathname();
  // Chế độ phụ huynh (C6): thanh trên chỉ có logo trung tâm, không nav hay chip của em (người dùng là bố mẹ).
  const signedIn = !!me.data && !(pathname === '/parent' || pathname.startsWith('/parent/'));

  return (
    <header className="sticky top-0 z-30 border-b-2 border-site-lift bg-white pt-[env(safe-area-inset-top)]">
      <div className="mx-auto flex h-16 w-full max-w-[1440px] items-center gap-3 px-4 sm:px-7 lg:h-[76px] xl:gap-6">
        <CenterBrand name={name} logoUrl={logoUrl} />
        {signedIn ? (
          <>
            <nav aria-label={t('nav')} className="hidden flex-1 items-center gap-1 lg:flex">
              <HubNavLinks />
            </nav>
            <div className="ml-auto flex shrink-0 items-center gap-2 lg:ml-0">
              {/* Điện thoại (Figma V3-07) chỉ có chuỗi ngày, năng lượng và avatar; chuông nằm ở menu "Em", avatar mang chấm chưa đọc. */}
              <span className="max-sm:hidden">
                <NotificationBell />
              </span>
              <StatChips />
              <Link href="/me" aria-label={t('me')} className={`relative rounded-full ${FOCUS}`}>
                <StudentAvatar size={48} showLevel hangFrame />
                <UnreadDot className="sm:hidden" />
              </Link>
            </div>
          </>
        ) : null}
      </div>
    </header>
  );
}

/** Mục trung tâm ẩn hay xếp lại được ở thanh trên (U6). Thanh này chật nên chỉ có hai; các mục khác của menu nằm ở màn Em. */
export function topItems(layout: AppLayout): ('exams' | 'arena')[] {
  return shown(layout.menu).filter((code) => code === 'exams' || code === 'arena');
}

function HubNavLinks() {
  const t = useTranslations('student.hub');
  const pathname = usePathname();
  const { layout } = useStudentBrand();
  // Chỉ hiện khi đã biết trung tâm bật bảng xếp hạng (đang tải hay lỗi thì chưa): không hiện rồi rút đi ở trung tâm tắt.
  // Mở thẳng đường dẫn ở trung tâm tắt thì api trả `enabled: false` và màn báo đã tắt.
  const showLeaderboard = useStudentProgress().data?.leaderboardEnabled === true;
  // Sáu mục (kể cả Xếp hạng) cộng bốn chip chật hơn bề ngang thanh trên, nên chữ từng bị bẻ dòng ("Trang / chủ"). Mục không bao giờ xuống dòng
  // (`whitespace-nowrap shrink-0`, chữ 14px). Dưới xl dùng đệm hẹp và ẩn cấp, AI Credit (xem `StatChips`); icon chỉ hiện từ 2xl (1536px).
  // Thêm mục nav thì đo lại, đừng chỉ nhìn một cỡ màn.
  const item = (active: boolean) =>
    `flex h-11 shrink-0 items-center gap-1.5 rounded-xl border-b-[3px] px-1.5 font-display text-sm font-semibold whitespace-nowrap transition-colors duration-150 xl:px-2.5 ${FOCUS} ${
      active ? 'border-site-cyan bg-site-cyan-soft text-site-ink' : 'border-transparent text-site-text-2 hover:bg-site-paper'
    }`;
  return (
    <>
      <Link href="/" aria-current={pathname === '/' ? 'page' : undefined} className={item(pathname === '/')}>
        <NavIcon>
          <HomeIcon size={18} />
        </NavIcon>
        {t('home')}
      </Link>
      <Link href="/map" className={item(false)}>
        <NavIcon>
          <MapIcon size={18} />
        </NavIcon>
        {t('map')}
      </Link>
      <Link href="/quests" aria-current={pathname === '/quests' ? 'page' : undefined} className={item(pathname === '/quests')}>
        <NavIcon>
          <QuestIcon size={18} />
        </NavIcon>
        {t('quests')}
        <QuestBadge />
      </Link>
      {showLeaderboard ? (
        <Link href="/leaderboard" aria-current={pathname === '/leaderboard' ? 'page' : undefined} className={item(pathname === '/leaderboard')}>
          <NavIcon>
            <TrophyIcon size={18} />
          </NavIcon>
          {t('leaderboard')}
        </Link>
      ) : null}
      {topItems(layout).map((code) => {
        const Icon = code === 'exams' ? ClipboardIcon : SwordsIcon;
        return (
          <Link key={code} href={`/${code}`} aria-current={pathname === `/${code}` ? 'page' : undefined} className={item(pathname === `/${code}`)}>
            <NavIcon>
              <Icon size={18} />
            </NavIcon>
            {t(code)}
          </Link>
        );
      })}
    </>
  );
}

/** Icon của mục nav: chỉ hiện từ 2xl. `contents` để icon vẫn là con trực tiếp của link (cùng `gap-2`), không thêm hộp. */
function NavIcon({ children }: { children: ReactNode }) {
  return <span className="hidden 2xl:contents">{children}</span>;
}

/** Chuông thông báo (V2-06): chấm cam kèm số chưa đọc. Chưa tải được số thì vẫn là liên kết, chỉ không có chấm (không hiện 0 giả). */
export function NotificationBell() {
  const t = useTranslations('student.notifications');
  const unread = useUnreadCount().data ?? 0;
  return (
    <Link href="/notifications" aria-label={unread > 0 ? t('bellUnread', { count: unread }) : t('bell')} className={`relative grid size-11 shrink-0 place-items-center rounded-xl border-2 border-site-lift bg-site-paper-2 text-site-ink ${FOCUS}`}>
      <BellIcon size={20} />
      {unread > 0 ? (
        <span aria-hidden="true" className="num absolute -top-1.5 -right-1.5 grid min-w-5 place-items-center rounded-full bg-site-orange px-1 font-display text-xs font-bold text-site-night">
          {unread > 9 ? '9+' : unread}
        </span>
      ) : null}
    </Link>
  );
}

/** Chấm cam chưa đọc trên avatar (chỉ điện thoại, nơi chuông bị ẩn). Không có thông báo chưa đọc thì không hiện. */
function UnreadDot({ className = '' }: { className?: string }) {
  const unread = useUnreadCount().data ?? 0;
  if (unread === 0) return null;
  return <span aria-hidden="true" className={`absolute top-0 right-0 size-3.5 rounded-full border-2 border-white bg-site-orange ${className}`} />;
}

/** Số phần thưởng đang chờ nhận (nhiệm vụ đã đủ, rương): chấm cam cạnh mục Nhiệm vụ. Không có gì chờ thì không hiện. */
export function QuestBadge() {
  const t = useTranslations('student.quests');
  const count = claimableCount(useStudentQuests().data);
  if (count === 0) return null;
  return (
    <span className="num grid size-5 place-items-center rounded-full bg-site-orange font-display text-xs font-bold text-site-night" title={t('waiting', { count })}>
      {count}
      <span className="sr-only">{t('waiting', { count })}</span>
    </span>
  );
}

/**
 * Chuỗi ngày, cấp và năng lượng (V2-01 thanh trên: năng lượng là tiền ảo, kiếm ở nhiệm vụ và rương). Điểm kinh nghiệm (XP)
 * quyết định cấp và nằm ở tên chip cấp. Chưa tải xong thì không hiện số (không hiện 0 giả); em chưa có khoá nào thì api không có
 * số dư năng lượng nên chip đó ẩn. Điện thoại (Figma V3-07) chỉ giữ chuỗi ngày và năng lượng; cấp và AI Credit hiện từ màn rộng
 * hơn (cấp có ở Hồ sơ, AI Credit ở chế độ phụ huynh) để thanh trên không chật. Ở 1024 đến 1279px thanh trên có cả sáu mục nav nên hai chip đó
 * ẩn lại (`lg:max-xl:hidden`), nếu không chỗ cho nav và tên trung tâm không đủ.
 */
export function StatChips({ compact = false }: { compact?: boolean } = {}) {
  const t = useTranslations('student.hub');
  const tAi = useTranslations('student.ai');
  const [askOpen, setAskOpen] = useState(false);
  const format = useFormatter();
  const progress = useStudentProgress();
  const quests = useStudentQuests();
  const ai = useAiStatus();
  if (!progress.data) return null;
  const chip = 'flex h-11 shrink-0 items-center gap-1.5 rounded-xl border-2 border-site-lift bg-site-paper-2 pr-3 pl-1.5 font-display text-[15px] font-bold whitespace-nowrap text-site-ink';
  const energy = quests.data?.energyBalance;
  // Điện thoại trong khung game (GameFrame): chỉ năng lượng, để ribbon tiêu đề còn chỗ.
  if (compact) {
    return energy === undefined ? null : (
      <Link href="/quests" className={`${chip} ${FOCUS}`} title={t('energyTitle')}>
        <img src="/site/icon-energy.webp" alt="" width={30} height={30} className="size-[30px]" />
        <span className="num">{format.number(energy)}</span>
        <span className="sr-only">{t('energyLabel')}</span>
      </Link>
    );
  }
  return (
    <>
      <Link href="/profile" className={`${chip} ${FOCUS}`} title={t('streakTitle')}>
        <img src="/site/badge-streak.webp" alt="" width={30} height={30} className="size-[30px]" />
        <span className="num">{format.number(progress.data.streak ?? 0)}</span>
        <span className="sr-only">{t('streakLabel')}</span>
      </Link>
      <Link href="/profile" className={`${chip} max-sm:hidden lg:max-xl:hidden ${FOCUS}`} title={t('levelTitle', { xp: format.number(progress.data.xp ?? 0) })}>
        <img src="/site/icon-star.webp" alt="" width={30} height={30} className="size-[30px]" />
        <span className="num">{format.number(progress.data.level ?? 1)}</span>
        <span className="sr-only">{t('levelLabel', { xp: format.number(progress.data.xp ?? 0) })}</span>
      </Link>
      {energy !== undefined ? (
        <Link href="/quests" className={`${chip} ${FOCUS}`} title={t('energyTitle')}>
          <img src="/site/icon-energy.webp" alt="" width={30} height={30} className="size-[30px]" />
          <span className="num">{format.number(energy)}</span>
          <span className="sr-only">{t('energyLabel')}</span>
        </Link>
      ) : null}
      {/* Kim cương chỉ hiện khi AI bật và phụ huynh cho dùng; tiền là của bố mẹ nên chip dẫn tới chế độ phụ huynh (nạp ở đó) và nút "+" mở hộp "Xin bố mẹ". */}
      {ai.data?.enabled && ai.data.parentAllowed ? (
        <div className="flex shrink-0 items-center gap-1 max-sm:hidden lg:max-xl:hidden">
          <Link href="/parent" className={`${chip} ${FOCUS}`} title={t('aiCreditTitle')}>
            <img src="/site/icon-gem.webp" alt="" width={30} height={30} className="size-[30px]" />
            <span className="num">{format.number(ai.data.balance ?? 0)}</span>
            <span className="sr-only">{t('aiCreditLabel')}</span>
          </Link>
          <button type="button" onClick={() => setAskOpen(true)} aria-label={tAi('plus')} title={tAi('plus')} className={`grid size-11 place-items-center rounded-xl border-2 border-site-lift bg-site-orange font-display text-xl leading-none font-bold text-site-night ${FOCUS}`}>
            +
          </button>
        </div>
      ) : null}
      {/* Ngoài khung `max-sm:hidden`: hộp modal trong một khung display:none sẽ khoá cả trang mà không thấy gì khi cửa sổ co lại. */}
      {ai.data?.enabled && ai.data.parentAllowed ? <AskParentsDialog open={askOpen} onClose={() => setAskOpen(false)} /> : null}
    </>
  );
}
