import type { CSSProperties } from 'react';
import type { Metadata } from 'next';
import { getLocale, getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { notFound } from 'next/navigation';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { DEFAULT_CENTER_COLOR, inkOn } from '@/features/public-site/ui/CenterIcon';
import { CountryPicker } from '@/features/public-site/ui/CountryPicker';
import { initials } from '@/shared/initials';
import { ArrowRightIcon, GlobeLinkIcon, MapPinIcon } from '@/features/public-site/ui/icons';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT, H2, LEAD } from '@/features/public-site/ui/styles';
import { COURSE_CENTER_SLUG, courseByKeyOrId, courseHref } from '@/features/public-site/courses/data';
import { viewerCountry } from '@/features/public-site/viewerCountry';
import { worldForCenter } from '@/features/public-site/worlds';
import { getCenterShopProducts, getDirectoryEntry, requestOrigin, safeColor } from '@/shared/api/server';
import { countryName } from '@/shared/countries';
import { centerUrl } from '@/shared/urls';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh và logo từ bucket công khai, không qua image optimizer (AGENTS.md) */

const HOW = ['how1', 'how2', 'how3'] as const;

type Params = { slug: string };

/** Chưa có backend (apiMode.ts) thì không có danh bạ: trang này như không tồn tại. */
async function load(slug: string) {
  if (siteWithoutApi()) return null;
  return getDirectoryEntry(slug);
}

export async function generateMetadata({ params }: { params: Promise<Params> }): Promise<Metadata> {
  const { slug } = await params;
  const center = await load(slug);
  if (!center) return { title: (await getTranslations('site.directory'))('metaTitle'), robots: { index: false } };
  const t = await getTranslations('site.directory.profile');
  return pageMetadata({
    title: t('metaTitle', { name: center.name }),
    description: t('metaDescription', { name: center.name, country: countryName(center.country, await getLocale()), description: center.description }).slice(0, 300),
    path: `/parents/${center.slug}`,
  });
}

/**
 * app.moovpark.com/parents/<slug>: trang riêng của một trung tâm trên danh bạ (phụ huynh và học sinh). Chỉ hiện những gì
 * danh bạ đã công khai (`DirectoryEntry`); nút "Vào app" dẫn sang `<slug>.app.moovpark.com`, nơi kích hoạt mã và đăng
 * nhập. Slug sai, trung tâm chưa bật, bị gỡ hay không hoạt động: cùng một 404.
 */
