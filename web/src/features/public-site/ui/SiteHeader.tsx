import { getLocale, getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { registerCta, siteWithoutApi } from '../apiMode';
import { HeaderFrame } from './HeaderFrame';
import { LoginIcon } from './icons';
import { LocaleSwitch } from './LocaleSwitch';
import { LocaleSync } from './LocaleSync';
import { SiteMenu, type MenuLink } from './SiteMenu';
import { BTN_ORANGE, BTN_OUTLINE, FOCUS } from './styles';

/** Hai khu của trang công khai: phụ huynh và học sinh ở `/`, trung tâm ở `/educators/*` (plan mục "Web công khai", tách hai khu). */
export type SiteArea = 'family' | 'educators';
export type SitePage = 'parents' | 'worlds' | 'start' | 'overview' | 'features' | 'pricing';

/** Ô Pass Code ở trang chủ (`PassCodeCard`, id `pass-code`): nút chính của khu gia đình. */
export const PASS_CODE_HREF = '/#pass-code';

/**
 * Thanh trên của trang công khai, theo `.lp-top` (V0-07, máy tính) và `.m-top` (V0-08, điện thoại). Mỗi khu có menu và nút
 * riêng: khu gia đình có thể chỉ định nút chính qua `familyAction`. `current`
 * là trang đang mở; `overlay` (trang có màn đầu tràn màn hình: `/`, `/start`, `/educators`) cho thanh trên trong suốt đè
 * lên ảnh lúc ở đầu trang (xem `HeaderFrame`); màu chữ, nút và logo đổi bằng biến thể `group-data-[top=true]/header:`.
 */
export async function SiteHeader({ area, current, overlay = false, familyAction }: {
  area: SiteArea;
  current?: SitePage;
  overlay?: boolean;
  familyAction?: Pick<MenuLink, 'href' | 'label'>;
}) {
  const [t, locale] = await Promise.all([getTranslations('site.header'), getLocale()]);
  const item = (href: string, label: string, page: SitePage): MenuLink => ({ href, label, current: current === page });
  const links: MenuLink[] =
    area === 'family'
      ? [item('/parents', t('findCenter'), 'parents'), item('/worlds', t('worlds'), 'worlds'), item('/start', t('start'), 'start')]
      : [item('/educators', t('overview'), 'overview'), item('/educators/features', t('features'), 'features'), item('/educators/pricing', t('pricing'), 'pricing')];
  // Chưa có backend (apiMode.ts): không có Studio, nút đăng ký thành nhắn Zalo tư vấn.
  const offline = siteWithoutApi();
  const register = await registerCta(t('register'));
  const primaryAction = area === 'family' ? (familyAction ?? { href: PASS_CODE_HREF, label: t('enterCode') }) : register;
  const actions = [
    ...(area === 'educators' && !offline ? [{ href: '/login', label: t('studio') }] : []),
    { href: primaryAction.href, label: primaryAction.label, primary: true },
  ];

  return (
    <HeaderFrame overlay={overlay}>
      <LocaleSync serverLocale={locale} />
      <div className="mx-auto flex h-16 max-w-[1440px] items-center gap-2.5 px-4 sm:px-8 xl:h-[76px] xl:gap-7 2xl:px-16">
        {/* Logo gốc của Figma, dẫn về trang đầu của khu đang xem. Lúc thanh trên trong suốt đè lên ảnh tối, logo thành bản
            trắng (lọc màu) để đọc được; cuộn xuống có nền trắng thì về màu gốc. */}
        <Link href={area === 'family' ? '/' : '/educators'} className={`shrink-0 rounded ${FOCUS}`}>
          {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh nhỏ, không qua image optimizer (AGENTS.md, mục Giao diện) */}
          <img src="/site/moov-logo.webp" alt="Moov App" width={141} height={36} className="h-[30px] w-auto transition-[filter] duration-200 xl:h-10 group-data-[top=true]/header:brightness-0 group-data-[top=true]/header:invert" />
        </Link>
        <nav aria-label={t('navLabel')} className="ml-3 hidden gap-[26px] xl:flex">
          {links.map((link) => (
            <Link
              key={link.href}
              href={link.href}
              aria-current={link.current ? 'page' : undefined}
              className={`rounded text-[15px] leading-none font-semibold text-site-text-2 underline-offset-8 hover:text-site-navy aria-[current=page]:text-site-navy aria-[current=page]:underline group-data-[top=true]/header:text-white group-data-[top=true]/header:hover:text-[#ffc49e] group-data-[top=true]/header:aria-[current=page]:text-[#ffc49e] ${FOCUS}`}
            >
              {link.label}
            </Link>
          ))}
        </nav>
        <div className="ml-auto hidden items-center gap-7 xl:flex">
          <LocaleSwitch label={t('language')} />
          {area === 'educators' && !offline ? (
            <Link href="/login" className={`${BTN_OUTLINE} group-data-[top=true]/header:border-white/85 group-data-[top=true]/header:text-white group-data-[top=true]/header:hover:bg-white/10 ${FOCUS}`}>
              <LoginIcon />
              {t('studio')}
            </Link>
          ) : null}
          <Link href={primaryAction.href} className={`${BTN_ORANGE} ${FOCUS}`}>
            {primaryAction.label}
          </Link>
        </div>
        <div className="ml-auto flex items-center gap-2.5 xl:hidden">
          <LocaleSwitch label={t('language')} />
          <SiteMenu label={t('navLabel')} links={links} actions={actions} openLabel={t('openMenu')} closeLabel={t('closeMenu')} />
        </div>
      </div>
    </HeaderFrame>
  );
}
