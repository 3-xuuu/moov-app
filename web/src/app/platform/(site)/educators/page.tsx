import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { pageMetadata } from '@/features/public-site/seo';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { B2bCards, CtaBand, PageHero, Steps } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE, FOCUS, H2, WRAP } from '@/features/public-site/ui/styles';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.pages.educators');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/educators' });
}

/**
 * app.moovpark.com/educators: trang cho trung tâm và nhà giáo dục (mục "Nhà giáo dục" ở thanh trên). Nội dung là khối navy
 * và ba bước của trang chủ, ở bản đầy đủ cho mọi cỡ màn hình, kèm lối đăng ký.
 */
export default async function EducatorsPage() {
  const t = await getTranslations('site.home');
  const tp = await getTranslations('site.pages.educators');

  return (
    <>
      <SiteHeader current="educators" />
      <main>
        <PageHero
          title={t('b2bTitle')}
          lead={t('b2bLead')}
          image={{ src: '/site/mascot-sent.webp', width: 552, height: 560, className: 'w-[200px]' }}
          actions={
            <>
              <Link href="/register" className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS}`}>
                {t('b2bRegister')}
              </Link>
              <Link href="/login" className={`${BTN_OUTLINE} h-[52px] px-[22px] text-[15px] uppercase ${FOCUS}`}>
                {t('b2bSignIn')}
                <ArrowRightIcon size={18} />
              </Link>
            </>
          }
        />
        <section className="bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
          <div className={`${WRAP} py-10 md:py-[72px]`}>
            <B2bCards full />
          </div>
        </section>
        <section className={`${WRAP} py-10 md:py-[88px]`}>
          <h2 className={H2}>{tp('stepsTitle')}</h2>
          <div className="mt-8 md:mt-12">
            <Steps full />
          </div>
        </section>
        <CtaBand
          title={tp('ctaTitle')}
          lead={tp('ctaLead')}
          primary={{ href: '/register', label: t('b2bRegister') }}
          secondary={{ href: '/pricing', label: tp('ctaSecondary') }}
        />
      </main>
      <SiteFooter />
    </>
  );
}
