import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { pageMetadata } from '@/features/public-site/seo';
import { ContactButtons } from '@/features/public-site/ui/ContactLinks';
import { FamilySteps } from '@/features/public-site/ui/FamilySections';
import Link from 'next/link';
import { CtaBand, FullHero } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { PASS_CODE_HREF, SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, FOCUS_LIGHT, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.pages.start');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/start' });
}

const PLATFORMS = [
  { key: 'ios', steps: ['ios1', 'ios2', 'ios3'], note: 'iosNote' },
  { key: 'android', steps: ['and1', 'and2', 'and3'], note: null },
] as const;
const DEVICES = ['dev1', 'dev2', 'dev3', 'dev4'] as const;

/**
 * app.moovpark.com/start (khu gia đình): bắt đầu học. Ba bước (nhận mã, đăng nhập OTP, nhập mã), cách cài app ra màn hình
 * chính trên iPhone và Android (AGENTS.md, mục PWA: iOS không có prompt cài, app đã cài có cookie riêng nên phải đăng
 * nhập lại), và luật thiết bị (plan mục 4.6).
 */
export default async function StartPage() {
  const [t, th, tc] = await Promise.all([getTranslations('site.start'), getTranslations('site.home'), getTranslations('site.contact')]);

  return (
    <>
      <SiteHeader area="family" current="start" overlay />
      <main>
        <FullHero
          title={t('title')}
          lead={t('lead')}
          image={{ src: '/site/hero-worlds-hd.webp', width: 1672, height: 941, alt: th('heroAlt') }}
          actions={
            <>
              <Link href={PASS_CODE_HREF} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                {t('ctaPrimary')}
              </Link>
              <Link href="/parents" className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                {t('ctaSecondary')}
              </Link>
            </>
          }
        />

        <section className={`site-reveal ${WRAP} py-12 md:py-[88px]`}>
          <h2 className="sr-only">{t('stepsTitle')}</h2>
          <FamilySteps />
        </section>

        <section className="bg-site-paper-2">
          <div className={`site-reveal ${WRAP} grid gap-8 py-12 md:py-[88px] lg:grid-cols-[4fr_8fr] lg:gap-16`}>
            <div>
              <h2 className={H2}>{t('installTitle')}</h2>
              <p className={LEAD}>{t('installLead')}</p>
            </div>
            <div className="grid gap-5 md:grid-cols-2">
              {PLATFORMS.map((platform) => (
                <article key={platform.key} className="rounded-3xl bg-white p-6 md:p-8">
                  <h3 className="font-display text-xl leading-[1.25] font-extrabold md:text-2xl">{t(`${platform.key}Title`)}</h3>
                  <ol className="mt-5 flex flex-col gap-4">
                    {platform.steps.map((step, index) => (
                      <li key={step} className="flex items-start gap-3.5">
                        <span aria-hidden="true" className="grid size-8 shrink-0 place-items-center rounded-full bg-site-orange font-display text-sm font-extrabold text-site-night shadow-[0_3px_0_var(--site-orange-edge)]">
                          {index + 1}
                        </span>
                        <span className="pt-1 text-base leading-[1.55] text-site-text">{t(step)}</span>
                      </li>
                    ))}
                  </ol>
                  {platform.note ? <p className="mt-5 rounded-2xl bg-site-cyan-soft px-4 py-3 text-[15px] leading-[1.5] text-site-text-2">{t(platform.note)}</p> : null}
                </article>
              ))}
            </div>
          </div>
        </section>

        <section className={`site-reveal ${WRAP} grid gap-8 py-12 md:py-[88px] lg:grid-cols-[4fr_8fr] lg:gap-16`}>
          <h2 className={H2}>{t('devicesTitle')}</h2>
          <dl className="site-reveal grid gap-x-10 gap-y-8 sm:grid-cols-2">
            {DEVICES.map((item) => (
              <div key={item}>
                <dt className="font-display text-lg leading-[1.3] font-bold">{t(`${item}Title`)}</dt>
                <dd className="mt-1.5 text-base leading-[1.6] text-site-text-2">{t(`${item}Body`)}</dd>
              </div>
            ))}
          </dl>
          {/* Cài app hay đổi máy là chỗ phụ huynh hay vướng: kênh hỗ trợ đặt ngay dưới luật thiết bị. */}
          <div className="flex flex-col gap-5 rounded-3xl bg-site-night p-6 text-white md:p-8 lg:col-span-2 lg:flex-row lg:items-center lg:justify-between lg:gap-10">
            <div>
              <h3 className="font-display text-xl leading-[1.3] font-bold md:text-2xl">{tc('supportTitle')}</h3>
              <p className="mt-2 max-w-[620px] text-base leading-[1.6] text-site-sky-text">{tc('supportBody')}</p>
            </div>
            <ContactButtons />
          </div>
        </section>

        <CtaBand title={t('ctaTitle')} lead={t('ctaLead')} primary={{ href: PASS_CODE_HREF, label: t('ctaPrimary') }} secondary={{ href: '/parents', label: t('ctaSecondary') }} />
      </main>
      <SiteFooter area="family" />
    </>
  );
}
