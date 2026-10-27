'use client';

import Link from 'next/link';
import { useState, type ReactNode } from 'react';
import { CloseIcon, MenuIcon } from './icons';

export type ShellNavItem = { href: string; label: string; icon: () => ReactNode; active: boolean };

type Props = {
  /** Đầu sidebar: dấu và tên của nơi đang làm việc (trung tâm, hoặc Moov admin). */
  scope: ReactNode;
  /** Tên trên thanh trên của điện thoại. */
  mobileTitle: ReactNode;
  navLabel: string;
  menuLabels: { open: string; close: string };
  items: ShellNavItem[];
  /** Cuối sidebar: tài khoản, đăng xuất. */
  footer: ReactNode;
  children: ReactNode;
};

/**
 * Khung màn hình làm việc (style "open plane"): desktop có sidebar 230px trên nền trang, không thanh trên. Dưới 1024px:
 * thanh trên 48px mang tên và nút menu mở danh sách điều hướng toàn màn hình. Dòng đang chọn tô tông nhạt của màu chính.
 */
export function AppShell({ scope, mobileTitle, navLabel, menuLabels, items, footer, children }: Props) {
  const [menuOpen, setMenuOpen] = useState(false);

  const nav = (
    <nav aria-label={navLabel} className="flex flex-1 flex-col">
      <ul className="flex flex-col gap-0.5">
        {items.map((item) => {
          const Icon = item.icon;
          return (
            <li key={item.href}>
              <Link
                href={item.href}
                aria-current={item.active ? 'page' : undefined}
                // Mở trang khác thì đóng menu của điện thoại.
                onClick={() => setMenuOpen(false)}
                className={`flex h-10 items-center gap-2.5 rounded-[var(--radius-control)] px-3 text-sm lg:h-8 ${
                  item.active ? 'bg-accent-soft font-medium text-accent-ink [&_svg]:text-accent' : 'text-muted hover:bg-raised hover:text-ink'
                }`}
              >
                <Icon />
                {item.label}
              </Link>
            </li>
          );
        })}
      </ul>
      <div className="mt-auto border-t border-border pt-4">{footer}</div>
    </nav>
  );

  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[230px_1fr]">
      {/* Điện thoại và tablet */}
      <header className="sticky top-0 z-20 border-b border-border bg-ground pt-[env(safe-area-inset-top)] lg:hidden">
        <div className="flex h-12 items-center gap-3 px-4">
          <span className="flex min-w-0 flex-1 items-center gap-3 font-semibold">{mobileTitle}</span>
          <button
            type="button"
            onClick={() => setMenuOpen((open) => !open)}
            aria-expanded={menuOpen}
            aria-controls="app-menu"
            aria-label={menuOpen ? menuLabels.close : menuLabels.open}
            className="-mr-2 flex size-11 items-center justify-center rounded-[var(--radius-control)] hover:bg-raised"
          >
            {menuOpen ? <CloseIcon /> : <MenuIcon />}
          </button>
        </div>
      </header>
      {menuOpen ? (
        <div id="app-menu" className="fixed inset-x-0 top-[calc(3rem+env(safe-area-inset-top))] bottom-0 z-10 flex flex-col overflow-y-auto bg-ground px-4 pt-4 pb-[calc(1rem+env(safe-area-inset-bottom))] lg:hidden">
          {nav}
        </div>
      ) : null}

      {/* Desktop */}
      <aside className="sticky top-0 hidden h-dvh flex-col gap-6 border-r border-border px-3 py-5 lg:flex">
        <div className="px-2">{scope}</div>
        {nav}
      </aside>

      <main className="min-w-0 px-4 pt-6 pb-[calc(2.5rem+env(safe-area-inset-bottom))] sm:px-8 lg:px-10 lg:pt-9">{children}</main>
    </div>
  );
}
