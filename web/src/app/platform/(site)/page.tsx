import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { HashScroll } from '@/features/public-site/ui/HashScroll';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.home');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/' });
}

const FOCUS = 'focus-visible:outline-3 focus-visible:outline-offset-3';
const WRAP = 'mx-auto max-w-[1440px] px-4 sm:px-8 lg:px-20';
const LABEL = 'text-[15px] leading-5 font-bold text-site-orange-edge';
const H2 = 'mt-3 max-w-[860px] text-[30px] leading-[1.15] font-bold tracking-[-0.01em] sm:text-[40px]';
const LEAD = 'mt-4 max-w-[720px] text-lg leading-7';
const ORANGE = `inline-flex h-14 items-center rounded-xl bg-site-orange px-6 text-[17px] font-bold text-site-ink transition-transform duration-150 hover:-translate-y-0.5 active:translate-y-px ${FOCUS}`;

const STRIP = [
  { key: 'strip1', img: 'planet-sky' },
  { key: 'strip2', img: 'icon-vocab' },
  { key: 'strip3', img: 'icon-school' },
  { key: 'strip4', img: 'badge-trophy' },
] as const;
const WORLDS = [
  { key: 'world1', img: 'planet-sky' },
  { key: 'world2', img: 'planet-jungle' },
  { key: 'world3', img: 'planet-ocean' },
  { key: 'world4', img: 'planet-desert' },
  { key: 'world5', img: 'planet-space' },
  { key: 'world6', img: 'planet-robot' },
] as const;
const STEPS = [
  { key: 'step1', img: 'icon-coin' },
  { key: 'step2', img: 'icon-gift' },
  { key: 'step3', img: 'icon-school' },
] as const;
const FAQ = ['faq1', 'faq2', 'faq3', 'faq4'] as const;

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * app.moovpark.com: trang chủ của Moov, theo frame "V0-07 Landing" của bộ thiết kế v3 (docs/design/v3/00-nen-tang.html).
 * Màn đầu dành cho học sinh và phụ huynh; ô nhập Pass Code toàn hệ thống trong thiết kế là giai đoạn 2 (chưa có api tra mã
 * theo toàn hệ thống), nên ở đây nút chính dẫn sang danh bạ trung tâm (/parents). Khối navy ngay dưới dành cho trung tâm.
 * Không đưa các mục giai đoạn 2, 3 của thiết kế (Đấu trường, AI Credit, PayPal, Stripe) và các mức giá chưa chốt.
 */
