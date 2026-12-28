'use client';

/* eslint-disable @next/next/no-img-element -- dấu Moov tĩnh trong public, không qua image optimizer (AGENTS.md, mục Giao diện) */
import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { CloseIcon, MenuIcon } from './icons';
import { ShellCrumbContext } from './shellCrumb';

export type ShellNavItem = {
  href: string;
  label: string;
  icon: () => ReactNode;
  active: boolean;
  /** Số việc đang chờ ở mục này; 0 hay bỏ trống thì không hiện. */
  badge?: number;
  /** Câu đọc cho trình đọc màn hình thay con số trơ. */
  badgeLabel?: string;
};

type Props = {
  /** Đầu sidebar: tên sản phẩm và khu ("Moov App", "Quản trị trung tâm"). */
  product: { name: string; area: string };
  navLabel: string;
  menuLabels: { open: string; close: string };
  items: ShellNavItem[];
  /** Cuối sidebar: người đang đăng nhập, đăng xuất. */
  footer: ReactNode;
  /** Phía phải thanh trên: credit, trung tâm, vai trò. Trên điện thoại nằm đầu menu. */
  topRight?: ReactNode;
  /** Chuông thông báo, luôn ở thanh trên: máy tính trước `topRight`, điện thoại cạnh nút menu (không nằm trong menu). */
  bell?: (place: 'phone' | 'desktop') => ReactNode;
  /** Tên màn cho trang không thuộc mục menu nào (trang thông báo). */
  fallbackTitle?: string;
  children: ReactNode;
};

/**
 * Khung khu quản trị theo Figma v3 (V5-01, V6-08; docs/design/v3/kit.css khối .ad-*): sidebar navy 248px (dấu Moov App, mục
 * đang chọn nền sáng hơn một bậc và vạch cam bên trái, người dùng ở cuối), thanh trên trắng 64px mang tên màn và phần
 * `topRight`. Dưới 1024px: thanh trên 56px với nút menu mở sidebar toàn màn hình. Tên màn lấy từ mục đang chọn.
 */
