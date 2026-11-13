import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { pageMetadata } from '@/features/public-site/seo';
import { CtaBand, PageHero, Pricing } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { WRAP } from '@/features/public-site/ui/styles';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.pages.pricing');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/pricing' });
}

/**
 * app.moovpark.com/pricing: bảng giá theo Figma V0-07 (ba thẻ và phương thức thanh toán), bản đầy đủ ở mọi cỡ màn hình.
 * Con số trên trang đang lấy nguyên từ Figma, chưa nối với `platform_settings` (xem plan, mục "Web công khai").
 */
export default async function PricingPage() {
  const t = await getTranslations('site.home');
  const tp = await getTranslations('site.pages.pricing');

  return (
    <>
      <SiteHeader current="pricing" />
      <main>
        <PageHero title={t('pricingTitle')} lead={t('pricingLead')} image={{ src: '/site/icon-coin.webp', width: 128, height: 128, className: 'w-[120px]' }} />
        <section className={`${WRAP} py-10 md:py-[72px]`}>
          <Pricing full />
        </section>
        <CtaBand title={tp('ctaTitle')} lead={tp('ctaLead')} primary={{ href: '/register', label: t('b2bRegister') }} secondary={{ href: '/educators', label: tp('ctaSecondary') }} />
      </main>
      <SiteFooter />
    </>
  );
}
