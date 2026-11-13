import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { LoginIcon } from './icons';
import { LocaleSwitch } from './LocaleSwitch';
import { SiteMenu, type MenuLink } from './SiteMenu';
import { BTN_ORANGE, BTN_OUTLINE, FOCUS } from './styles';

export type Audience = 'center' | 'parent';

/**
 * Thanh trên của trang công khai, theo `.lp-top` (V0-07, máy tính) và `.m-top` (V0-08, điện thoại). Hai khu của trang nằm
 * ngay trên menu: "Học sinh" sang danh bạ trung tâm (/parents), "Nhà giáo dục" xuống khối dành cho trung tâm. Trang không
 * đoán ai đang vào (không theo dõi, không fingerprint).
 *
 * Link có hash là thẻ a thường: Link của Next không cuộn ổn định tới hash ở trang khác.
 */
export async function SiteHeader({ audience }: { audience: Audience }) {
  const t = await getTranslations('site.header');
  const links: MenuLink[] = [
    { href: '/parents', label: t('students'), current: audience === 'parent' },
    { href: '/#trung-tam', label: t('educators') },
    { href: '/#the-gioi', label: t('worlds') },
    { href: '/#bang-gia', label: t('pricing') },
    { href: '/#cau-hoi', label: t('faq') },
  ];

  return (
    <header className="relative border-b border-site-line bg-white pt-[env(safe-area-inset-top)]">
      <div className="mx-auto flex h-16 max-w-[1440px] items-center gap-2.5 px-4 sm:px-8 xl:h-[76px] xl:gap-7 2xl:px-16">
        <Link href="/" className={`shrink-0 rounded ${FOCUS}`}>
          {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh nhỏ, không qua image optimizer (AGENTS.md, mục Giao diện) */}
          <img src="/site/moov-logo.webp" alt="Moov App" width={141} height={36} className="h-[30px] w-auto xl:h-10" />
        </Link>
        <nav aria-label={t('navLabel')} className="ml-3 hidden gap-[26px] xl:flex">
          {links.map((link) => (
            <a
              key={link.href}
              href={link.href}
              aria-current={link.current ? 'page' : undefined}
              className={`rounded text-[15px] leading-none font-semibold text-site-text-2 underline-offset-8 hover:text-site-navy aria-[current=page]:text-site-navy aria-[current=page]:underline ${FOCUS}`}
            >
              {link.label}
            </a>
          ))}
        </nav>
        <div className="ml-auto hidden items-center gap-7 xl:flex">
          <LocaleSwitch label={t('language')} />
          <Link href="/login" className={`${BTN_OUTLINE} ${FOCUS}`}>
            <LoginIcon />
            {t('studio')}
          </Link>
          <Link href="/register" className={`${BTN_ORANGE} ${FOCUS}`}>
            {t('register')}
          </Link>
        </div>
        <div className="ml-auto flex items-center gap-2.5 xl:hidden">
          <LocaleSwitch label={t('language')} compact />
          <SiteMenu
            label={t('navLabel')}
            links={links}
            actions={[
              { href: '/login', label: t('studio') },
              { href: '/register', label: t('register'), primary: true },
            ]}
            openLabel={t('openMenu')}
            closeLabel={t('closeMenu')}
          />
        </div>
      </div>
    </header>
  );
}