export default async function CenterProfilePage({ params, searchParams }: { params: Promise<Params>; searchParams: Promise<{ country?: string | string[] }> }) {
  const [{ slug }, search] = await Promise.all([params, searchParams]);
  const [center, t, locale, origin] = await Promise.all([load(slug), getTranslations('site.directory'), getLocale(), requestOrigin()]);
  if (!center) notFound();

  const p = await getTranslations('site.directory.profile');
  const param = Array.isArray(search.country) ? search.country[0] : search.country;
  const urlCountry = /^[A-Za-z]{2}$/.test(param ?? '') ? param!.toUpperCase() : '';
  const [products, country] = await Promise.all([getCenterShopProducts(center.slug), viewerCountry(param)]);
  // Chỉ khoá mua được ở nước của khách; có gói giới hạn nước hay có giá USD (nước quyết định loại tiền ở trang mua) thì hiện ô đổi nước.
  const pickCountry = products.some((product) => product.countries || product.priceUsdCents);
  const sellable = products.filter((product) => !product.countries || !country || product.countries.includes(country));
  // Mỗi khoá đang bán có một trang giới thiệu (Future Education dùng bản viết tay, trung tâm khác dùng trang tự dựng từ dữ liệu khoá).
  const seen = new Set<string>();
  const courseLinks = sellable.flatMap((product) => product.courseDetails ?? []).flatMap((detail) => {
    if (seen.has(detail.id)) return [];
    seen.add(detail.id);
    const own = center.slug === COURSE_CENTER_SLUG ? courseByKeyOrId(detail.id) : null;
    return [{ href: courseHref(center.slug, detail.id, urlCountry), title: detail.title, pitch: '', planet: own?.planet ?? 'planet-robot' }];
  });
  const color = safeColor(center.primaryColor) ?? DEFAULT_CENTER_COLOR;
  const world = worldForCenter(center.subjects, center.slug);
  // Tên miền riêng đã xác minh của trung tâm (C5) nếu có, không thì subdomain.
  const appBase = center.origin || centerUrl(origin, center.slug, '');
  const appUrl = `${appBase}/`;
  const appHost = new URL(appUrl).host;
  const vars: CSSProperties & { '--center': string } = { '--center': color };

  return (
    <>
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@type': 'EducationalOrganization',
          name: center.name,
          description: center.description,
          url: `${SITE_ORIGIN}/parents/${center.slug}`,
          areaServed: { '@type': 'Country', name: countryName(center.country, locale) },
          ...(center.subjects.length > 0 ? { knowsAbout: center.subjects } : {}),
          ...(center.logoUrl ? { logo: center.logoUrl } : {}),
        }}
      />
      <SiteHeader area="family" current="parents" />
      <main style={vars}>
        <section className="bg-(--center) pb-20">
          <div className="mx-auto flex max-w-[1440px] items-center justify-between gap-3 px-4 py-6 sm:px-8 lg:px-20 lg:py-8">
            <Link href="/parents" className={`inline-flex h-11 items-center gap-2 rounded-full bg-white/90 px-4 font-display text-sm font-bold text-site-night transition-colors hover:bg-white ${FOCUS}`}>
              <ArrowRightIcon size={16} stroke={2.4} className="rotate-180" />
              {p('back')}
            </Link>
            <img src={`/site/${world.planet}.webp`} alt="" width={190} height={190} className="site-float pointer-events-none size-20 shrink-0 object-contain drop-shadow-[0_12px_18px_rgba(0,0,0,0.25)] sm:size-36 lg:size-44" />
          </div>
        </section>

        <section className="relative z-10 mx-auto -mt-20 max-w-[1440px] px-4 sm:px-8 lg:px-20">
          <div className="rounded-3xl border border-site-line bg-white p-6 shadow-[0_6px_0_var(--site-lift)] md:p-10">
            <div className="flex flex-col gap-6 md:flex-row md:items-center md:gap-8">
              {center.logoUrl ? (
                <img src={center.logoUrl} alt="" width={112} height={112} className="size-28 shrink-0 rounded-3xl bg-white object-contain p-2" />
              ) : (
                <span aria-hidden="true" className="flex size-28 shrink-0 items-center justify-center rounded-3xl font-display text-[40px] font-extrabold" style={{ background: color, color: inkOn(color) }}>
                  {initials(center.name)}
                </span>
              )}
              <div className="min-w-0">
                <h1 className="font-display text-[32px] leading-[1.1] font-extrabold tracking-[-0.01em] break-words md:text-[44px]">{center.name}</h1>
                <p className="mt-2 flex items-center gap-1.5 text-base font-semibold text-site-text-2">
                  <MapPinIcon size={18} className="shrink-0 text-site-orange" />
                  <span className="sr-only">{p('country')}: </span>
                  {countryName(center.country, locale)}
                </p>
              </div>
            </div>

            <div className="mt-8 grid grid-cols-1 gap-8 lg:grid-cols-[minmax(0,1fr)_380px] lg:gap-12">
              <div>
                <h2 className="font-display text-xl font-extrabold">{p('about')}</h2>
                <p className="mt-3 max-w-[680px] text-base leading-[1.7] break-words whitespace-pre-line text-site-text-2 md:text-lg">{center.description}</p>
                {center.subjects.length > 0 ? (
                  <>
                    <h2 className="mt-8 font-display text-xl font-extrabold">{p('subjectsTitle')}</h2>
                    <ul className="mt-3 flex flex-wrap gap-2.5">
                      {center.subjects.map((subject) => (
                        <li key={subject} className="inline-flex h-10 items-center gap-2 rounded-full bg-[color-mix(in_srgb,var(--center)_14%,white)] pr-4 pl-1.5 text-sm font-bold text-site-text">
                          <img src={`/site/${worldForCenter([subject], subject).planet}.webp`} alt="" width={190} height={190} className="size-7 object-contain" />
                          {subject}
                        </li>
                      ))}
                    </ul>
                  </>
                ) : null}
              </div>

              <aside className="flex flex-col gap-4 rounded-3xl bg-site-night p-6 text-white md:p-7">
                <h2 className="font-display text-2xl leading-[1.2] font-extrabold">{p('ctaTitle', { name: center.name })}</h2>
                <p className="text-[15px] leading-[1.6] text-site-sky-text">{p('ctaBody')}</p>
                <a href={appUrl} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                  <span className="min-w-0 text-center whitespace-normal">{p('openApp')}</span>
                  <ArrowRightIcon size={18} stroke={2.4} className="shrink-0" />
                </a>
                {/* Cookie nước của trang Moov không sang host của trung tâm: gửi theo link như trang khoá. */}
                <a href={`${appBase}/buy${pickCountry && country ? `?country=${country}` : ''}`} className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                  <span className="min-w-0 text-center whitespace-normal">{p('buy')}</span>
                  <ArrowRightIcon size={18} stroke={2.4} className="shrink-0" />
                </a>
                <a href={`${appBase}/activate`} className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                  {p('activate')}
                </a>
                <p className="flex min-w-0 items-center gap-1.5 text-[13px] text-site-sky-text">
                  <GlobeLinkIcon size={15} className="shrink-0" />
                  <span className="sr-only">{t('appAddress')}: </span>
                  <span className="truncate">{appHost}</span>
                </p>
              </aside>
            </div>
          </div>
        </section>

        {pickCountry ? (
          <div className="mx-auto flex max-w-[1440px] flex-col gap-2 px-4 pt-10 sm:flex-row sm:items-center sm:gap-4 sm:px-8 lg:px-20">
            <div className="w-full sm:w-[240px]">
              <CountryPicker value={country} locale={locale} label={t('countryLabel')} placeholder={t('countryPlaceholder')} className="h-12 w-full cursor-pointer appearance-none truncate rounded-full border border-site-line bg-white pr-10 pl-4 text-base outline-none focus:border-site-navy" />
            </div>
            {courseLinks.length === 0 && country ? <p className="text-base font-semibold text-site-text-2">{t('course.centerNone', { country: countryName(country, locale) })}</p> : null}
          </div>
        ) : null}

        {courseLinks.length > 0 ? (
          <section id="khoa-hoc" className="site-reveal mx-auto max-w-[1440px] px-4 pt-14 sm:px-8 lg:px-20">
            <h2 className={`${H2} max-w-[720px]`}>Tìm hiểu từng khoá học</h2>
            <p className={`${LEAD} max-w-[720px]`}>Con học gì, làm được gì, nhận chứng chỉ nào: ba mẹ xem kỹ trước khi đăng ký.</p>
            <ul className="mt-8 grid gap-4 md:grid-cols-3">
              {courseLinks.map((course) => (
                <li key={course.href}>
                  <Link href={course.href} className={`flex h-full flex-col gap-3 rounded-3xl bg-site-paper-2 p-5 transition-transform hover:-translate-y-0.5 sm:p-6 ${FOCUS}`}>
                    <img src={`/site/${course.planet}.webp`} alt="" width={190} height={190} className="size-20 object-contain" />
                    <span className="font-display text-xl leading-[1.25] font-extrabold">{course.title}</span>
                    {course.pitch ? <span className="text-[15px] leading-[1.55] text-site-text-2">{course.pitch}</span> : null}
                    <span className="mt-auto inline-flex items-center gap-2 pt-2 font-display text-sm font-extrabold text-site-navy">
                      Xem chi tiết khoá học
                      <ArrowRightIcon size={16} stroke={2.4} />
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          </section>
        ) : null}

        <section className="site-reveal mx-auto max-w-[1440px] px-4 py-14 sm:px-8 md:py-20 lg:px-20">
          <h2 className={`${H2} max-w-[560px]`}>{p('howTitle')}</h2>
          <p className={`${LEAD} max-w-[560px]`}>{t('howLead')}</p>
          <ol className="mt-8 grid gap-4 md:grid-cols-3">
            {HOW.map((step, index) => (
              <li key={step} className="flex items-start gap-4 rounded-[14px] border border-site-line bg-site-paper-2 p-5">
                <span aria-hidden="true" className="grid size-[30px] shrink-0 place-items-center rounded-full bg-site-orange font-display text-sm font-extrabold text-site-night shadow-[0_3px_0_var(--site-orange-edge)]">
                  {index + 1}
                </span>
                <div>
                  <h3 className="font-display text-lg leading-[1.3] font-bold">{t(`${step}Title`)}</h3>
                  <p className="mt-1 text-[15px] leading-[1.55] text-site-muted">{t(`${step}Body`)}</p>
                </div>
              </li>
            ))}
          </ol>
        </section>
      </main>
      <SiteFooter area="family" />
    </>
  );
}
