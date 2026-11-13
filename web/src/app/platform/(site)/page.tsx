import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { PassCodeCard } from '@/features/public-site/ui/PassCodeCard';
import { B2bCards, faqEntries, FaqList, GameCards, MoreLink, Pricing, Steps, WORLDS } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, FOCUS_LIGHT, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';
import { WorldsCarousel } from '@/features/public-site/ui/WorldsCarousel';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.home');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/' });
}

const STRIP = [
  { key: 'strip1', img: 'planet-sky' },
  { key: 'strip2', img: 'icon-vocab' },
  { key: 'strip3', img: 'icon-school' },
  { key: 'strip4', img: 'badge-trophy' },
] as const;
/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * app.moovpark.com: trang chủ của Moov, theo frame "V0-07 Landing" (1440) và "V0-08 Landing mobile" (390) của bộ Figma v3
 * (nguồn docs/design/v3/00-nen-tang.html). Màn đầu dành cho học sinh và phụ huynh, có ô Pass Code tra mã toàn hệ thống
 * (POST /api/public/codes/lookup); khối navy ngay dưới dành cho trung tâm. Mỗi khối dưới màn đầu có link sang trang riêng (/educators, /worlds, /pricing); câu hỏi thường gặp nằm ở đây, không có trang riêng.
 *
 * Khác thiết kế có chủ đích: nhãn GĐ2/GĐ3 đổi thành "Sắp ra mắt", bỏ nhãn GĐ1; chỉ VI/EN (app chưa có FR/JA/KO); chữ trên
 * nút cam màu navy đậm (tương phản); chân trang chưa có Điều khoản, Chính sách bảo mật, Liên hệ (chưa có nội dung).
 */
