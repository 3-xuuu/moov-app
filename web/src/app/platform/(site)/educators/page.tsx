import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { registerCta, siteWithoutApi } from '@/features/public-site/apiMode';
import { CONTACT } from '@/features/public-site/contact';
import { pageMetadata } from '@/features/public-site/seo';
import { B2bCards, Steps } from '@/features/public-site/ui/EduSections';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { CtaBand, FaqSection, FullHero, MoreLink } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, FOCUS_LIGHT, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.pages.educators');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/educators' });
}

/**
 * app.moovpark.com/educators: trang đầu của khu trung tâm (header, footer riêng; plan mục "Web công khai", tách hai khu).
 * Khối navy ba thẻ, ba bước credit tới học sinh, giá tóm tắt, cách lên danh bạ phụ huynh và câu hỏi của trung tâm.
 */
export default async function EducatorsPage() {
  const [t, tp, tm, tf, th, tc] = await Promise.all([getTranslations('site.edu'), getTranslations('site.pages.educators'), getTranslations('site.pages.more'), getTranslations('site.pages.features'), getTranslations('site.home'), getTranslations('site.contact')]);
  // Chưa có backend (apiMode.ts): đăng ký thành nhắn Zalo, ẩn đăng nhập Studio.
  const offline = siteWithoutApi();
  const register = await registerCta(t('b2bRegister'));

  return (
    <>
      <SiteHeader area="educators" current="overview" overlay />
      <main>
        <FullHero
          title={t('b2bTitle')}
          lead={t('b2bLead')}
          image={{ src: '/site/hero-worlds-hd.webp', width: 1672, height: 941, alt: th('heroAlt') }}
          actions={
            <>
              <Link href={register.href} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                {register.label}
              </Link>
              {offline ? null : (
                <Link href="/login" className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] uppercase ${FOCUS_LIGHT}`}>
                  {t('b2bSignIn')}
                  <ArrowRightIcon size={18} />
                </Link>
              )}
            </>
          }
        />
        <section className="bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
          <div className={`site-reveal ${WRAP} py-10 md:py-[72px]`}>
            <h2 className={`${H2} mb-8 max-w-[760px] md:mb-12`}>{tf('title')}</h2>
            <B2bCards />
            <MoreLink href="/educators/features" light>
              {tm('features')}
            </MoreLink>
          </div>
        </section>
        <section className={`site-reveal ${WRAP} py-10 md:py-[88px]`}>
          <h2 className={H2}>{t('stepsTitle')}</h2>
          <div className="mt-8 md:mt-12">
            <Steps />
          </div>
        </section>
        <section className="bg-site-paper-2">
          <div className={`site-reveal ${WRAP} grid gap-14 py-10 md:py-[72px] lg:grid-cols-2 lg:gap-16`}>
            <div>
              <h2 className={H2}>{t('pricingTitle')}</h2>
              <p className={LEAD}>{t('pricingLead')}</p>
              <MoreLink href="/educators/pricing">{tm('pricing')}</MoreLink>
            </div>
            <div>
              <h2 className={H2}>{t('directoryTitle')}</h2>
              <p className={LEAD}>{t('directoryBody')}</p>
              <MoreLink href={offline ? CONTACT.zalo : '/login'}>{offline ? tc('consult') : t('directoryCta')}</MoreLink>
            </div>
          </div>
        </section>
        <FaqSection set="educators" title={t('faqTitle')} />
        <CtaBand title={tp('ctaTitle')} lead={tp('ctaLead')} primary={{ href: register.href, label: register.label }} secondary={{ href: '/educators/pricing', label: tp('ctaSecondary') }} />
      </main>
      <SiteFooter area="educators" />
    </>
  );
}
