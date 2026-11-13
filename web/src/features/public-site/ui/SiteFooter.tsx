import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { siteWithoutApi } from '../apiMode';
import { FooterContact } from './ContactLinks';
import type { SiteArea } from './SiteHeader';
import { FOCUS } from './styles';

const LINK = `rounded underline-offset-4 hover:text-site-navy hover:underline ${FOCUS}`;

/**
 * Chân trang `.lp-foot` (V0-07) và `.m-foot` (V0-08): logo, liên kết, dòng bản quyền trên nền xám nhạt. Mỗi khu có liên
 * kết riêng; lối sang khu kia là một link nhỏ ở cuối danh sách (khu gia đình chỉ gặp phần trung tâm ở đây).
 * Hàng dưới là email và mạng xã hội của Moov (`contact.ts`). Điều khoản, Chính sách bảo mật, Liên hệ là trang dùng chung hai
 * khu; link ở khu trung tâm có `?from=educators` để trang giữ thanh trên và chân trang của khu đó (xem `area.ts`).
 */
export async function SiteFooter({ area }: { area: SiteArea }) {
  const t = await getTranslations('site.footer');
  const year = new Date().getFullYear();
  // Khu gia đình: logo, ba link pháp lý và lối sang khu trung tâm (chủ dự án bỏ Tìm trung tâm, Thế giới học, Bắt đầu học vì đã
  // có ở thanh trên). Khu trung tâm thêm Đăng nhập Studio.
  const links: string[][] = area === 'family' || siteWithoutApi() ? [] : [['/login', t('signIn')]];
  const other: string[] = area === 'family' ? ['/educators', t('forCenters')] : ['/', t('forFamilies')];
  const query = area === 'educators' ? '?from=educators' : '';
  const legal = [
    [`/terms${query}`, t('terms')],
    [`/privacy${query}`, t('privacy')],
    [`/contact${query}`, t('contact')],
  ];
  // Điều khoản, Chính sách bảo mật, Liên hệ nằm ngay cạnh logo, thay các link Tổng quan, Tính năng, Bảng giá, Đăng ký trung
  // tâm của khu trung tâm (đã có ở thanh trên).
  const nav = [...legal, ...links];

  return (
    <footer className="border-t border-site-line bg-site-paper-2 pb-[env(safe-area-inset-bottom)]">
      <div className="mx-auto flex max-w-[1440px] flex-col gap-4 px-4 pt-[26px] pb-5 sm:px-8 lg:flex-row lg:items-center lg:gap-8 lg:px-20 lg:pt-10 lg:pb-6">
        <Link href={area === 'family' ? '/' : '/educators'} className={`self-start rounded lg:self-auto ${FOCUS}`}>
          {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh nhỏ (AGENTS.md, mục Giao diện) */}
          <img src="/site/moov-logo.webp" alt="Moov App" width={141} height={36} className="h-[30px] w-auto lg:h-9" />
        </Link>
        <nav aria-label={t('label')} className="flex flex-wrap gap-x-4 gap-y-2 text-sm leading-[1.6] font-medium text-site-text-2 lg:gap-[22px]">
          {nav.map(([href, label]) => (
            <Link key={href} href={href} className={LINK}>
              {label}
            </Link>
          ))}
          <Link href={other[0]} className={`${LINK} text-site-muted`}>
            {other[1]}
          </Link>
        </nav>
      </div>
      <div className="mx-auto flex max-w-[1440px] flex-col gap-4 px-4 pb-[34px] sm:px-8 lg:flex-row lg:items-center lg:justify-between lg:px-20 lg:pb-10">
        <FooterContact />
        <p className="text-[13px] leading-none text-site-muted">
          © {year} {t('owner')}
        </p>
      </div>
    </footer>
  );
}
