import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { HashScroll } from '@/features/public-site/ui/HashScroll';
import {
  ArrowRightIcon,
  BuildingIcon,
  CardIcon,
  CheckIcon,
  CoinsIcon,
  GamepadIcon,
  GlobeIcon,
  InfoIcon,
  MapIcon,
  PuzzleIcon,
  ShieldIcon,
  SparkleIcon,
  WalletIcon,
} from '@/features/public-site/ui/icons';
import { PassCodeCard } from '@/features/public-site/ui/PassCodeCard';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, EYEBROW, FOCUS, FOCUS_LIGHT, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';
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
// Thứ tự của frame V0-07 cho 6 thẻ đầu; Vương Quốc Băng và Lâu Đài Cổ Tích (thư viện thế giới V0-05) nằm sau, lộ ra khi cuộn.
const WORLDS = [
  { key: 'world1', img: 'planet-sky' },
  { key: 'world2', img: 'planet-jungle' },
  { key: 'world3', img: 'planet-ocean' },
  { key: 'world4', img: 'planet-desert' },
  { key: 'world5', img: 'planet-space' },
  { key: 'world6', img: 'planet-robot' },
  { key: 'world7', img: 'planet-ice' },
  { key: 'world8', img: 'planet-castle' },
] as const;
const STEPS = [
  { key: 'step1', img: 'icon-coin' },
  { key: 'step2', img: 'icon-gift' },
  { key: 'step3', img: 'icon-school' },
] as const;
const FAQ = ['faq1', 'faq2', 'faq3', 'faq4', 'faq5'] as const;

/** Nhãn "Sắp ra mắt" thay cho nhãn GĐ2/GĐ3 của thiết kế: người xem trang không biết giai đoạn dự án là gì. */
function Soon({ children }: { children: ReactNode }) {
  return <span className="inline-flex h-[22px] shrink-0 items-center rounded-full bg-site-navy px-2 font-body text-[11px] leading-none font-bold whitespace-nowrap text-white">{children}</span>;
}

