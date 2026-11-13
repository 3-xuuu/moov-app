import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { FOCUS } from './styles';

const LINK = `rounded underline-offset-4 hover:text-site-navy hover:underline ${FOCUS}`;

/**
 * Chân trang `.lp-foot` (V0-07) và `.m-foot` (V0-08): logo, liên kết, dòng bản quyền trên nền xám nhạt.
 * Thiết kế có "Điều khoản", "Chính sách bảo mật" và "Liên hệ": chưa có văn bản pháp lý (chờ luật sư) và địa chỉ liên hệ
 * (chờ bên kinh doanh), nên chưa đặt link; thêm khi có trang thật.
 */
export async function SiteFooter() {
  const t = await getTranslations('site.footer');
  const year = new Date().getFullYear();

  return (
    <footer className="border-t border-site-line bg-site-paper-2 pb-[env(safe-area-inset-bottom)]">
      <div className="mx-auto flex max-w-[1440px] flex-col gap-4 px-4 pt-[26px] pb-[34px] sm:px-8 lg:flex-row lg:items-center lg:gap-8 lg:px-20 lg:py-10">
        <Link href="/" className={`self-start rounded lg:self-auto ${FOCUS}`}>
          {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh nhỏ (AGENTS.md, mục Giao diện) */}
          <img src="/site/moov-logo.webp" alt="Moov App" width={141} height={36} className="h-[30px] w-auto lg:h-9" />
        </Link>
        <nav aria-label={t('label')} className="flex flex-wrap gap-x-4 gap-y-2 text-sm leading-[1.6] font-medium text-site-text-2 lg:gap-[22px]">
          <Link href="/parents" className={LINK}>{t('findCenter')}</Link>
          <Link href="/educators" className={LINK}>{t('educators')}</Link>
          <Link href="/worlds" className={LINK}>{t('worlds')}</Link>
          <Link href="/pricing" className={LINK}>{t('pricing')}</Link>
          <Link href="/register" className={LINK}>{t('register')}</Link>
          <Link href="/login" className={LINK}>{t('signIn')}</Link>
        </nav>
        <p className="text-[12.5px] leading-none text-site-muted lg:ml-auto lg:text-[13px]">
          © {year} {t('owner')}
        </p>
      </div>
    </footer>
  );
}
