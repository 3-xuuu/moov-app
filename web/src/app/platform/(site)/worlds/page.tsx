import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { pageMetadata } from '@/features/public-site/seo';
import { CtaBand, GameCards, PageHero, WorldsGrid } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { H2, LEAD, WRAP } from '@/features/public-site/ui/styles';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.pages.worlds');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/worlds' });
}

/** app.moovpark.com/worlds: tám thế giới học (thư viện V0-05 của Figma v3) và cách học như chơi game. */
export default async function WorldsPage() {
  const t = await getTranslations('site.home');
  const tp = await getTranslations('site.pages.worlds');

  return (
    <>
      <SiteHeader current="worlds" />
      <main>
        <PageHero title={t('worldsTitle')} lead={t('worldsLead')} image={{ src: '/site/mascot-celebrate.webp', width: 318, height: 360, className: 'w-[150px]' }} />
        <section className={`${WRAP} py-10 md:py-[72px]`}>
          <h2 className={H2}>{tp('gridTitle')}</h2>
          <div className="mt-8 md:mt-10">
            <WorldsGrid />
          </div>
        </section>
        <section className="bg-site-paper-2">
          <div className={`${WRAP} py-10 md:py-[88px]`}>
            <h2 className={H2}>{t('gameTitle')}</h2>
            <p className={LEAD}>{t('gameLead')}</p>
            <GameCards />
          </div>
        </section>
        <CtaBand title={tp('ctaTitle')} lead={tp('ctaLead')} primary={{ href: '/parents', label: tp('ctaPrimary') }} secondary={{ href: '/educators', label: tp('ctaSecondary') }} />
      </main>
      <SiteFooter />
    </>
  );
}
