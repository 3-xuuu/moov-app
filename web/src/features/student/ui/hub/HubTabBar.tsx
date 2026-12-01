'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';
import { useStudentMe } from '../useStudentMe';
import { QuestBadge } from './HubTopBar';
import { StudentAvatar } from './StudentAvatar';

/**
 * Thanh dưới trên điện thoại và tablet (Figma V3-17): Thế giới (trang chủ), Nhiệm vụ, Đấu trường, Cửa hàng, Em, icon màu. Tối đa 5 mục: Xếp hạng
 * (chỉ khi trung tâm bật) nhường chỗ cho Đấu trường và nằm ở menu "Em" trên điện thoại. Bản đồ khoá không có ở đây: vào từ nút "Xem bản đồ" của thẻ
 * Học tiếp. Máy tính dùng thanh trên. Chỉ hiện khi đã đăng nhập.
 */
export function HubTabBar() {
  const t = useTranslations('student.hub');
  const me = useStudentMe();
  const pathname = usePathname();
  // Chế độ phụ huynh không có thanh tab của em (C6).
  if (!me.data || pathname === '/parent' || pathname.startsWith('/parent/')) return null;

  return (
    <nav aria-label={t('nav')} className="fixed inset-x-0 bottom-0 z-30 border-t-2 border-site-lift bg-white pb-[env(safe-area-inset-bottom)] lg:hidden">
      <ul className="mx-auto flex h-[72px] max-w-xl items-stretch justify-around px-2">
        <Tab href="/" active={pathname === '/'} label={t('worlds')} icon={<TabImage name="icon-leveltest" />} />
        <Tab href="/quests" active={pathname === '/quests'} label={t('quests')} icon={<TabImage name="icon-quests" />} badge={<QuestBadge />} />
        <Tab href="/arena" active={pathname === '/arena'} label={t('arena')} icon={<TabImage name="badge-trophy" />} />
        <Tab href="/shop" active={pathname === '/shop'} label={t('shop')} icon={<TabImage name="icon-gift" />} />
        <Tab href="/me" active={pathname === '/me' || pathname === '/profile'} label={t('me')} icon={<StudentAvatar size={28} />} />
      </ul>
    </nav>
  );
}

function TabImage({ name }: { name: string }) {
  return <img src={`/site/${name}.webp`} alt="" width={28} height={28} className="size-7 object-contain" />;
}

function Tab({ href, active, label, icon, badge }: { href: string; active: boolean; label: string; icon: ReactNode; badge?: ReactNode }) {
  return (
    <li className="flex flex-1">
      <Link
        href={href}
        aria-current={active ? 'page' : undefined}
        // Chữ 11px, lề hẹp và icon xếp từ trên xuống (không căn giữa theo chiều cao): "Đấu trường" và "Cửa hàng" dài hơn mỗi ô ở 320 đến 375px,
        // nhãn xuống hai dòng thì icon các tab vẫn nằm cùng một hàng thay vì lệch lên xuống theo số dòng chữ.
        className={`m-0.5 flex flex-1 touch-manipulation flex-col items-center justify-start gap-0.5 rounded-2xl px-0.5 pt-2 text-center font-display text-[11px] leading-tight font-semibold focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${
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
