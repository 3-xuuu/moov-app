import type { CSSProperties } from 'react';
import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { notFound } from 'next/navigation';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { inkOn } from '@/features/public-site/ui/CenterCard';
import { initials } from '@/shared/initials';
import { ArrowRightIcon, CheckIcon, ClockIcon, GamepadIcon, GlobeLinkIcon, MapPinIcon, SparkleIcon } from '@/features/public-site/ui/icons';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT, H2, LEAD } from '@/features/public-site/ui/styles';
import { COURSE_CENTER_SLUG, courseByKeyOrId } from '@/features/public-site/courses/data';
import { worldForCenter } from '@/features/public-site/worlds';
import { getCenterShopProducts, getDirectoryEntry, requestOrigin, safeColor, type CenterShopProduct } from '@/shared/api/server';
import { centerUrl } from '@/shared/urls';
import { getLocale } from 'next-intl/server';
import { planetImage, WORLD_MAP_THEME, worldOfCourse } from '@/shared/worlds';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh và logo từ bucket công khai, không qua image optimizer (AGENTS.md) */

const DEFAULT_COLOR = '#074694';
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
    description: t('metaDescription', { name: center.name, region: center.region, description: center.description }).slice(0, 300),
    path: `/parents/${center.slug}`,
  });
}

/**
 * app.moovpark.com/parents/<slug>: trang riêng của một trung tâm trên danh bạ (phụ huynh và học sinh). Chỉ hiện những gì
 * danh bạ đã công khai (`DirectoryEntry`); nút "Vào app" dẫn sang `<slug>.app.moovpark.com`, nơi kích hoạt mã và đăng
 * nhập. Slug sai, trung tâm chưa bật, bị gỡ hay không hoạt động: cùng một 404.
 */