export function AppShell({ product, navLabel, menuLabels, items, footer, topRight, bell, fallbackTitle, children }: Props) {
  const [menuOpen, setMenuOpen] = useState(false);
  // Tên mục đang mở do màn con đặt (`useShellCrumb`), hiện sau tên màn.
  const [crumb, setCrumb] = useState<string | null>(null);
  // Tên màn: mục đang chọn; trang không khớp mục nào thì `fallbackTitle` hay tên sản phẩm (cùng chữ ở desktop và điện thoại).
  const current = items.find((item) => item.active)?.label ?? fallbackTitle ?? product.name;

  const title = crumb ? (
    <>
      <span className="font-medium text-muted">{current}</span>
      <span aria-hidden="true" className="mx-2 font-normal text-muted">
        /
      </span>
      <span>{crumb}</span>
    </>
  ) : (
    current
  );

  const nav = (
    // Danh sách mục cuộn riêng (`min-h-0` + `overflow-y-auto`) để chân menu (đăng xuất, tài khoản) luôn nằm trong màn hình: sidebar cao đúng một màn, màn 768px không chứa hết các mục quản trị.
    <nav aria-label={navLabel} className="flex min-h-0 flex-1 flex-col">
      <ul className="-mx-1 flex min-h-0 flex-col gap-1 overflow-y-auto px-1 py-0.5">
        {items.map((item) => {
          const Icon = item.icon;
          return (
            <li key={item.href}>
              <Link
                href={item.href}
                aria-current={item.active ? 'page' : undefined}
                // Mở trang khác thì đóng menu của điện thoại.
                onClick={() => setMenuOpen(false)}
                className={`flex h-11 items-center gap-2.5 rounded-lg px-2.5 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white lg:h-10 ${
                  item.active
                    ? 'bg-site-night-raised text-white shadow-[inset_3px_0_0_var(--site-orange)]'
                    : 'text-site-night-text hover:bg-white/8 hover:text-white'
                }`}
              >
                <Icon />
                <span className="min-w-0 flex-1 truncate">{item.label}</span>
                {item.badge ? (
                  <span className="num shrink-0 rounded-full bg-negative px-1.5 py-0.5 text-xs font-bold text-white">
                    <span aria-hidden="true">{item.badge > 99 ? '99+' : item.badge}</span>
                    <span className="sr-only">{item.badgeLabel}</span>
                  </span>
                ) : null}
              </Link>
            </li>
          );
        })}
      </ul>
      <div className="mt-auto border-t border-white/10 pt-3">{footer}</div>
    </nav>
  );

  const brand = (
    <span className="flex items-center gap-2.5">
      <span className="grid size-9 shrink-0 place-items-center rounded-[9px] bg-white">
        <img src="/icon-192.png" alt="" width={26} height={26} className="size-[26px]" />
      </span>
      <span className="min-w-0">
        <span className="block truncate text-[15px] leading-tight font-bold text-white">{product.name}</span>
        <span className="block truncate text-xs text-site-night-muted">{product.area}</span>
      </span>
    </span>
  );

  return (
    <div className="min-h-dvh bg-ground lg:grid lg:grid-cols-[248px_minmax(0,1fr)]">
      {/* Điện thoại và tablet */}
      <header className="sticky top-0 z-20 border-b border-border bg-surface pt-[env(safe-area-inset-top)] lg:hidden">
        <div className="flex h-14 items-center gap-3 px-4">
          <img src="/icon-192.png" alt="" width={28} height={28} className="size-7 shrink-0" />
          <span className="min-w-0 flex-1 truncate text-[15px] font-semibold">{title}</span>
          <div className="-mr-2 flex shrink-0 items-center gap-1">
            {bell ? <div onClick={() => setMenuOpen(false)}>{bell('phone')}</div> : null}
            <button
              type="button"
              onClick={() => setMenuOpen((open) => !open)}
              aria-expanded={menuOpen}
              aria-controls="app-menu"
              aria-label={menuOpen ? menuLabels.close : menuLabels.open}
              className="flex size-11 items-center justify-center rounded-lg hover:bg-raised"
            >
              {menuOpen ? <CloseIcon /> : <MenuIcon />}
            </button>
          </div>
        </div>
      </header>
      {menuOpen ? (
        <div
          id="app-menu"
          className="fixed inset-x-0 top-[calc(3.5rem+env(safe-area-inset-top))] bottom-0 z-10 flex flex-col gap-4 overflow-y-auto bg-site-night px-3.5 pt-4 pb-[calc(1rem+env(safe-area-inset-bottom))] lg:hidden"
        >
          {topRight ? (
            // Link trong `topRight` (chip credit, trung tâm) chuyển trang mềm: đóng menu như link điều hướng, nếu không menu
            // vẫn phủ trang mới.
            <div
              className="flex flex-wrap items-center gap-2 rounded-lg bg-surface p-2"
              onClick={(event) => {
                if (event.target instanceof Element && event.target.closest('a')) setMenuOpen(false);
              }}
            >
              {topRight}
            </div>
          ) : null}
          {nav}
        </div>
      ) : null}

      {/* Desktop */}
      <aside className="sticky top-0 hidden h-dvh flex-col gap-5 bg-site-night px-3.5 py-5 lg:flex">
        <div className="px-1.5">{brand}</div>
        {nav}
      </aside>

      <div className="flex min-w-0 flex-col">
        {/* z-20: bảng của chuông thả xuống đè lên các phần dính (`sticky`) của trang. */}
        <div className="sticky top-0 z-20 hidden h-16 items-center gap-4 border-b border-border bg-surface px-7 lg:flex">
          <p className="min-w-0 flex-1 truncate text-sm font-semibold text-ink">{title}</p>
          {bell ? bell('desktop') : null}
          {topRight ? <div className="flex shrink-0 items-center gap-2.5">{topRight}</div> : null}
        </div>
        <main className="min-w-0 flex-1 px-4 pt-6 pb-[calc(2.5rem+env(safe-area-inset-bottom))] sm:px-7 lg:pt-7">
          <ShellCrumbContext value={setCrumb}>{children}</ShellCrumbContext>
        </main>
      </div>
    </div>
  );
}
