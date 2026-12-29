'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useFormatter, useTranslations } from 'next-intl';
import type { MenuItem } from '@/shared/appLayout';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useState, type ReactNode } from 'react';
import { AskParentsDialog } from '../ai/AskParentsDialog';
import { useAiStatus } from '../ai/ai';
import { useUnreadCount } from './notifications';
import { claimableCount, useStudentQuests } from './quests';
import { FOCUS } from './styles';
import { StudentAvatar } from './StudentAvatar';
import { useStudentBrand } from '../brandContext';

type Tile = { href: string; label: string; icon: string; badge?: ReactNode };

/**
 * HUD của màn game ở máy tính (Figma V2-01): thanh trắng trên cùng với ô icon 3D. Trái: Thách đấu, Luyện nói, Luyện viết, Từ vựng. Giữa: năng lượng, avatar có Lv, Kim cương (có nút "+" xin bố mẹ).
 * Phải: Xếp hạng, Nhiệm vụ, Sổ tay, Thông báo. Mục đang mở nổi lên viền xanh. Điện thoại không dùng HUD này (có thanh tab dưới và ribbon trên đầu).
 */
export function GameHud() {
  const t = useTranslations('student.game');
  const pathname = usePathname();
  const unread = useUnreadCount().data ?? 0;
  const claimable = claimableCount(useStudentQuests().data);
  const { hidden } = useStudentBrand().layout.menu;
  const has = (code: MenuItem) => !hidden.includes(code);
  const left: Tile[] = [
    ...(has('arena') ? [{ href: '/arena', label: t('arena'), icon: 'icon-challenge' }] : []),
    { href: '/practice', label: t('practice'), icon: 'icon-practice' },
    { href: '/practice/writing', label: t('writing'), icon: 'icon-writing' },
    ...(has('vocab') ? [{ href: '/vocab?filter=WRONG', label: t('vocab'), icon: 'icon-vocab' }] : []),
  ];
  const right: Tile[] = [
    { href: '/leaderboard', label: t('leaderboard'), icon: 'badge-trophy' },
    { href: '/quests', label: t('quests'), icon: 'icon-quests', badge: claimable > 0 ? <Count value={claimable} /> : null },
    ...(has('vocab') ? [{ href: '/vocab', label: t('notebook'), icon: 'icon-notebook' }] : []),
    { href: '/notifications', label: t('notifications'), icon: 'icon-bell', badge: unread > 0 ? <Count value={unread} /> : null },
  ];

  return (
    <header className="sticky top-0 z-30 hidden border-b-2 border-site-lift bg-white pt-[env(safe-area-inset-top)] lg:block">
      <nav aria-label={t('hud')} className="mx-auto flex h-[76px] w-full max-w-[1440px] items-center justify-between gap-2 px-4 xl:px-6">
        <ul className="flex items-center gap-1">
          {left.map((tile) => (
            <HudTile key={tile.href} tile={tile} active={isActive(pathname, tile.href)} />
          ))}
        </ul>
        <HudCenter />
        <ul className="flex items-center gap-1">
          {right.map((tile) => (
            <HudTile key={tile.href} tile={tile} active={isActive(pathname, tile.href)} />
          ))}
        </ul>
      </nav>
    </header>
  );
}

/** Ô đang mở khi đường dẫn khớp. Ô có ?query (Từ vựng: `/vocab?filter=WRONG`) không bao giờ "đang mở": nó cùng đường dẫn với Sổ tay, nên chỉ Sổ tay sáng và mang `aria-current`. */
function isActive(pathname: string, href: string): boolean {
  if (href.includes('?')) return false;
  return pathname === href || pathname.startsWith(`${href}/`);
}

function Count({ value }: { value: number }) {
  return (
    <span aria-hidden="true" className="num absolute -top-1 -right-1.5 grid min-w-5 place-items-center rounded-full bg-site-orange px-1 font-display text-xs font-bold text-white">
      {value > 9 ? '9+' : value}
    </span>
  );
}

function HudTile({ tile, active }: { tile: Tile; active: boolean }) {
  return (
    <li>
      <Link
        href={tile.href}
        aria-current={active ? 'page' : undefined}
        className={`flex h-14 items-center gap-2 rounded-2xl border-b-[3px] px-2.5 font-display text-[15px] font-bold whitespace-nowrap transition-colors ${FOCUS} ${
          active ? 'border-site-cyan bg-site-cyan-soft text-site-ink' : 'border-transparent text-site-ink hover:bg-site-paper'
        }`}
      >
        <span className="relative">
          <img src={`/site/${tile.icon}.${tile.icon === 'icon-practice' ? 'svg' : 'webp'}`} alt="" width={36} height={36} className="size-9 object-contain" />
          {tile.badge}
        </span>
        {tile.label}
      </Link>
    </li>
  );
}

/** Giữa HUD: năng lượng, avatar (Lv và vòng tiến độ, dẫn tới hồ sơ), Kim cương (chỉ khi AI bật và phụ huynh cho dùng; "+" xin bố mẹ). */
function HudCenter() {
  const t = useTranslations('student.hub');
  const tAi = useTranslations('student.ai');
  const format = useFormatter();
  const quests = useStudentQuests();
  const ai = useAiStatus();
  const [askOpen, setAskOpen] = useState(false);
  const energy = quests.data?.energyBalance;
  const showAi = !!ai.data?.enabled && !!ai.data.parentAllowed;
  const chip = 'flex h-12 items-center gap-2 rounded-2xl bg-site-paper-2 px-3 font-display text-ink';
  return (
    <div className="flex items-center gap-3">
      {energy !== undefined ? (
        <Link href="/quests" aria-label={`${format.number(energy)} ${t('energyLabel')}`} className={`${chip} ${FOCUS}`} title={t('energyTitle')}>
          <img src="/site/icon-energy.webp" alt="" width={32} height={32} className="size-8" />
          <span className="flex flex-col leading-tight">
            <span className="text-[11px] font-semibold whitespace-nowrap text-site-muted first-letter:uppercase">{t('energyLabel')}</span>
            <span className="num text-lg font-bold text-site-ink">{format.number(energy)}</span>
          </span>
        </Link>
      ) : null}
      <Link href="/profile" aria-label={t('me')} className={`rounded-full ${FOCUS}`}>
        <StudentAvatar size={48} showLevel />
      </Link>
      {showAi ? (
        <div className="relative">
          <Link href="/parent" aria-label={`${format.number(ai.data?.balance ?? 0)} ${t('aiCreditLabel')}`} className={`${chip} ${FOCUS}`} title={t('aiCreditTitle')}>
            <img src="/site/icon-gem.webp" alt="" width={32} height={32} className="size-8" />
            <span className="flex flex-col leading-tight">
              <span className="text-[11px] font-semibold whitespace-nowrap text-site-muted first-letter:uppercase">{t('aiCreditLabel')}</span>
              <span className="num text-lg font-bold text-site-ink">{format.number(ai.data?.balance ?? 0)}</span>
            </span>
          </Link>
          <button type="button" onClick={() => setAskOpen(true)} aria-label={tAi('plus')} title={tAi('plus')} className={`absolute -top-1.5 -right-1.5 grid size-6 place-items-center rounded-full bg-site-orange font-display text-sm leading-none font-bold text-site-night ${FOCUS}`}>
            +
          </button>
        </div>
      ) : null}
      {showAi ? <AskParentsDialog open={askOpen} onClose={() => setAskOpen(false)} /> : null}
    </div>
  );
}