export default async function CenterProfilePage({ params }: { params: Promise<Params> }) {
  const { slug } = await params;
  const [center, t, origin] = await Promise.all([load(slug), getTranslations('site.directory'), requestOrigin()]);
  if (!center) notFound();

  const p = await getTranslations('site.directory.profile');
  const [products, locale] = await Promise.all([getCenterShopProducts(center.slug), getLocale()]);
  const money = (vnd: number) => new Intl.NumberFormat(locale === 'en' ? 'en-US' : 'vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }).format(vnd);
  // Mỗi khoá đang bán có một trang giới thiệu (Future Education dùng bản viết tay, trung tâm khác dùng trang tự dựng từ dữ liệu khoá).
  const seen = new Set<string>();
  const courseLinks = products.flatMap((product) => product.courseDetails ?? []).flatMap((detail) => {
    if (seen.has(detail.id)) return [];
    seen.add(detail.id);
    const own = center.slug === COURSE_CENTER_SLUG ? courseByKeyOrId(detail.id) : null;
    return [{ href: `/parents/${center.slug}/courses/${own?.key ?? detail.id}`, title: own?.name ?? detail.title, pitch: own?.shortPitch ?? '', planet: own?.planet ?? 'planet-robot' }];
  });
  const color = safeColor(center.primaryColor) ?? DEFAULT_COLOR;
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
          areaServed: center.region,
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
                  <span className="sr-only">{p('region')}: </span>
                  {center.region}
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
                <a href={`${appBase}/buy`} className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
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

        {products.length > 0 ? (
          <section id="courses" className="site-reveal mx-auto max-w-[1440px] px-4 pt-14 sm:px-8 lg:px-20">
            <div className="flex flex-wrap items-end justify-between gap-4">
              <div>
                <p className="font-display text-sm font-extrabold tracking-[0.08em] text-site-orange-edge uppercase">{p('coursesKicker')}</p>
                <h2 className={`${H2} mt-1 max-w-[720px]`}>{p('coursesTitle', { name: center.name })}</h2>
                <p className={`${LEAD} max-w-[720px]`}>{p('coursesLead')}</p>
              </div>
              <a href={`${appBase}/buy`} className={`${BTN_OUTLINE} h-[46px] px-4 text-sm ${FOCUS}`}>
                {p('buy')}
                <ArrowRightIcon size={16} stroke={2.4} />
              </a>
            </div>
            <div className="mt-8 grid gap-5 lg:grid-cols-2">
              {products.map((product) => (
                <CourseProductCard key={product.id} product={product} appBase={appBase} money={money} />
              ))}
            </div>
          </section>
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

/**
 * Thẻ một khoá/sản phẩm đang bán của trung tâm: giới thiệu tên, mô tả, học phí và nội dung từng khoá (số chặng, bài, bài tập,
 * độ tuổi, thời lượng, mô tả đầy đủ ẩn trong details để phụ huynh mở xem trước khi mua).
 */
async function CourseProductCard({ product, appBase, money }: { product: CenterShopProduct; appBase: string; money: (vnd: number) => string }) {
  const p = await getTranslations('site.directory.profile');
  const details = product.courseDetails ?? [];
  const first = details[0];
  const world = worldOfCourse(product.id, first?.world ?? null);
  const theme = WORLD_MAP_THEME[world.slug];
  const listPrice = (product.listPriceVnd ?? 0) > product.priceVnd ? product.listPriceVnd! : null;
  const combo = product.kind === 'COMBO';
  return (
    <article className="flex flex-col overflow-hidden rounded-[28px] border-2 border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]">
      <div className="relative overflow-hidden p-5 sm:p-6" style={{ backgroundColor: theme.bg }}>
        <span aria-hidden="true" className="absolute -top-12 -left-10 size-32 rounded-full bg-white/40" />
        <img
          src={planetImage(world)}
          alt=""
          width={190}
          height={190}
          className="site-float pointer-events-none absolute right-2 -bottom-4 size-24 object-contain drop-shadow-[0_10px_14px_rgba(15,23,42,0.16)] sm:size-28"
        />
        <div className="relative max-w-[calc(100%-5rem)]">
          <div className="flex flex-wrap items-center gap-2">
            <span className="inline-flex items-center gap-1.5 rounded-full bg-white/85 px-3 py-1 font-display text-xs font-extrabold text-site-ink">
              {combo ? <SparkleIcon size={14} /> : <GamepadIcon size={14} />}
              {combo ? p('coursesCombo') : p('coursesSingle')}
            </span>
            <span className="inline-flex items-center gap-1.5 rounded-full bg-white/75 px-3 py-1 font-display text-xs font-extrabold text-site-text-2">
              <ClockIcon size={13} />
              {p('coursesLearnFor', { months: product.durationMonths })}
            </span>
          </div>
          <h3 className="mt-3 font-display text-[22px] leading-[1.2] font-extrabold text-site-ink sm:text-[24px]">{product.name}</h3>
          {product.description ? <p className="mt-2 text-[15px] leading-[1.6] whitespace-pre-line text-site-text-2">{product.description}</p> : null}
        </div>
      </div>

      <div className="flex flex-1 flex-col gap-4 p-5 sm:p-6">
        <div className="flex flex-wrap items-end justify-between gap-3 rounded-2xl bg-site-paper-2 px-4 py-3">
          <div>
            <p className="text-xs font-extrabold tracking-[0.06em] text-site-muted uppercase">{p('coursesPrice')}</p>
            <p className="mt-0.5 flex flex-wrap items-baseline gap-2">
              <span className="num font-display text-[26px] leading-none font-extrabold text-site-orange-edge">{money(product.priceVnd)}</span>
              {listPrice ? <s className="num text-sm text-site-muted">{money(listPrice)}</s> : null}
            </p>
            {listPrice ? <p className="mt-1 text-xs font-bold text-site-green">{p('coursesSave', { amount: money(listPrice - product.priceVnd) })}</p> : null}
          </div>
          {product.aiBuddyIncluded ? (
            <span className="inline-flex items-center gap-1.5 rounded-full bg-white px-3 py-1.5 text-xs font-bold text-site-text-2">
              <SparkleIcon size={14} className="text-site-orange-edge" />
              {p('coursesBuddy', { cap: product.aiBuddyDailyCap ?? 30 })}
            </span>
          ) : null}
        </div>

        {details.length > 0 ? (
          <div>
            <h4 className="font-display text-base font-extrabold text-site-ink">{p('coursesIncludes', { n: details.length })}</h4>
            <p className="mt-1 text-xs text-site-muted">{p('coursesExpandHint')}</p>
            <ul className="mt-3 flex flex-col gap-2.5">
              {details.map((course) => {
                const meta = [
                  (course.modules ?? 0) > 0 && (course.lessons ?? 0) > 0
                    ? p('coursesStats', { modules: course.modules ?? 0, lessons: course.lessons ?? 0, activities: course.activities ?? 0 })
                    : null,
                  course.ageMin != null && course.ageMax != null ? p('coursesAge', { min: course.ageMin, max: course.ageMax }) : null,
                  course.durationWeeks != null && course.durationWeeks > 0 ? p('coursesWeeks', { weeks: course.durationWeeks }) : null,
                ].filter((item): item is string => Boolean(item));
                const hasBody = Boolean(course.description) || meta.length > 0;
                return (
                  <li key={course.id} className="rounded-2xl border-2 border-site-line bg-white">
                    <details className="group">
                      <summary className="flex min-h-12 cursor-pointer list-none items-start gap-3 rounded-2xl px-4 py-3 [&::-webkit-details-marker]:hidden">
                        <span aria-hidden="true" className="mt-0.5 grid size-7 shrink-0 place-items-center rounded-full bg-site-paper-2 text-site-orange-edge">
                          <CheckIcon size={15} />
                        </span>
                        <span className="min-w-0 flex-1 font-display text-[15px] leading-snug font-extrabold text-site-ink">{course.title}</span>
                        {hasBody ? (
                          <span aria-hidden="true" className="mt-0.5 shrink-0 text-site-muted transition-transform group-open:rotate-180">
                            ▾
                          </span>
                        ) : null}
                      </summary>
                      {hasBody ? (
                        <div className="px-4 pb-4 pl-14">
                          {meta.length > 0 ? (
                            <ul className="flex flex-wrap gap-2">
                              {meta.map((item) => (
                                <li key={item} className="rounded-full bg-site-paper-2 px-2.5 py-1 text-xs font-bold text-site-text-2">
                                  {item}
                                </li>
                              ))}
                            </ul>
                          ) : null}
                          {course.description ? (
                            <p className="mt-3 text-sm leading-[1.65] whitespace-pre-line text-site-text-2">{course.description}</p>
                          ) : null}
                        </div>
                      ) : null}
                    </details>
                  </li>
                );
              })}
            </ul>
          </div>
        ) : null}

        <a href={`${appBase}/buy`} className={`${BTN_ORANGE} mt-auto h-[50px] w-full px-5 text-[15px] ${FOCUS}`}>
          {p('coursesBuy')}
          <ArrowRightIcon size={17} stroke={2.4} />
        </a>
      </div>
    </article>
  );
}