export default async function PlatformHomePage() {
  const t = await getTranslations('site.home');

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
        <section className="relative isolate overflow-hidden bg-site-navy-deep text-white">
          <img src="/site/hero-worlds.webp" alt={t('heroAlt')} width={1536} height={864} fetchPriority="high" className="absolute inset-0 -z-20 size-full object-cover object-[70%_center]" />
          {/* Lớp phủ để chữ đọc được trên ảnh: đậm ở bên chữ, trong dần về phía ảnh. */}
          <div aria-hidden="true" className="absolute inset-0 -z-10 bg-[linear-gradient(90deg,rgba(8,16,48,0.94)_0%,rgba(8,16,48,0.78)_34%,rgba(8,16,48,0.15)_62%,rgba(8,16,48,0)_100%)] max-lg:bg-[rgba(8,16,48,0.78)]" />
          <div className={`${WRAP} py-16 lg:py-28`}>
            <p className="inline-flex h-9 items-center rounded-full bg-[rgba(255,146,78,0.2)] px-4 text-sm font-bold text-[#ffc49e]">{t('heroChip')}</p>
            <h1 className="mt-5 max-w-[680px] text-[38px] leading-[1.08] font-bold tracking-[-0.015em] sm:text-[52px]">{t('heroTitle')}</h1>
            <p className="mt-5 max-w-[540px] text-lg leading-7 text-[#dce9f6]">{t('heroLead')}</p>
            <div className="mt-9 flex flex-wrap items-center gap-4">
              <Link href="/parents" className={`${ORANGE} focus-visible:outline-white`}>
                {t('heroCta')}
              </Link>
              <a href="#trung-tam" className={`inline-flex h-14 items-center rounded-xl border-2 border-white px-6 text-[17px] font-bold transition-colors duration-150 hover:bg-white hover:text-site-ink ${FOCUS} focus-visible:outline-white`}>
                {t('heroCenterCta')}
              </a>
            </div>
          </div>
        </section>

        <ul aria-label={t('stripLabel')} className={`${WRAP} grid gap-x-8 gap-y-6 py-8 sm:grid-cols-2 lg:grid-cols-4`}>
          {STRIP.map((item) => (
            <li key={item.key} className="flex items-center gap-4">
              <img src={`/site/${item.img}.webp`} alt="" width={52} height={52} className="size-[52px] shrink-0 object-contain" />
              <p>
                <strong className="block text-base leading-5 font-bold text-site-ink">{t(`${item.key}Title`)}</strong>
                <span className="text-sm leading-5 text-muted">{t(`${item.key}Body`)}</span>
              </p>
            </li>
          ))}
        </ul>

        <section id="trung-tam" className="scroll-mt-4 bg-site-navy-deep text-white">
          <div className={`${WRAP} py-16 lg:py-24`}>
            <div className="flex items-start justify-between gap-10">
              <div>
                <p className="text-[15px] leading-5 font-bold text-[#ffb37a]">{t('b2bLabel')}</p>
                <h2 className={H2}>{t('b2bTitle')}</h2>
                <p className={`${LEAD} text-site-sky-text`}>{t('b2bLead')}</p>
                <div className="mt-8 flex flex-wrap items-center gap-4">
                  <Link href="/login" className={`inline-flex h-14 items-center rounded-xl border-2 border-white px-6 text-[17px] font-bold transition-colors duration-150 hover:bg-white hover:text-site-ink ${FOCUS} focus-visible:outline-white`}>
                    {t('b2bSignIn')}
                  </Link>
                  <Link href="/register" className={`${ORANGE} focus-visible:outline-white`}>
                    {t('b2bRegister')}
                  </Link>
                </div>
              </div>
              <img src="/site/mascot-sent.webp" alt={t('b2bMascotAlt')} width={552} height={560} loading="lazy" className="site-float hidden w-[230px] shrink-0 lg:block" />
            </div>
            <div className="mt-12 grid gap-5 lg:grid-cols-3">
              <article className="rounded-2xl bg-[#0a3a78] p-7">
                <h3 className="text-xl leading-7 font-bold">{t('card1Title')}</h3>
                <p className="mt-2 text-base leading-6 text-site-sky-text">{t('card1Body')}</p>
              </article>
              <article className="rounded-2xl bg-[#0a3a78] p-7">
                <h3 className="text-xl leading-7 font-bold">{t('card2Title')}</h3>
                <p className="mt-2 text-base leading-6 text-site-sky-text">{t('card2Body')}</p>
                <ul className="mt-4 flex list-disc flex-col gap-1.5 pl-5 text-[15px] leading-6 text-white marker:text-site-cyan">
                  <li>{t('card2a')}</li>
                  <li>{t('card2b')}</li>
                  <li>{t('card2c')}</li>
                </ul>
              </article>
              <article className="rounded-2xl bg-[#0a3a78] p-7">
                <h3 className="text-xl leading-7 font-bold">{t('card3Title')}</h3>
                <p className="mt-2 text-base leading-6 text-site-sky-text">{t('card3Body')}</p>
                <ul className="mt-4 flex flex-wrap gap-2">
                  {t('card3Tags')
                    .split(',')
                    .map((tag) => tag.trim())
                    .map((tag) => (
                      <li key={tag} className="rounded-md bg-[rgba(255,255,255,0.12)] px-2.5 py-1 text-sm font-medium">
                        {tag}
                      </li>
                    ))}
                </ul>
              </article>
            </div>
          </div>
        </section>

        <section className={`${WRAP} py-16 lg:py-24`}>
          <p className={LABEL}>{t('worldsLabel')}</p>
          <h2 className={`${H2} text-site-ink`}>{t('worldsTitle')}</h2>
          <p className={`${LEAD} text-ink`}>{t('worldsLead')}</p>
          <ul className="-mx-4 mt-10 flex snap-x gap-5 overflow-x-auto px-4 pb-4 sm:mx-0 sm:px-0 lg:grid lg:grid-cols-6 lg:overflow-visible lg:pb-0">
            {WORLDS.map((world) => (
              <li key={world.key} className="flex w-[200px] shrink-0 snap-start flex-col items-center rounded-[20px] bg-site-paper px-4 pt-5 pb-6 text-center lg:w-auto">
                <img src={`/site/${world.img}.webp`} alt="" width={168} height={168} loading="lazy" className="site-world size-[150px] object-contain" />
                <h3 className="mt-4 text-[17px] leading-6 font-bold text-site-ink">{t(world.key)}</h3>
                <p className="mt-1 text-sm leading-5 text-muted">{t(`${world.key}Sub`)}</p>
              </li>
            ))}
          </ul>
        </section>

        <section className="bg-site-paper">
          <div className={`${WRAP} py-16 lg:py-24`}>
            <p className={LABEL}>{t('gameLabel')}</p>
            <h2 className={`${H2} text-site-ink`}>{t('gameTitle')}</h2>
            <p className={`${LEAD} text-ink`}>{t('gameLead')}</p>
            <div className="mt-10 grid gap-5 md:grid-cols-3">
              <article className="overflow-hidden rounded-[20px] bg-surface">
                <img src="/site/map-jungle.webp" alt={t('game1Alt')} width={720} height={405} loading="lazy" className="aspect-[16/10] w-full object-cover" />
                <div className="p-6">
                  <h3 className="text-xl leading-7 font-bold text-site-ink">{t('game1Title')}</h3>
                  <p className="mt-2 text-base leading-6 text-ink">{t('game1Body')}</p>
                </div>
              </article>
              <article className="overflow-hidden rounded-[20px] bg-surface">
                <div className="flex aspect-[16/10] items-end justify-center bg-site-navy-deep">
                  <img src="/site/mascot-celebrate.webp" alt={t('game2Alt')} width={318} height={360} loading="lazy" className="h-[88%] w-auto object-contain" />
                </div>
                <div className="p-6">
                  <h3 className="text-xl leading-7 font-bold text-site-ink">{t('game2Title')}</h3>
                  <p className="mt-2 text-base leading-6 text-ink">{t('game2Body')}</p>
                </div>
              </article>
              <article className="overflow-hidden rounded-[20px] bg-surface">
                <div role="img" aria-label={t('game3Alt')} className="flex aspect-[16/10] items-center justify-center gap-3 bg-[#ffe9c7]">
                  <img src="/site/badge-streak.webp" alt="" width={200} height={200} loading="lazy" className="w-[24%]" />
                  <img src="/site/chest.webp" alt="" width={223} height={240} loading="lazy" className="w-[32%]" />
                  <img src="/site/badge-book.webp" alt="" width={200} height={199} loading="lazy" className="w-[24%]" />
                </div>
                <div className="p-6">
                  <h3 className="text-xl leading-7 font-bold text-site-ink">{t('game3Title')}</h3>
                  <p className="mt-2 text-base leading-6 text-ink">{t('game3Body')}</p>
                </div>
              </article>
            </div>
          </div>
        </section>

        <section className={`${WRAP} py-16 lg:py-24`}>
          <p className={LABEL}>{t('stepsLabel')}</p>
          <h2 className={`${H2} text-site-ink`}>{t('stepsTitle')}</h2>
          <ol className="mt-12 grid gap-10 md:grid-cols-3">
            {STEPS.map((step) => (
              <li key={step.key} className="flex flex-col items-start md:items-center md:text-center">
                <img src={`/site/${step.img}.webp`} alt="" width={96} height={96} loading="lazy" className="size-24 object-contain" />
                <h3 className="mt-5 text-xl leading-7 font-bold text-site-ink">{t(`${step.key}Title`)}</h3>
                <p className="mt-2 max-w-[360px] text-base leading-6 text-ink">{t(`${step.key}Body`)}</p>
              </li>
            ))}
          </ol>
        </section>

        <section className="bg-site-paper">
          <div className={`${WRAP} py-16 lg:py-24`}>
            <p className={LABEL}>{t('pricingLabel')}</p>
            <h2 className={`${H2} text-site-ink`}>{t('pricingTitle')}</h2>
            <p className={`${LEAD} text-ink`}>{t('pricingLead')}</p>
            <div className="mt-10 grid gap-5 md:grid-cols-2">
              {(['price1', 'price2'] as const).map((price, index) => (
                <article key={price} className={`rounded-[20px] p-8 ${index === 0 ? 'bg-site-navy text-white' : 'bg-surface text-site-ink'}`}>
                  <h3 className="text-2xl leading-8 font-bold">{t(`${price}Title`)}</h3>
                  <ul className={`mt-5 flex list-disc flex-col gap-2 pl-5 text-base leading-6 ${index === 0 ? 'marker:text-site-cyan' : 'text-ink marker:text-site-navy'}`}>
                    <li>{t(`${price}a`)}</li>
                    <li>{t(`${price}b`)}</li>
                    <li>{t(`${price}c`)}</li>
                  </ul>
                </article>
              ))}
            </div>
            <div className="mt-8 flex flex-wrap items-center gap-x-6 gap-y-4">
              <Link href="/register" className={`${ORANGE} focus-visible:outline-site-navy`}>
                {t('pricingCta')}
              </Link>
              <p className="max-w-[460px] text-base leading-6 text-ink">{t('pricingNote')}</p>
            </div>
          </div>
        </section>

        <section className={`${WRAP} grid gap-8 py-16 lg:grid-cols-[4fr_8fr] lg:gap-16 lg:py-24`}>
          <div>
            <p className={LABEL}>{t('faqLabel')}</p>
            <h2 className={`${H2} text-site-ink`}>{t('faqTitle')}</h2>
          </div>
          <div className="flex flex-col gap-3">
            {FAQ.map((item, index) => (
              <details key={item} open={index === 0} className="group rounded-2xl bg-site-paper open:bg-site-cyan-soft">
                <summary className={`flex min-h-16 cursor-pointer list-none items-center justify-between gap-4 rounded-2xl px-6 py-4 text-lg leading-7 font-bold text-site-ink [&::-webkit-details-marker]:hidden ${FOCUS} focus-visible:outline-site-navy`}>
                  {t(`${item}Q`)}
                  <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" aria-hidden="true" className="shrink-0 transition-transform duration-200 group-open:rotate-45">
                    <path d="M12 5v14M5 12h14" />
                  </svg>
                </summary>
                <p className="max-w-[720px] px-6 pb-6 text-base leading-6 text-ink">{t(`${item}A`)}</p>
              </details>
            ))}
          </div>
        </section>
      </main>
      <SiteFooter />
    </>
  );
}
