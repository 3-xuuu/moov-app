'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';

const TABS = [
  { href: '/admin/shop', key: 'orders' },
  { href: '/admin/shop/revenue', key: 'revenue' },
  { href: '/admin/shop/products', key: 'products' },
  { href: '/admin/shop/payments', key: 'payments' },
  { href: '/admin/shop/promo-codes', key: 'promoCodes' },
  { href: '/admin/shop/invoices', key: 'invoices' },
  { href: '/admin/shop/landings', key: 'landings' },
  { href: '/admin/shop/inquiries', key: 'inquiries' },
] as const;

/** Khung chung của cửa hàng khoá: tiêu đề và thanh chuyển giữa các màn. */
export function ShopFrame({ children }: { children: ReactNode }) {
  const t = useTranslations('centerAdmin.shop');
  const pathname = usePathname();
  const current = TABS.filter((tab) => pathname.endsWith(tab.href)).sort((a, b) => b.href.length - a.href.length)[0] ?? TABS[0];
  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
        <nav aria-label={t('title')} className="mt-4 flex flex-wrap gap-2">
          {TABS.map((tab) => {
            const on = tab.key === current.key;
            return (
              <Link
                key={tab.key}
                href={tab.href}
                aria-current={on ? 'page' : undefined}
                className={`inline-flex h-10 items-center rounded-[var(--radius-control)] px-4 text-sm font-medium transition-colors focus-visible:outline-3 focus-visible:outline-offset-2 ${on ? 'bg-primary text-white' : 'border border-control bg-surface text-ink hover:bg-raised'}`}
              >
                {t(`tabs.${tab.key}`)}
              </Link>
            );
          })}
        </nav>
      </div>
      {children}
    </div>
  );
}
