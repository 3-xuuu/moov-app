import type { Metadata } from 'next';
import { getLocale, getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { CONTACT, SOCIAL } from '@/features/public-site/contact';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { PassCodeCard } from '@/features/public-site/ui/PassCodeCard';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { FamilySteps, OfflineCodeCard, SafetyBlock } from '@/features/public-site/ui/FamilySections';
import { FaqSection, GameCards, MoreLink } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { FOCUS_LIGHT, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';
import { WorldsCarousel } from '@/features/public-site/ui/WorldsCarousel';
import { WORLDS } from '@/features/public-site/worlds';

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
 * app.moovpark.com: trang chủ của khu gia đình (phụ huynh, học sinh), theo frame "V0-07 Landing" (1440) và "V0-08 Landing
 * mobile" (390) của bộ Figma v3 (nguồn docs/design/v3/00-nen-tang.html). Màn đầu có ô Pass Code tra mã toàn hệ thống
 * (POST /api/public/codes/lookup). Phần của trung tâm (khối navy B2B, ba bước credit, bảng giá) đã chuyển sang khu
 * /educators: nút "Dành cho trung tâm" ở thanh trên và chân trang dẫn sang khu này.
 *
 * Khác thiết kế có chủ đích: nhãn GĐ2/GĐ3 đổi thành "Sắp ra mắt", bỏ nhãn GĐ1; chỉ VI/EN (app chưa có FR/JA/KO); chữ trên
 * nút cam màu navy đậm (tương phản); chân trang chưa có Điều khoản, Chính sách bảo mật, Liên hệ (chưa có nội dung).
 */
export default async function PlatformHomePage() {
  const t = await getTranslations('site.home');
  const [tp, ts, to, tf] = await Promise.all([getTranslations('site.pages'), getTranslations('site.start'), getTranslations('site.offline'), getTranslations('site.footer')]);
  const offline = siteWithoutApi();
  // Tiếng Trung không cách chữ giữa các phần của tiêu đề.
  const space = (await getLocale()) === 'zh' ? '' : ' ';
  const worlds = WORLDS.map((world) => ({ key: world.key, img: world.planet, href: `/worlds/${world.slug}`, name: t(world.key), sub: t(`${world.key}Sub`) }));

  return (
    <>
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@graph': [
            {
              '@type': 'Organization',
              '@id': `${SITE_ORIGIN}/#org`,
              name: 'Moov App',
              url: `${SITE_ORIGIN}/`,
              logo: `${SITE_ORIGIN}/site/moov-logo.webp`,
              email: CONTACT.email,
              sameAs: SOCIAL.map((item) => item.href),
              contactPoint: { '@type': 'ContactPoint', contactType: 'customer support', email: CONTACT.email, url: CONTACT.zalo, availableLanguage: ['vi', 'en'] },
            },
            { '@type': 'WebSite', '@id': `${SITE_ORIGIN}/#site`, name: 'Moov App', url: `${SITE_ORIGIN}/`, description: t('metaDescription'), publisher: { '@id': `${SITE_ORIGIN}/#org` } },
          ],
        }}
      />
      <SiteHeader area="family" overlay familyAction={{ href: '/educators', label: tf('forCenters') }} />
      <main>
        {/* Màn đầu (.lp-hero / .m-hero): điện thoại để ảnh ở trên rồi chữ chồng lên phần chuyển dần sang navy. */}
        {/* Máy tính: khung hero theo đúng tỉ lệ 16:9 của ảnh nên ảnh hiện đủ, không bị cắt trên dưới ở màn rộng (từ xl; dưới đó dùng min-h, vì min-h kết hợp tỉ lệ sẽ kéo rộng khung quá màn hình). */}
        <section className="relative isolate overflow-hidden bg-site-navy-deep pt-16 text-white lg:min-h-[800px] xl:aspect-video xl:min-h-0 xl:pt-[76px]">
          <img
            src="/site/hero-worlds-hd.webp"
            alt={t('heroAlt')}
            width={1672}
            height={941}
            fetchPriority="high"
            className="absolute inset-x-0 top-0 -z-20 h-[394px] w-full max-w-none object-cover object-right sm:h-[484px] sm:object-center lg:inset-0 lg:h-full"
          />
          <div aria-hidden="true" className="absolute inset-x-0 top-0 -z-10 h-[394px] bg-[linear-gradient(180deg,rgba(8,16,48,0.2)_0%,rgba(8,16,48,0.35)_60%,#052c5f_100%)] sm:h-[484px] lg:hidden" />
          <div aria-hidden="true" className="absolute inset-0 -z-10 hidden bg-[linear-gradient(90deg,rgba(8,16,48,0.94)_0%,rgba(8,16,48,0.78)_34%,rgba(8,16,48,0.15)_58%,rgba(8,16,48,0)_70%)] lg:block" />
          <div className={`${WRAP} pt-7 pb-[26px] lg:pt-12 lg:pb-20`}>
            <div className="max-w-[700px] xl:max-w-[860px]">
              <h1 className="mt-[226px] font-display text-[30px] sm:text-[34px] leading-[1.1] font-extrabold sm:mt-[314px] md:text-5xl lg:mt-0 lg:text-[50px] lg:leading-[1.08] lg:tracking-[-0.01em]">
                {/* Ngắt dòng của Figma chỉ giữ ở màn rộng; hẹp hơn thì xuống dòng tự nhiên để tiêu đề không quá hai dòng. */}
                {t('heroTitle1')}
                {space}
                <br className="max-xl:hidden" />
                {t('heroTitle2')}
                {space}
                <em className="text-[#ff924e] not-italic">
                  <span className="md:hidden">{t('heroTitleEmShort')}</span>
                  <span className="max-md:hidden">{t('heroTitleEm')}</span>
                </em>
              </h1>
              <p className="mt-2.5 max-w-[540px] text-[15px] leading-[1.55] text-[#dce9f6] md:mt-4 md:text-lg md:leading-[1.6]">
                {offline ? (
                  to('heroLead')
                ) : (
                  <>
                    <span className="md:hidden">{t('heroLeadShort')}</span>
                    <span className="max-md:hidden">{t('heroLead')}</span>
                  </>
                )}
              </p>
              {/* Chưa có backend (apiMode.ts) thì không tra mã được: hướng dẫn quét QR thay cho ô nhập mã. */}
              {offline ? <OfflineCodeCard /> : <PassCodeCard />}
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
            <li key={item.key} className="flex items-center gap-3.5 border-site-line px-5 py-[26px] lg:gap-3 lg:border-r lg:px-4 lg:last:border-r-0">
              <img src={`/site/${item.img}.webp`} alt="" width={52} height={52} className="size-[52px] shrink-0 object-contain" />
              <p>
                <strong className="block font-display text-base leading-[1.3] font-bold text-balance">{t(`${item.key}Title`)}</strong>
                <span className="block text-[13px] leading-[1.4] text-balance text-site-muted">{t(`${item.key}Body`)}</span>
              </p>
            </li>
          ))}
        </ul>

        {/* Thế giới học (.worlds-sec). */}
        <section className="overflow-hidden bg-site-paper-2">
          <div className={`site-reveal ${WRAP} py-10 md:py-[88px]`}>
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
        <section className={`site-reveal ${WRAP} py-10 md:py-[88px]`}>
          <h2 className={H2}>{t('gameTitle')}</h2>
          <p className={LEAD}>{t('gameLead')}</p>
          <GameCards />
        </section>

        {/* Ba bước của gia đình: nhận mã, đăng nhập OTP, nhập mã (bản đầy đủ ở /start). */}
        <section className="bg-site-paper-2">
          <div className={`site-reveal ${WRAP} py-10 md:py-[88px]`}>
            <h2 className={H2}>{ts('stepsTitle')}</h2>
            <div className="mt-8 md:mt-12">
              <FamilySteps />
            </div>
            <MoreLink href="/start">{t('stepsMore')}</MoreLink>
          </div>
        </section>

        <SafetyBlock />

        <FaqSection set="family" title={t('faqTitle')} className="bg-site-paper-2" />
      </main>
      <SiteFooter area="family" />
    </>
  );
}
