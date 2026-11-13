import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { pageMetadata } from '@/features/public-site/seo';
import { ActivityTypes } from '@/features/public-site/ui/ActivityTypes';
import { JourneySteps } from '@/features/public-site/ui/FamilySections';
import { CtaBand, GameCards, PageHero, WorldsGrid } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { PASS_CODE_HREF, SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { H2, LEAD, WRAP } from '@/features/public-site/ui/styles';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.pages.worlds');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/worlds' });
}

/**
 * app.moovpark.com/worlds (khu gia đình): một chặng học diễn ra thế nào (bản đồ, mini-game, điểm và huy hiệu, thi cuối
 * chặng; theo màn V1-03, V1-14, V1-15 của Figma v3), bảy dạng bài có hình minh hoạ, tám thế giới (thư viện V0-05) dẫn sang
 * trang riêng /worlds/<slug>, và cách học như chơi game. Gắn thế giới vào khoá chưa có trong api nên ghi "Sắp ra mắt".
 */
export default async function WorldsPage() {
  const [t, tp, tw, ts] = await Promise.all([getTranslations('site.home'), getTranslations('site.pages.worlds'), getTranslations('site.worlds'), getTranslations('site.start')]);

  return (
    <>
      <SiteHeader area="family" current="worlds" />
      <main>
        <PageHero title={t('worldsTitle')} lead={t('worldsLead')} image={{ src: '/site/mascot-celebrate.webp', width: 318, height: 360, className: 'w-[150px]' }} />

        <section className={`site-reveal ${WRAP} py-12 md:py-[88px]`}>
          <h2 className={H2}>{tw('journeyTitle')}</h2>
          <p className={LEAD}>{tw('journeyLead')}</p>
          <JourneySteps />
        </section>

        <section className="bg-site-paper-2">
          <div className={`site-reveal ${WRAP} py-12 md:py-[88px]`}>
            <h2 className={H2}>{tp('gridTitle')}</h2>
            <p className={LEAD}>{tw('gridLead')}</p>
            {/* Studio có ô chọn thế giới của khoá từ V27 (13/11), nên câu này không còn nhãn "Sắp ra mắt". */}
            <p className="mt-3 text-[15px] font-semibold text-site-text-2">{tw('chooseNote')}</p>
            <div className="mt-8 md:mt-10">
              <WorldsGrid />
            </div>
          </div>
        </section>

        <section className={`site-reveal ${WRAP} py-12 md:py-[88px]`}>
          <h2 className={H2}>{tw('typesTitle')}</h2>
          <p className={LEAD}>{tw('typesLead')}</p>
          <ActivityTypes />
        </section>

        <section className="bg-site-paper-2">
          <div className={`site-reveal ${WRAP} py-12 md:py-[88px]`}>
            <h2 className={H2}>{t('gameTitle')}</h2>
            <p className={LEAD}>{t('gameLead')}</p>
            <GameCards />
          </div>
        </section>

        <CtaBand title={tp('ctaTitle')} lead={tp('ctaLead')} primary={{ href: PASS_CODE_HREF, label: ts('ctaPrimary') }} secondary={{ href: '/parents', label: ts('ctaSecondary') }} />
      </main>
      <SiteFooter area="family" />
    </>
  );
}