function Check({ className = 'text-site-green' }: { className?: string }) {
  return <CheckIcon className={`mt-[3px] shrink-0 ${className}`} />;
}

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * app.moovpark.com: trang chủ của Moov, theo frame "V0-07 Landing" (1440) và "V0-08 Landing mobile" (390) của bộ Figma v3
 * (nguồn docs/design/v3/00-nen-tang.html). Màn đầu dành cho học sinh và phụ huynh, có ô Pass Code tra mã toàn hệ thống
 * (POST /api/public/codes/lookup); khối navy ngay dưới (#trung-tam) dành cho trung tâm.
 *
 * Khác thiết kế có chủ đích: nhãn GĐ2/GĐ3 đổi thành "Sắp ra mắt", bỏ nhãn GĐ1; chỉ VI/EN (app chưa có FR/JA/KO); chữ trên
 * nút cam màu navy đậm (tương phản); chân trang chưa có Điều khoản, Chính sách bảo mật, Liên hệ (chưa có nội dung).
 */
export default async function PlatformHomePage() {
  const t = await getTranslations('site.home');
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
      <SiteHeader audience="center" />
      <HashScroll />
      <main>
        {/* Màn đầu (.lp-hero / .m-hero): điện thoại để ảnh ở trên rồi chữ chồng lên phần chuyển dần sang navy. */}
        <section className="relative isolate overflow-hidden bg-site-navy-deep text-white lg:min-h-[850px]">
          <img
            src="/site/hero-worlds.webp"
            alt={t('heroAlt')}
            width={1536}
            height={864}
            fetchPriority="high"
            className="absolute top-0 left-[-330px] -z-20 h-[330px] w-auto max-w-none sm:left-0 sm:h-[420px] sm:w-full sm:object-cover lg:inset-0 lg:h-full"
          />
          <div aria-hidden="true" className="absolute inset-x-0 top-0 -z-10 h-[330px] bg-[linear-gradient(180deg,rgba(8,16,48,0.2)_0%,rgba(8,16,48,0.35)_60%,#052c5f_100%)] sm:h-[420px] lg:hidden" />
          <div aria-hidden="true" className="absolute inset-0 -z-10 hidden bg-[linear-gradient(90deg,rgba(8,16,48,0.94)_0%,rgba(8,16,48,0.78)_34%,rgba(8,16,48,0.15)_58%,rgba(8,16,48,0)_70%)] lg:block" />
          <div className={`${WRAP} pt-7 pb-[26px] lg:pt-16 lg:pb-20`}>
            <div className="max-w-[700px]">
              <p className="inline-flex h-[30px] items-center gap-2 rounded-full border border-[rgba(255,146,78,0.5)] bg-[rgba(255,146,78,0.16)] px-3.5 font-display text-xs leading-none font-bold text-[#ffc49e] md:h-[34px] md:text-[13px]">
                <SparkleIcon size={14} />
                <span className="md:hidden">{t('heroChipShort')}</span>
                <span className="max-md:hidden">{t('heroChip')}</span>
              </p>
              <h1 className="mt-[196px] font-display text-[34px] leading-[1.1] font-extrabold sm:mt-[280px] md:text-5xl lg:mt-5 lg:text-[50px] lg:leading-[1.08] lg:tracking-[-0.01em]">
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
        <section id="trung-tam" className="relative scroll-mt-4 overflow-hidden bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
          <div className={`${WRAP} py-10 md:py-[88px]`}>
            <div className="flex items-end justify-between gap-10">
              <div>
                <p className={`${EYEBROW} text-[#ffb37a]`}>
                  <BuildingIcon size={14} />
                  <span className="md:hidden">{t('b2bLabelShort')}</span>
                  <span className="max-md:hidden">{t('b2bLabel')}</span>
                </p>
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

            {/* Điện thoại: ba dòng gọn (.mini). Máy tính: ba thẻ đầy đủ (.b2b-card). */}
            <ul className="mt-4 flex flex-col gap-3.5 md:hidden">
              {([
                ['card1Short', 'card1ShortBody', CoinsIcon, 'from-[#ff924e] to-[#e06d2c]'],
                ['card2Title', 'card2ShortBody', ShieldIcon, 'from-[#50cddf] to-[#1b9fb4]'],
                ['card3Title', 'card3ShortBody', PuzzleIcon, 'from-[#2f7fd0] to-[#074694]'],
              ] as const).map(([title, body, Icon, tone]) => (
                <li key={title} className="flex items-start gap-3 rounded-[10px] border border-white/15 bg-white/[0.06] p-3.5">
                  <span className={`grid size-10 shrink-0 place-items-center rounded-[10px] bg-linear-135 ${tone}`}>
                    <Icon size={20} />
                  </span>
                  <span>
                    <strong className="block font-display text-[15px] leading-[1.3] font-bold">{t(title)}</strong>
                    <span className="text-[13px] leading-[1.45] text-site-sky-text">{t(body)}</span>
                  </span>
                </li>
              ))}
            </ul>
            {/* Điện thoại: hai nút rộng hết khung nằm dưới ba dòng gọn, như V0-08. */}
            <div className="mt-[18px] flex flex-col gap-3 md:hidden">
              <Link href="/login" className={`${BTN_OUTLINE_LIGHT} h-[52px] w-full text-[15px] uppercase ${FOCUS_LIGHT}`}>
                {t('b2bSignIn')}
              </Link>
              <Link href="/register" className={`${BTN_ORANGE} h-[52px] w-full text-[15px] ${FOCUS_LIGHT}`}>
                {t('b2bRegisterShort')}
              </Link>
            </div>
            <div className="mt-12 hidden gap-5 md:grid lg:grid-cols-3">
              <article className="rounded-lg border border-white/15 bg-white/[0.06] p-[26px]">
                <span className="grid size-[52px] place-items-center rounded-xl bg-linear-135 from-[#ff924e] to-[#e06d2c]">
                  <CoinsIcon size={26} />
                </span>
                <h3 className="mt-[18px] font-display text-[21px] leading-[1.25] font-bold">{t('card1Title')}</h3>
                <p className="mt-2.5 text-[15px] leading-[1.6] text-site-sky-text">{t('card1Body')}</p>
                <p className="mt-[18px] flex flex-wrap items-center gap-2 font-display text-[13px] leading-none font-bold">
                  <span className="grid h-8 place-items-center rounded-lg border border-white/20 bg-white/10 px-3">{t('eqCredit')}</span>
                  <span aria-hidden="true" className="text-sm text-[#8fa3d9]">=</span>
                  <span className="grid h-8 place-items-center rounded-lg border border-white/20 bg-white/10 px-3">{t('eqCode')}</span>
                  <span aria-hidden="true" className="text-sm text-[#8fa3d9]">=</span>
                  <span className="grid h-8 place-items-center rounded-lg border border-site-orange bg-site-orange px-3 text-site-night">{t('eqPrice')}</span>
                </p>
              </article>
              <article className="rounded-lg border border-white/15 bg-white/[0.06] p-[26px]">
                <span className="grid size-[52px] place-items-center rounded-xl bg-linear-135 from-[#50cddf] to-[#1b9fb4]">
                  <ShieldIcon size={26} />
                </span>
                <h3 className="mt-[18px] font-display text-[21px] leading-[1.25] font-bold">{t('card2Title')}</h3>
                <p className="mt-2.5 text-[15px] leading-[1.6] text-site-sky-text">{t('card2Body')}</p>
                <ul className="mt-4 flex flex-col gap-2 text-sm leading-[1.45] text-[#dce9f6]">
                  {(['card2a', 'card2b', 'card2c'] as const).map((item) => (
                    <li key={item} className="flex gap-2">
                      <Check className="text-[#5fe08f]" />
                      {t(item)}
                    </li>
                  ))}
                </ul>
              </article>
              <article className="rounded-lg border border-white/15 bg-white/[0.06] p-[26px]">
                <span className="grid size-[52px] place-items-center rounded-xl bg-linear-135 from-[#2f7fd0] to-[#074694]">
                  <PuzzleIcon size={26} />
                </span>
                <h3 className="mt-[18px] font-display text-[21px] leading-[1.25] font-bold">{t('card3Title')}</h3>
                <p className="mt-2.5 text-[15px] leading-[1.6] text-site-sky-text">{t('card3Body')}</p>
                <ul className="mt-4 flex flex-wrap gap-1.5">
                  {[...t('card3Tags').split(',').map((tag) => tag.trim()), t('card3Soon')].map((tag) => (
                    <li key={tag} className="grid h-[26px] place-items-center rounded-full border border-white/15 bg-white/10 px-2.5 text-xs leading-none font-semibold text-[#e0e8ff]">
                      {tag}
                    </li>
                  ))}
                </ul>
              </article>
            </div>
          </div>
        </section>

        {/* Thế giới học (.worlds-sec). */}
        <section id="the-gioi" className="scroll-mt-4 overflow-hidden bg-site-paper-2">
          <div className={`${WRAP} py-10 md:py-[88px]`}>
            <WorldsCarousel
              label={t('worldsTitle')}
              prevLabel={t('worldsPrev')}
              nextLabel={t('worldsNext')}
              worlds={worlds}
              head={
                <>
                  <p className={`${EYEBROW} max-md:hidden`}>
                    <GlobeIcon />
                    {t('worldsLabel')}
                  </p>
                  <h2 className={H2}>{t('worldsTitle')}</h2>
                  <p className={`${LEAD} md:hidden`}>{t('worldsSwipe')}</p>
                  <p className={`${LEAD} max-md:hidden`}>{t('worldsLead')}</p>
                </>
              }
            />
          </div>
        </section>

        {/* Học như chơi game (.game-grid). */}
        <section className={`${WRAP} py-10 md:py-[88px]`}>
          <p className={EYEBROW}>
            <GamepadIcon />
            {t('gameLabel')}
          </p>
          <h2 className={H2}>{t('gameTitle')}</h2>
          <p className={LEAD}>{t('gameLead')}</p>
          {/* Điện thoại: vuốt ngang để trang không dài thêm bốn thẻ lớn (frame V0-08 không có khối này). */}
          <div className="-mr-4 mt-[18px] flex snap-x snap-mandatory gap-3 overflow-x-auto pr-4 pb-3 [scrollbar-width:none] sm:-mr-8 sm:pr-8 md:mt-11 md:mr-0 md:grid md:grid-cols-2 md:gap-5 md:overflow-visible md:pr-0 md:pb-0 lg:grid-cols-4 [&::-webkit-scrollbar]:hidden [&>article]:w-[280px] [&>article]:shrink-0 [&>article]:snap-start md:[&>article]:w-auto">
            <article className="overflow-hidden rounded-3xl border border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]">
              <img src="/site/map-jungle.webp" alt={t('game1Alt')} width={720} height={405} loading="lazy" className="h-[200px] w-full object-cover" />
              <div className="px-5 pt-[18px] pb-[22px]">
                <h3 className="font-display text-[19px] leading-[1.25] font-extrabold">{t('game1Title')}</h3>
                <p className="mt-2 text-sm leading-[1.55] text-site-muted">{t('game1Body')}</p>
              </div>
            </article>
            <article className="overflow-hidden rounded-3xl border border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]">
              <div role="img" aria-label={t('game2Alt')} className="flex h-[200px] items-center justify-center gap-2.5 bg-linear-160 from-[#063a7a] to-[#052c5f] p-[18px]">
                <div aria-hidden="true" className="flex w-[150px] flex-col gap-2 font-display text-sm font-semibold">
                  <span className="flex min-h-11 items-center gap-2.5 rounded-2xl border-[3px] border-b-4 border-[#22a55b] bg-[#e8f8ee] px-2.5 py-1.5 text-[#0f5132]">
                    <span className="grid size-[26px] place-items-center rounded-[10px] bg-[#22a55b] text-white">
                      <CheckIcon size={14} />
                    </span>
                    dolphin
                  </span>
                  <span className="flex min-h-11 items-center gap-2.5 rounded-2xl border-[3px] border-b-4 border-[#d8e5f2] bg-white px-2.5 py-1.5 text-site-text">
                    <span className="grid size-[26px] place-items-center rounded-[10px] border-2 border-[#d8e5f2] text-[13px] text-site-muted">B</span>
                    lion
                  </span>
                </div>
                <img src="/site/mascot-celebrate.webp" alt="" width={318} height={360} loading="lazy" className="h-[150px] w-[110px] object-contain" />
              </div>
              <div className="px-5 pt-[18px] pb-[22px]">
                <h3 className="font-display text-[19px] leading-[1.25] font-extrabold">{t('game2Title')}</h3>
                <p className="mt-2 text-sm leading-[1.55] text-site-muted">{t('game2Body')}</p>
              </div>
            </article>
            <article className="overflow-hidden rounded-3xl border border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]">
              <img src="/site/arena-wide.webp" alt={t('game3Alt')} width={720} height={405} loading="lazy" className="h-[200px] w-full object-cover" />
              <div className="px-5 pt-[18px] pb-[22px]">
                <h3 className="flex items-center justify-between gap-2 font-display text-[19px] leading-[1.25] font-extrabold">
                  {t('game3Title')}
                  <Soon>{t('soon')}</Soon>
                </h3>
                <p className="mt-2 text-sm leading-[1.55] text-site-muted">{t('game3Body')}</p>
              </div>
            </article>
            <article className="overflow-hidden rounded-3xl border border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]">
              <div role="img" aria-label={t('game4Alt')} className="flex h-[200px] items-center justify-center gap-1 bg-linear-160 from-[#ffe08a] to-[#ffb84d]">
                <img src="/site/badge-streak.webp" alt="" width={200} height={200} loading="lazy" className="w-[72px]" />
                <img src="/site/chest.webp" alt="" width={223} height={240} loading="lazy" className="w-[140px]" />
                <img src="/site/badge-book.webp" alt="" width={200} height={199} loading="lazy" className="w-[72px]" />
              </div>
              <div className="px-5 pt-[18px] pb-[22px]">
                <h3 className="font-display text-[19px] leading-[1.25] font-extrabold">{t('game4Title')}</h3>
                <p className="mt-2 text-sm leading-[1.55] text-site-muted">{t('game4Body')}</p>
              </div>
            </article>
          </div>
        </section>

        {/* Ba bước (.steps3 ở máy tính, .m-steps ở điện thoại). */}
        <section className="bg-site-paper-2">
          <div className={`${WRAP} py-10 md:py-[88px]`}>
            <p className={`${EYEBROW} max-md:hidden`}>
              <MapIcon />
              {t('stepsLabel')}
            </p>
            <h2 className={H2}>
              <span className="md:hidden">{t('stepsTitleShort')}</span>
              <span className="max-md:hidden">{t('stepsTitle')}</span>
            </h2>
            <ol className="mt-[18px] flex flex-col gap-3 md:hidden">
              {STEPS.map((step, index) => (
                <li key={step.key} className="flex items-center gap-3.5 rounded-2xl border border-site-line bg-white p-3.5">
                  <img src={`/site/${step.img}.webp`} alt="" width={52} height={52} loading="lazy" className="size-[52px] shrink-0 object-contain" />
                  <span>
                    <strong className="block font-display text-[15px] leading-[1.3] font-bold">
                      {index + 1}. {t(`${step.key}Short`)}
                    </strong>
                    <span className="text-[13px] leading-[1.45] text-site-muted">{t(`${step.key}ShortBody`)}</span>
                  </span>
                </li>
              ))}
            </ol>
            <ol className="relative mt-12 hidden grid-cols-3 gap-7 md:grid">
              <li aria-hidden="true" className="absolute top-[46px] right-[16%] left-[16%] border-t-[3px] border-dashed border-[#c9d3e4]" />
              {STEPS.map((step, index) => (
                <li key={step.key} className="relative text-center">
                  <span className="relative mx-auto grid size-[92px] place-items-center rounded-[28px] border-2 border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]">
                    <img src={`/site/${step.img}.webp`} alt="" width={64} height={64} loading="lazy" className="size-16 object-contain" />
                    <i aria-hidden="true" className="absolute -top-2.5 -right-2.5 size-[30px] rounded-full bg-site-orange font-display text-sm leading-[30px] font-extrabold text-site-night not-italic shadow-[0_3px_0_var(--site-orange-edge)]">
                      {index + 1}
                    </i>
                  </span>
                  <h3 className="mt-[18px] font-display text-xl leading-[1.25] font-extrabold">{t(`${step.key}Title`)}</h3>
                  <p className="mt-2 px-6 text-[15px] leading-[1.55] text-site-muted">{t(`${step.key}Body`)}</p>
                </li>
              ))}
            </ol>
          </div>
        </section>

        {/* Bảng giá (.price-grid ở máy tính, .m-price ở điện thoại). */}
        <section id="bang-gia" className={`${WRAP} scroll-mt-4 py-10 md:py-[88px]`}>
          <p className={`${EYEBROW} max-md:hidden`}>
            <WalletIcon />
            {t('pricingLabel')}
          </p>
          <h2 className={H2}>
            <span className="md:hidden">{t('pricingLabel')}</span>
            <span className="max-md:hidden">{t('pricingTitle')}</span>
          </h2>
          <p className={`${LEAD} max-md:hidden`}>{t('pricingLead')}</p>
          <dl className="mt-[18px] rounded-[10px] border-2 border-site-night px-[18px] py-2 md:hidden">
            {([
              ['rowCredit', 'rowCreditValue'],
              ['rowParent', 'rowParentValue'],
              ['rowMin', 'rowMinValue'],
              ['rowAi', 'rowAiValue'],
            ] as const).map(([term, value]) => (
              <div key={term} className="flex items-baseline justify-between gap-2.5 border-b border-site-line py-2.5 text-sm leading-[1.4] font-medium text-site-text-2 last:border-b-0">
                <dt>{t(term)}</dt>
                <dd className="font-display text-[17px] leading-none font-extrabold whitespace-nowrap text-site-text">{t(value)}</dd>
              </div>
            ))}
          </dl>
          <div className="mt-11 hidden gap-5 md:grid lg:grid-cols-3">
            <article className="relative flex flex-col rounded-lg border-2 border-site-night bg-white p-7 shadow-[0_10px_30px_rgba(11,31,68,0.12)]">
              <span className="absolute -top-[13px] left-7 h-[26px] rounded-full bg-site-orange px-3 font-display text-xs leading-[26px] font-bold text-site-night">{t('price1Tag')}</span>
              <h3 className="font-display text-lg leading-[1.3] font-bold text-site-text-2">{t('price1Title')}</h3>
              <p className="mt-3.5 font-display text-[44px] leading-[1.05] font-extrabold">
                {t('price1Amount')} <small className="font-body text-base font-semibold text-site-muted">{t('price1Unit')}</small>
              </p>
              <ul className="mt-[18px] flex flex-col gap-2.5 text-[14.5px] leading-[1.5] text-site-text-2">
                {(['price1a', 'price1b', 'price1c'] as const).map((item) => (
                  <li key={item} className="flex gap-2.5">
                    <Check />
                    {t(item)}
                  </li>
                ))}
              </ul>
            </article>
            <article className="flex flex-col rounded-lg border border-site-line bg-white p-7">
              <h3 className="font-display text-lg leading-[1.3] font-bold text-site-text-2">{t('price2Title')}</h3>
              <p className="mt-3.5 font-display text-[44px] leading-[1.05] font-extrabold">
                {t('price2Amount')} <small className="font-body text-base font-semibold text-site-muted">{t('price2Unit')}</small>
              </p>
              <ul className="mt-[18px] flex flex-col gap-2.5 text-[14.5px] leading-[1.5] text-site-text-2">
                {(['price2a', 'price2b', 'price2c'] as const).map((item) => (
                  <li key={item} className="flex gap-2.5">
                    <Check />
                    {t(item)}
                  </li>
                ))}
              </ul>
            </article>
            <article className="flex flex-col rounded-lg border border-site-line bg-white p-7">
              <h3 className="flex flex-wrap items-center gap-2 font-display text-lg leading-[1.3] font-bold text-site-text-2">
                {t('price3Title')}
                <Soon>{t('soon')}</Soon>
              </h3>
              <p className="mt-3.5 font-display text-[44px] leading-[1.05] font-extrabold">{t('price3Amount')}</p>
              <ul className="mt-[18px] flex flex-col gap-2.5 text-[14.5px] leading-[1.5] text-site-text-2">
                {(['price3a', 'price3b', 'price3c'] as const).map((item) => (
                  <li key={item} className="flex gap-2.5">
                    <Check />
                    {t(item)}
                  </li>
                ))}
              </ul>
            </article>
          </div>
          <p className="mt-5 flex flex-wrap items-center gap-2.5 md:mt-7">
            <span className="mr-1.5 text-sm leading-none font-semibold text-site-muted">{t('payLabel')}</span>
            <span className="inline-flex h-9 items-center gap-2 rounded-lg border border-site-line-2 bg-white px-3.5 text-[13px] font-bold text-site-text-2">
              <CardIcon />
              VNPAY
            </span>
            {['VietQR', 'PayPal', 'Stripe'].map((method) => (
              <span key={method} className="inline-flex h-9 items-center gap-2 rounded-lg border border-site-line-2 bg-white px-3.5 text-[13px] font-bold text-site-text-2">
                {method}
                <Soon>{t('paySoon')}</Soon>
              </span>
            ))}
          </p>
        </section>

        {/* Câu hỏi thường gặp (.faq). */}
        <section id="cau-hoi" className="scroll-mt-4 bg-site-paper-2">
          <div className={`${WRAP} py-10 md:pt-[72px] md:pb-[88px]`}>
            <p className={EYEBROW}>
              <InfoIcon />
              {t('faqLabel')}
            </p>
            <h2 className={H2}>{t('faqTitle')}</h2>
            <div className="mt-6 flex max-w-[900px] flex-col gap-3 md:mt-9">
              {FAQ.map((item, index) => (
                <details key={item} open={index === 0} className="group rounded-lg border border-site-line bg-white open:border-[#c9d6f2] open:shadow-[0_6px_18px_rgba(11,31,68,0.06)]">
                  <summary className={`flex cursor-pointer list-none items-center justify-between gap-5 rounded-lg px-[22px] py-[18px] font-display text-[17px] leading-[1.35] font-bold [&::-webkit-details-marker]:hidden ${FOCUS}`}>
                    {t(`${item}Q`)}
                    <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true" className="shrink-0">
                      <path d="M5 12h14" />
                      <path d="M12 5v14" className="group-open:hidden" />
                    </svg>
                  </summary>
                  <p className="-mt-2 px-[22px] pb-[18px] text-[15px] leading-[1.6] text-site-muted">{t(`${item}A`)}</p>
                </details>
              ))}
            </div>
          </div>
        </section>
      </main>
      <SiteFooter />
    </>
  );
}
