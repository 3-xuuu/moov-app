import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { notFound } from 'next/navigation';
import { pageMetadata } from '@/features/public-site/seo';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { CtaBand } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { PASS_CODE_HREF, SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';
import { findWorld, WORLDS, worldMapImg } from '@/features/public-site/worlds';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

type Params = { params: Promise<{ world: string }> };

const STAGES = ['s1', 's2', 's3'] as const;
const STAGE_CROP = ['object-left', 'object-center', 'object-right'] as const;

export async function generateMetadata({ params }: Params): Promise<Metadata> {
  const world = findWorld((await params).world);
  if (!world) return {};
  const [t, tw, tp] = await Promise.all([getTranslations('site.home'), getTranslations('site.worlds'), getTranslations('site.pages.world')]);
  const values = { name: t(world.key), sub: t(`${world.key}Sub`), intro: tw(`${world.slug}.intro`) };
  return pageMetadata({ title: tp('metaTitle', values), description: tp('metaDescription', values), path: `/worlds/${world.slug}` });
}

/**
 * app.moovpark.com/worlds/<slug> (khu gia đình): một thế giới học. Đầu trang là bản đồ của thế giới (ảnh map-* của Figma v3),
 * dưới là khoá mẫu ba chặng, mỗi chặng vài bài và thử thách cuối chặng, như bản đồ của app học sinh (V1-03). Khoá mẫu là
 * nội dung giới thiệu, ghi rõ là ví dụ: nội dung thật do trung tâm soạn. Không `generateStaticParams`: CSP nonce đòi mọi
 * trang render theo request (AGENTS.md, mục Bảo mật).
 */
export default async function WorldPage({ params }: Params) {
  const world = findWorld((await params).world);
  if (!world) notFound();
  const [t, tw, ts] = await Promise.all([getTranslations('site.home'), getTranslations('site.worlds'), getTranslations('site.start')]);
  const name = t(world.key);
  const index = WORLDS.indexOf(world);
  const prev = WORLDS[(index + WORLDS.length - 1) % WORLDS.length];
  const next = WORLDS[(index + 1) % WORLDS.length];

  return (
    <>
      <SiteHeader area="family" current="worlds" />
      <main>
        <section className="bg-site-navy-deep text-white">
          <div className={`${WRAP} pt-8 pb-10 md:pt-12 md:pb-14`}>
            <div className="grid gap-6 lg:grid-cols-[1fr_minmax(0,520px)] lg:items-end lg:gap-14">
              <div className="flex items-center gap-4">
                <img src={`/site/${world.planet}.webp`} alt="" width={190} height={190} className="site-world size-20 shrink-0 object-contain md:size-28" />
                <div>
                  <h1 className="font-display text-[34px] leading-[1.08] font-extrabold tracking-[-0.01em] md:text-5xl lg:text-[56px]">{name}</h1>
                  <p className="mt-1.5 font-display text-base font-bold text-[#ffc49e] md:text-lg">{t(`${world.key}Sub`)}</p>
                </div>
              </div>
              <div>
                <p className="text-base leading-[1.6] text-[#dce9f6] md:text-lg">{tw(`${world.slug}.intro`)}</p>
                <div className="mt-5 flex flex-col gap-3 sm:flex-row sm:gap-3.5">
                  <Link href={PASS_CODE_HREF} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                    {ts('ctaPrimary')}
                  </Link>
                  <Link href="/parents" className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                    {ts('ctaSecondary')}
                  </Link>
                </div>
              </div>
            </div>
            <img {...worldMapImg(world)} alt={tw('mapAlt', { name })} width={1280} height={720} fetchPriority="high" className="mt-8 aspect-video w-full rounded-3xl object-cover md:mt-10" />
          </div>
        </section>

        <section className={`site-reveal ${WRAP} py-12 md:py-[88px]`}>
          <h2 className={H2}>{tw('sampleTitle')}</h2>
          <p className={LEAD}>{tw('sampleNote')}</p>
          <ol className="site-reveal mt-10 flex flex-col gap-5 md:mt-12">
            {STAGES.map((stage, stageIndex) => (
              <li key={stage} className="grid gap-5 rounded-3xl bg-site-paper-2 p-4 md:grid-cols-[220px_1fr] md:items-center md:gap-8 md:p-5">
                {/* Ảnh chặng là một phần của chính bản đồ thế giới (trái, giữa, phải): cùng file với đầu trang nên không tải thêm. */}
                <img {...worldMapImg(world)} alt="" width={1280} height={720} loading="lazy" className={`aspect-[16/6] w-full rounded-2xl object-cover md:aspect-[4/3] ${STAGE_CROP[stageIndex]}`} />
                <div>
                  <h3 className="font-display text-xl leading-[1.25] font-extrabold md:text-2xl">{tw('stage', { n: stageIndex + 1, name: tw(`${world.slug}.${stage}`) })}</h3>
                  <ol className="relative mt-4 flex flex-col gap-3 sm:flex-row sm:flex-wrap sm:items-center sm:gap-x-2 sm:gap-y-3">
                    {tw(`${world.slug}.${stage}l`)
                      .split('|')
                      .map((lesson, lessonIndex) => (
                        <li key={lesson} className="flex items-center gap-2">
                          <span aria-hidden="true" className="grid size-10 shrink-0 place-items-center rounded-full border-[3px] border-site-navy bg-white font-display text-[15px] font-extrabold text-site-navy">
                            {stageIndex * 3 + lessonIndex + 1}
                          </span>
                          <span className="font-display text-[15px] font-semibold text-site-text">{lesson}</span>
                          <span aria-hidden="true" className="mx-1 hidden w-6 border-t-[3px] border-dashed border-[#c9d3e4] sm:block" />
                        </li>
                      ))}
                    <li className="flex items-center gap-2">
                      <img src="/site/badge-trophy.webp" alt="" width={141} height={160} loading="lazy" className="size-10 shrink-0 object-contain" />
                      <span className="font-display text-[15px] font-bold text-[#9a3c0a]">{tw('stageExam')}</span>
                    </li>
                  </ol>
                </div>
              </li>
            ))}
          </ol>
        </section>

        <nav aria-label={tw('all')} className="bg-site-paper-2">
          <div className={`site-reveal ${WRAP} grid gap-4 py-10 sm:grid-cols-2 md:py-14`}>
            {[
              { item: prev, label: tw('prev'), dir: 'left' as const },
              { item: next, label: tw('next'), dir: 'right' as const },
            ].map(({ item, label, dir }) => (
              <Link
                key={dir}
                href={`/worlds/${item.slug}`}
                rel={dir === 'left' ? 'prev' : 'next'}
                className={`group flex items-center gap-3 rounded-3xl bg-white p-4 shadow-[0_6px_0_var(--site-lift)] transition-transform duration-150 hover:-translate-y-1 ${dir === 'right' ? 'sm:flex-row-reverse sm:text-right' : ''} ${FOCUS}`}
              >
                <ArrowRightIcon size={20} stroke={2.5} className={`shrink-0 text-site-navy ${dir === 'left' ? 'rotate-180' : ''}`} />
                <img src={`/site/${item.planet}.webp`} alt="" width={190} height={190} loading="lazy" className="size-16 shrink-0 object-contain" />
                <span className="flex-1">
                  <span className="block text-[13px] font-semibold text-site-muted">{label}</span>
                  <span className="block font-display text-lg font-extrabold group-hover:text-site-navy">{t(item.key)}</span>
                </span>
              </Link>
            ))}
          </div>
        </nav>

        <CtaBand title={ts('ctaTitle')} lead={ts('ctaLead')} primary={{ href: PASS_CODE_HREF, label: ts('ctaPrimary') }} secondary={{ href: '/parents', label: ts('ctaSecondary') }} />
      </main>
      <SiteFooter area="family" />
    </>
  );
}
