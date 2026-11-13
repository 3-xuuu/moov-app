'use client';

import Link from 'next/link';
import { useEffect, useId, useRef, useState } from 'react';
import { CloseIcon, MenuIcon } from './icons';

export type MenuLink = { href: string; label: string; current?: boolean };

/**
 * Menu của thanh trên ở điện thoại và máy tính bảng (`.menu` của V0-08): mở ngay dưới thanh trên, đóng khi chọn một mục,
 * bấm Esc hoặc bấm ra ngoài. 
 */
export function SiteMenu({ links, actions, openLabel, closeLabel, label }: {
  links: MenuLink[];
  actions: { href: string; label: string; primary?: boolean }[];
  openLabel: string;
  closeLabel: string;
  label: string;
}) {
  const [open, setOpen] = useState(false);
  const panelId = useId();
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        setOpen(false);
        button.current?.focus();
      }
    }
    function onPointer(event: PointerEvent) {
      if (root.current && !root.current.contains(event.target as Node)) setOpen(false);
    }
    document.addEventListener('keydown', onKey);
    document.addEventListener('pointerdown', onPointer);
    return () => {
      document.removeEventListener('keydown', onKey);
      document.removeEventListener('pointerdown', onPointer);
    };
  }, [open]);

  return (
    <div ref={root}>
      <button
        ref={button}
        type="button"
        aria-expanded={open}
        aria-controls={panelId}
        aria-label={open ? closeLabel : openLabel}
        onClick={() => setOpen((value) => !value)}
        className="grid size-11 place-items-center rounded-[10px] border border-site-line text-site-text group-data-[top=true]/header:border-white/40 group-data-[top=true]/header:text-white focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
      >
        {open ? <CloseIcon size={22} /> : <MenuIcon size={22} />}
      </button>
      <div id={panelId} hidden={!open} className="absolute inset-x-0 top-full z-30 border-b border-site-line bg-white shadow-[0_12px_24px_rgba(11,31,68,0.08)]">
        <nav aria-label={label} className="mx-auto flex max-w-[1440px] flex-col px-4 py-2 sm:px-8">
          {links.map((link) => (
            <Link
              key={link.href}
              href={link.href}
              aria-current={link.current ? 'page' : undefined}
              onClick={() => setOpen(false)}
              className="flex min-h-12 items-center border-b border-site-line text-base font-semibold text-site-text-2 last:border-b-0 aria-[current=page]:text-site-navy focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
            >
              {link.label}
            </Link>
          ))}
        </nav>
        <div className="mx-auto flex max-w-[1440px] flex-col gap-3 px-4 pt-2 pb-5 sm:flex-row sm:px-8">
          {actions.map((action) => (
            <Link
              key={action.href}
              href={action.href}
              className={`inline-flex h-[52px] flex-1 items-center justify-center rounded-[10px] font-display text-[15px] font-extrabold focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy ${action.primary ? 'bg-site-orange text-site-night shadow-[0_4px_0_var(--site-orange-edge)]' : 'border-2 border-site-night text-site-night'}`}
            >
              {action.label}
            </Link>
          ))}
        </div>
      </div>
    </div>
  );
}
