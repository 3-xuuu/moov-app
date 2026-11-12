import { getTranslations } from 'next-intl/server';
import Link from 'next/link';

const LINK = 'rounded underline-offset-4 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white';

/** Chân trang chung: tên sản phẩm cỡ lớn trên nền navy, cùng lối sang khu còn lại. */
export async function SiteFooter() {
  const t = await getTranslations('site.footer');
  const year = new Date().getFullYear();

  return (
    <footer className="bg-site-navy-deep pb-[env(safe-area-inset-bottom)] text-white">
      <div className="mx-auto flex max-w-[1440px] flex-col gap-10 px-4 py-14 sm:px-8 md:flex-row md:items-end md:justify-between lg:px-16">
        <div>
          <p className="text-[44px] leading-none font-bold tracking-[-0.02em] sm:text-[64px]">Moov App</p>
          <p className="mt-4 max-w-[420px] text-base leading-6 text-site-sky-text">{t('tagline')}</p>
        </div>
        <nav aria-label={t('label')} className="flex flex-col gap-3 text-base font-medium sm:flex-row sm:gap-8">
          <Link href="/" className={LINK}>{t('forCenters')}</Link>
          <Link href="/parents" className={LINK}>{t('forParents')}</Link>
          <Link href="/register" className={LINK}>{t('register')}</Link>
          <Link href="/login" className={LINK}>{t('signIn')}</Link>
        </nav>
      </div>
      <p className="mx-auto max-w-[1440px] px-4 pb-8 text-sm text-site-sky-text sm:px-8 lg:px-16">© {year} Moov App</p>
    </footer>
  );
}