export default async function PlatformHomePage() {
  const t = await getTranslations('site.home');
  const tp = await getTranslations('site.pages');
  const faq = await faqEntries();
  const worlds = WORLDS.map((world) => ({ key: world.key, img: world.img, name: t(world.key), sub: t(`${world.key}Sub`) }));

  return (
    <>
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@graph': [
            { '@type': 'Organization', '@id': `${SITE_ORIGIN}/#org`, name: 'Moov App', url: `${SITE_ORIGIN}/`, logo: `${SITE_ORIGIN}/site/moov-logo.webp` },
            { '@type': 'WebSite', '@id': `${SITE_ORIGIN}/#site`, name: 'Moov App', url: `${SITE_ORIGIN}/`, description: t('metaDescription'), publisher: { '@id': `${SITE_ORIGIN}/#org` } },
          ],
        }}
      />
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@type': 'FAQPage',
          mainEntity: faq.map((entry) => ({ '@type': 'Question', name: entry.question, acceptedAnswer: { '@type': 'Answer', text: entry.answer } })),
        }}
      />
      <SiteHeader overlay />
      <main>
        {/* Màn đầu (.lp-hero / .m-hero): điện thoại để ảnh ở trên rồi chữ chồng lên phần chuyển dần sang navy. */}
        {/* Máy tính: khung hero theo đúng tỉ lệ 16:9 của ảnh nên ảnh hiện đủ, không bị cắt trên dưới ở màn rộng (từ xl; dưới đó dùng min-h, vì min-h kết hợp tỉ lệ sẽ kéo rộng khung quá màn hình). */}
        <section className="relative isolate overflow-hidden bg-site-navy-deep text-white pt-16 lg:min-h-[800px] xl:aspect-video xl:min-h-0 xl:pt-[76px]">
          <img
            src="/site/hero-worlds.webp"
            alt={t('heroAlt')}
            width={1536}
            height={864}
            fetchPriority="high"
            className="absolute top-0 left-[-330px] -z-20 h-[394px] w-auto max-w-none sm:left-0 sm:h-[484px] sm:w-full sm:object-cover lg:inset-0 lg:h-full"
          />
          <div aria-hidden="true" className="absolute inset-x-0 top-0 -z-10 h-[394px] bg-[linear-gradient(180deg,rgba(8,16,48,0.2)_0%,rgba(8,16,48,0.35)_60%,#052c5f_100%)] sm:h-[484px] lg:hidden" />
          <div aria-hidden="true" className="absolute inset-0 -z-10 hidden bg-[linear-gradient(90deg,rgba(8,16,48,0.94)_0%,rgba(8,16,48,0.78)_34%,rgba(8,16,48,0.15)_58%,rgba(8,16,48,0)_70%)] lg:block" />
          <div className={`${WRAP} pt-7 pb-[26px] lg:pt-12 lg:pb-20`}>
            <div className="max-w-[700px]">
              <h1 className="mt-[226px] font-display text-[34px] leading-[1.1] font-extrabold sm:mt-[314px] md:text-5xl lg:mt-0 lg:text-[50px] lg:leading-[1.08] lg:tracking-[-0.01em]">
                {t('heroTitle1')} <br />
                {t('heroTitle2')}{' '}
                <em className="text-[#ff924e] not-italic">
                  <span className="md:hidden">{t('heroTitleEmShort')}</span>
                  <span className="max-md:hidden">{t('heroTitleEm')}</span>
                </em>
              </h1>
              <p className="mt-2.5 max-w-[540px] text-[15px] leading-[1.55] text-[#dce9f6] md:mt-4 md:text-lg md:leading-[1.6]">
                <span className="md:hidden">{t('heroLeadShort')}</span>
                <span className="max-md:hidden">{t('heroLead')}</span>
              </p>
              <PassCodeCard />
              <p className="mt-5 text-[15px] leading-6 text-[#dce9f6]">
                {t('pcNoCode')}{' '}
                <Link href="/parents" className={`inline-flex items-center gap-1 rounded font-semibold text-white underline underline-offset-4 hover:text-[#ffc49e] ${FOCUS_LIGHT}`}>
                  {t('pcNoCodeLink')}
                  <ArrowRightIcon size={16} />
                </Link>
              </p>
            </div>
          </div>
        </section>

        {/* Dải 4 điểm chính (.lp-strip). */}
        {/* Frame điện thoại (V0-08) không có dải này: chỉ hiện từ máy tính bảng. */}
        <ul aria-label={t('stripLabel')} className="mx-auto hidden max-w-[1440px] border-b border-site-line px-8 md:grid md:grid-cols-2 lg:grid-cols-4 lg:px-16">
          {STRIP.map((item) => (
            <li key={item.key} className="flex items-center gap-3.5 border-site-line px-5 py-[26px] lg:border-r lg:last:border-r-0">
              <img src={`/site/${item.img}.webp`} alt="" width={52} height={52} className="size-[52px] shrink-0 object-contain" />
              <p>
                <strong className="block font-display text-base leading-[1.3] font-bold">{t(`${item.key}Title`)}</strong>
                <span className="text-[13px] leading-[1.4] text-site-muted">{t(`${item.key}Body`)}</span>
              </p>
            </li>
          ))}
        </ul>

        {/* Khối nhà giáo dục (.b2b, .m-b2b). */}
        <section className="relative overflow-hidden bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
          <div className={`${WRAP} py-10 md:py-[88px]`}>
            <div className="flex items-end justify-between gap-10">
              <div>
                <h2 className={`${H2} max-w-[860px]`}>{t('b2bTitle')}</h2>
                <p className={`${LEAD} text-site-sky-text`}>
                  <span className="md:hidden">{t('b2bLeadShort')}</span>
                  <span className="max-md:hidden">{t('b2bLead')}</span>
                </p>
                <div className="mt-7 flex gap-3.5 max-md:hidden">
                  <Link href="/login" className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] uppercase ${FOCUS_LIGHT}`}>
                    {t('b2bSignIn')}
                    <ArrowRightIcon size={18} />
                  </Link>
                  <Link href="/register" className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                    {t('b2bRegister')}
                  </Link>
                </div>
              </div>
              <img src="/site/mascot-sent.webp" alt={t('b2bMascotAlt')} width={552} height={560} loading="lazy" className="site-float -mb-[30px] hidden w-[230px] shrink-0 lg:block" />
            </div>
            <B2bCards
              mobileFooter={
                /* Điện thoại: hai nút rộng hết khung nằm dưới ba dòng gọn, như V0-08. */
                <div className="mt-[18px] flex flex-col gap-3 md:hidden">
                  <Link href="/login" className={`${BTN_OUTLINE_LIGHT} h-[52px] w-full text-[15px] uppercase ${FOCUS_LIGHT}`}>
                    {t('b2bSignIn')}
                  </Link>
                  <Link href="/register" className={`${BTN_ORANGE} h-[52px] w-full text-[15px] ${FOCUS_LIGHT}`}>
                    {t('b2bRegisterShort')}
                  </Link>
                </div>
              }
            />
            <MoreLink href="/educators" light>
              {tp('more.educators')}
            </MoreLink>
          </div>
        </section>

        {/* Thế giới học (.worlds-sec). */}
        <section className="overflow-hidden bg-site-paper-2">
          <div className={`${WRAP} py-10 md:py-[88px]`}>
            <WorldsCarousel
              label={t('worldsTitle')}
              prevLabel={t('worldsPrev')}
              nextLabel={t('worldsNext')}
              worlds={worlds}
              head={
                <>
                  <h2 className={H2}>{t('worldsTitle')}</h2>
                  <p className={`${LEAD} md:hidden`}>{t('worldsSwipe')}</p>
                  <p className={`${LEAD} max-md:hidden`}>{t('worldsLead')}</p>
                </>
              }
            />
            <MoreLink href="/worlds">{tp('more.worlds')}</MoreLink>
          </div>
        </section>

        {/* Học như chơi game (.game-grid). */}
        <section className={`${WRAP} py-10 md:py-[88px]`}>
          <h2 className={H2}>{t('gameTitle')}</h2>
          <p className={LEAD}>{t('gameLead')}</p>
          <GameCards />
        </section>

        {/* Ba bước (.steps3 ở máy tính, .m-steps ở điện thoại). */}
        <section className="bg-site-paper-2">
          <div className={`${WRAP} py-10 md:py-[88px]`}>
            <h2 className={H2}>
              <span className="md:hidden">{t('stepsTitleShort')}</span>
              <span className="max-md:hidden">{t('stepsTitle')}</span>
            </h2>
            <Steps />
          </div>
        </section>

        {/* Bảng giá (.price-grid ở máy tính, .m-price ở điện thoại). */}
        <section className={`${WRAP} py-10 md:py-[88px]`}>
          <h2 className={H2}>
            <span className="md:hidden">{t('pricingLabel')}</span>
            <span className="max-md:hidden">{t('pricingTitle')}</span>
          </h2>
          <p className={`${LEAD} max-md:hidden`}>{t('pricingLead')}</p>
          <Pricing />
          <MoreLink href="/pricing">{tp('more.pricing')}</MoreLink>
        </section>

        {/* Câu hỏi thường gặp (.faq). */}
        <section className="bg-site-paper-2">
          <div className={`${WRAP} py-10 md:pt-[72px] md:pb-[88px]`}>
            <h2 className={H2}>{t('faqTitle')}</h2>
            <div className="mt-6 md:mt-9">
              <FaqList />
            </div>
          </div>
        </section>
      </main>
      <SiteFooter />
    </>
  );
}
