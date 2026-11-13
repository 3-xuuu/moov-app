import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { HeaderFrame } from './HeaderFrame';
import { LoginIcon } from './icons';
import { LocaleSwitch } from './LocaleSwitch';
import { SiteMenu, type MenuLink } from './SiteMenu';
import { BTN_ORANGE, BTN_OUTLINE, FOCUS } from './styles';

export type SitePage = 'students' | 'educators' | 'worlds' | 'pricing';

/**
 * Thanh trên của trang công khai, theo `.lp-top` (V0-07, máy tính) và `.m-top` (V0-08, điện thoại). Bốn mục là bốn trang
 * riêng; `current` là trang đang mở; `overlay` (trang chủ) cho thanh trên trong suốt đè lên hero lúc ở đầu trang (xem `HeaderFrame`). Trang không đoán ai đang vào (không theo dõi, không fingerprint).
 */
export async function SiteHeader({ current, overlay = false }: { current?: SitePage; overlay?: boolean }) {
  const t = await getTranslations('site.header');
  const links: MenuLink[] = [
    { href: '/parents', label: t('students'), current: current === 'students' },
    { href: '/educators', label: t('educators'), current: current === 'educators' },
    { href: '/worlds', label: t('worlds'), current: current === 'worlds' },
    { href: '/pricing', label: t('pricing'), current: current === 'pricing' },
  ];

  return (
    <HeaderFrame overlay={overlay}>
      <div className="mx-auto flex h-16 max-w-[1440px] items-center gap-2.5 px-4 sm:px-8 xl:h-[76px] xl:gap-7 2xl:px-16">
        {/* Logo gốc của Figma, không đổi màu. Lúc thanh trên trong suốt đè lên ảnh tối, logo nằm trong chip trắng như
            `.logo-chip` của màn đăng ký trong bộ thiết kế. */}
        <Link href="/" className={`shrink-0 rounded-xl transition-[background-color,padding,box-shadow] duration-200 group-data-[top=true]/header:bg-white group-data-[top=true]/header:px-3 group-data-[top=true]/header:py-1.5 group-data-[top=true]/header:shadow-[0_4px_16px_rgba(0,0,0,0.18)] ${FOCUS}`}>
          {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh nhỏ, không qua image optimizer (AGENTS.md, mục Giao diện) */}
          <img src="/site/moov-logo.webp" alt="Moov App" width={141} height={36} className="h-[30px] w-auto xl:h-10" />
        </Link>
        <nav aria-label={t('navLabel')} className="ml-3 hidden gap-[26px] xl:flex">
          {links.map((link) => (
            <Link
              key={link.href}
              href={link.href}
              aria-current={link.current ? 'page' : undefined}
              className={`rounded text-[15px] leading-none font-semibold text-site-text-2 underline-offset-8 hover:text-site-navy aria-[current=page]:text-site-navy aria-[current=page]:underline group-data-[top=true]/header:text-white group-data-[top=true]/header:hover:text-[#ffc49e] ${FOCUS}`}
            >
              {link.label}
            </Link>
          ))}
        </nav>
        <div className="ml-auto hidden items-center gap-7 xl:flex">
          <LocaleSwitch label={t('language')} />
          <Link href="/login" className={`${BTN_OUTLINE} group-data-[top=true]/header:border-white/85 group-data-[top=true]/header:text-white group-data-[top=true]/header:hover:bg-white/10 ${FOCUS}`}>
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
    </HeaderFrame>
  );
}
