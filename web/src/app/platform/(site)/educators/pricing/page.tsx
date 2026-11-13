import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { CONTACT } from '@/features/public-site/contact';
import { registerCta, siteWithoutApi } from '@/features/public-site/apiMode';
import { pageMetadata } from '@/features/public-site/seo';
import { Pricing } from '@/features/public-site/ui/EduSections';
import { CtaBand, PageHero } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { WRAP } from '@/features/public-site/ui/styles';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.pages.pricing');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/educators/pricing' });
}

/**
 * app.moovpark.com/educators/pricing (khu trung tâm): bảng giá theo Figma V0-07 (ba thẻ và phương thức thanh toán).
 * Con số trên trang đang lấy nguyên từ Figma, chưa nối với `platform_settings` (xem plan, mục "Web công khai").
 * Đường dẫn cũ /pricing chuyển hẳn về đây.
 */
export default async function PricingPage() {
  const [t, tp, tc] = await Promise.all([getTranslations('site.edu'), getTranslations('site.pages.pricing'), getTranslations('site.contact')]);
  const register = await registerCta(t('b2bRegister'));

  return (
    <>
      <SiteHeader area="educators" current="pricing" />
      <main>
        <PageHero title={t('pricingTitle')} lead={t('pricingLead')} image={{ src: '/site/icon-coin.webp', width: 128, height: 128, className: 'w-[120px]' }} />
        <section className={`site-reveal ${WRAP} py-10 md:py-[72px]`}>
          <Pricing />
        </section>
        <CtaBand title={tp('ctaTitle')} lead={tp('ctaLead')} primary={{ href: register.href, label: register.label }} secondary={siteWithoutApi() ? { href: '/educators/features', label: tp('ctaSecondary') } : { href: CONTACT.zalo, label: tc('consult') }} />
      </main>
      <SiteFooter area="educators" />
    </>
  );
}
