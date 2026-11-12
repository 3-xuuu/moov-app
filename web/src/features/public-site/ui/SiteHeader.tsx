import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { LocaleSwitch } from './LocaleSwitch';

export type Audience = 'center' | 'parent';

const SEGMENT = 'flex h-11 flex-1 items-center justify-center rounded-lg px-2 text-sm font-semibold whitespace-nowrap sm:px-4 sm:text-[15px] transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy md:flex-none';

/**
 * Thanh trên của trang công khai. Công tắc "Dành cho trung tâm / Dành cho phụ huynh" có ở mọi trang: người xem tự chọn
 * khu của mình, trang không đoán ai đang vào (không theo dõi, không fingerprint).
 */
export async function SiteHeader({ audience }: { audience: Audience }) {
  const t = await getTranslations('site.header');

  return (
    <header className="bg-surface pt-[env(safe-area-inset-top)]">
      <div className="mx-auto flex max-w-[1440px] flex-wrap items-center gap-x-6 gap-y-3 px-4 py-3 sm:px-8 lg:px-16">
        <Link href="/" className="shrink-0 rounded focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-site-navy">
          {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh nhỏ, không qua image optimizer (AGENTS.md, mục Giao diện) */}
          <img src="/site/moov-logo.webp" alt="Moov App" width={141} height={36} className="h-9 w-auto" />
        </Link>
        <nav aria-label={t('audienceLabel')} className="order-last flex w-full gap-1 rounded-xl bg-site-paper p-1 md:order-none md:w-auto">
          {/* Thẻ a thường: chuyển trang đầy đủ để trình duyệt tự cuộn tới khối trung tâm (Link của Next không cuộn ổn định tới hash ở trang khác). */}
          <a href="/#trung-tam" aria-current={audience === 'center' ? 'page' : undefined} className={`${SEGMENT} ${audience === 'center' ? 'bg-site-ink text-white' : 'text-site-ink hover:bg-white'}`}>
            {t('forCenters')}
          </a>
          <Link href="/parents" aria-current={audience === 'parent' ? 'page' : undefined} className={`${SEGMENT} ${audience === 'parent' ? 'bg-site-ink text-white' : 'text-site-ink hover:bg-white'}`}>
            {t('forParents')}
          </Link>
        </nav>
        <div className="ml-auto flex items-center gap-4">
          {audience === 'center' ? (
            <Link href="/login" className="rounded px-1 text-[15px] font-semibold text-site-ink underline-offset-4 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy">
              {t('signIn')}
            </Link>
          ) : null}
          <LocaleSwitch label={t('language')} />
          {audience === 'center' ? (
            <Link href="/register" className="hidden h-11 items-center rounded-lg bg-site-orange px-4 text-[15px] font-bold text-site-ink transition-transform duration-150 hover:-translate-y-px active:translate-y-px focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy lg:inline-flex">
              {t('register')}
            </Link>
          ) : null}
        </div>
      </div>
    </header>
  );
}
