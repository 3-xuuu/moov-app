import type { Metadata } from 'next';
import { getLocale, getTranslations } from 'next-intl/server';
import { htmlLang } from '@/i18n/config';
import Link from 'next/link';
import { redirect } from 'next/navigation';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { CATEGORIES } from '@/features/public-site/categories';
import { courseHref } from '@/features/public-site/courses/data';
import { JsonLd, pageMetadata, pageUrl, SITE_ORIGIN } from '@/features/public-site/seo';
import { ContactButtons } from '@/features/public-site/ui/ContactLinks';
import { CategoryTiles, CourseGrid, CourseSection, FeaturedCourses, PAGE_LINK, StoreEmpty, StoreHow, StorePager, StoreSearch } from '@/features/public-site/ui/CourseStore';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { WRAP } from '@/features/public-site/ui/styles';
import { viewerCountry } from '@/features/public-site/viewerCountry';
import { getCatalog, requestOrigin } from '@/shared/api/server';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.directory');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/parents' });
}

type Search = { q?: string | string[]; country?: string | string[]; page?: string | string[]; view?: string | string[] };

const one = (value: string | string[] | undefined): string => (Array.isArray(value) ? value[0] : value)?.trim() ?? '';

/** `country` chỉ giữ khi URL đang có nó (link chia sẻ); lựa chọn của người xem nằm ở cookie. */
function link({ q, country }: { q: string; country: string }, page = 0, all = false): string {
  const params = new URLSearchParams();
  if (q) params.set('q', q);
  if (country) params.set('country', country);
  if (page > 0) params.set('page', String(page + 1));
  else if (all && !q) params.set('view', 'all');
  const query = params.toString();
  return query ? `/parents?${query}` : '/parents';
}

const MAX_PAGE = 1000;
/** Trang khám phá chia mục từ MỘT lượt gọi 100 khoá (trần `size` của api): mỗi lượt mở trang chỉ tốn một lượt trong hạn mức của IP. */
const BROWSE_SIZE = 100;
const FEATURED = 6;
const SECTION_ITEMS = 12;

/**
 * app.moovpark.com/parents: khoá học đang bán, bày kiểu App Store. Không tìm gì thì là trang khám phá (ô phân hệ, thẻ lớn, mục theo phân hệ);
 * có từ khoá, `view=all` hay số trang thì là danh sách kết quả. Chỉ hiện khoá bán ở nước của khách (`viewerCountry`). Phụ huynh không có tài
 * khoản ở trang này: kích hoạt mã và đăng nhập nằm ở app của trung tâm (`<slug>.app.moovpark.com`).
 */
export default async function CourseStorePage({ searchParams }: { searchParams: Promise<Search> }) {
  if (siteWithoutApi()) return <OfflineStore />;
  const raw = await searchParams;
  const urlCountry = one(raw.country).toUpperCase();
  const filters = { q: one(raw.q).slice(0, 80), country: /^[A-Z]{2}$/.test(urlCountry) ? urlCountry : '' };
  // Giới hạn như api: số quá lớn trên URL không được làm api trả 400.
  const page = Math.min(MAX_PAGE, Math.max(0, (Number.parseInt(one(raw.page), 10) || 1) - 1));
  const listing = Boolean(filters.q) || one(raw.view) === 'all' || page > 0;
  const country = await viewerCountry(filters.country);
  const lang = await getLocale();
  const [t, origin, catalog] = await Promise.all([getTranslations('site.directory'), requestOrigin(), getCatalog({ q: filters.q, country, page, size: listing ? undefined : BROWSE_SIZE, lang })]);
  const links = { origin, country, urlCountry: filters.country };
  const pages = Math.max(1, Math.ceil(catalog.total / catalog.size));
  // Trang vượt quá cuối (link cũ, danh mục đã ngắn lại): về trang cuối.
  if (page >= pages && page > 0) redirect(link(filters, pages - 1, true));

  const labels = { prev: t('scrollPrev'), next: t('scrollNext') };
  const sections = listing
    ? []
    : CATEGORIES.map((category) => ({ category, courses: catalog.items.filter((course) => course.category === category).slice(0, SECTION_ITEMS) })).filter((section) => section.courses.length > 0);
  // Cả danh mục đã nằm trong dải thẻ lớn và chỉ có một phân hệ thì mục bên dưới chỉ lặp lại.
  const showSections = sections.length > 1 || catalog.total > FEATURED;
  const categoryHref = (category: string) => `/parents/category/${category}${filters.country ? `?country=${filters.country}` : ''}`;

  return (
    <>
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@type': 'CollectionPage',
          name: t('metaTitle'),
          description: t('metaDescription'),
          url: await pageUrl('/parents'),
          inLanguage: htmlLang(await getLocale()),
          mainEntity: {
            '@type': 'ItemList',
            numberOfItems: catalog.total,
            itemListElement: catalog.items.map((course, i) => ({ '@type': 'ListItem', position: page * catalog.size + i + 1, name: course.title, url: `${SITE_ORIGIN}${courseHref(course.centerSlug, course.courseId)}` })),
          },
        }}
      />
      <SiteHeader area="family" current="parents" />
      <main>
        <div className={`${WRAP} pt-6 pb-10 lg:pt-10 lg:pb-14`}>
          <div className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between lg:gap-10">
            <div className="min-w-0">
              <h1 className="font-display text-[clamp(26px,8vw,34px)] leading-[1.15] font-extrabold tracking-[-0.01em] md:text-[44px]">{t('title')}</h1>
              <p className="mt-1 max-w-[560px] text-[15px] leading-[1.55] text-site-muted">{t('lead')}</p>
            </div>
            <StoreSearch action="/parents" q={filters.q} country={country} />
          </div>

          {country ? null : <p className="mt-3 text-[15px] leading-[1.55] font-semibold text-site-navy">{t('unknownCountry')}</p>}

          {listing ? (
            <>
              <div className="mt-6 flex flex-wrap items-center justify-between gap-3">
                <h2 className="font-display text-2xl leading-8 font-extrabold">{t('count', { count: catalog.total })}</h2>
                {/* Không có kết quả thì nút quay lại nằm trong khối báo trống bên dưới. */}
                {catalog.items.length > 0 ? (
                  <Link href="/parents" className={PAGE_LINK}>
                    {filters.q ? t('clear') : t('back')}
                  </Link>
                ) : null}
              </div>
              {catalog.items.length > 0 ? (
                <CourseGrid courses={catalog.items} links={links} />
              ) : (
                <StoreEmpty body={filters.q ? t('emptyFiltered') : t('emptyAll')} action={{ href: '/parents', label: filters.q ? t('clear') : t('back') }} />
              )}
              <StorePager page={page} pages={pages} href={(next) => link(filters, next, true)} />
            </>
          ) : (
            <>
              <div className="mt-5">
                <CategoryTiles counts={catalog.counts} href={categoryHref} />
              </div>
              {catalog.items.length === 0 ? (
                <StoreEmpty body={t('emptyAll')} />
              ) : (
                <>
                  <div className="mt-6">
                    <FeaturedCourses title={t('featured')} courses={catalog.items.slice(0, FEATURED)} labels={labels} links={links} />
                  </div>
                  {showSections ? (
                    <div className="mt-10 flex flex-col gap-10">
                      {sections.map((section) => (
                        <CourseSection key={section.category} title={t(`categories.${section.category}`)} href={categoryHref(section.category)} seeAll={t('seeAll')} courses={section.courses} labels={labels} links={links} />
                      ))}
                    </div>
                  ) : null}
                  <div className="mt-8">
                    <Link href={link(filters, 0, true)} className={PAGE_LINK}>
                      {t('allCourses')}
                    </Link>
                  </div>
                </>
              )}
            </>
          )}
        </div>
        <StoreHow />
      </main>
      <SiteFooter area="family" />
    </>
  );
}

/**
 * /parents khi chưa có backend (apiMode.ts): danh mục đọc từ api nên chưa hiện được. Giữ tiêu đề và cách vào học, thay danh sách bằng lời báo
 * sắp mở và kênh liên hệ của Moov; không gọi api, không có JSON-LD danh sách.
 */
async function OfflineStore() {
  const [t, to] = await Promise.all([getTranslations('site.directory'), getTranslations('site.offline')]);

  return (
    <>
      <SiteHeader area="family" current="parents" />
      <main>
        <section className="border-b border-site-line bg-site-paper-2">
          <div className="mx-auto grid max-w-[1440px] gap-8 px-4 pt-10 pb-10 sm:px-8 lg:grid-cols-[1fr_auto] lg:items-end lg:px-20 lg:pt-16 lg:pb-14">
            <div>
              <h1 className="max-w-[760px] font-display text-[34px] leading-[1.1] font-extrabold tracking-[-0.01em] md:text-5xl lg:text-[50px] lg:leading-[1.08]">{t('title')}</h1>
              <p className="mt-3 max-w-[620px] text-[15px] leading-[1.55] text-site-muted md:mt-4 md:text-lg md:leading-[1.6]">{t('lead')}</p>
            </div>
            {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */}
            <img src="/site/mascot-wave.webp" alt="" width={327} height={480} className="site-float hidden w-[150px] lg:block" />
          </div>
        </section>
        <section className="mx-auto max-w-[1440px] px-4 py-10 sm:px-8 lg:px-20 lg:py-14">
          <div className="flex flex-col gap-6 rounded-3xl bg-site-night p-6 text-white md:p-10 lg:flex-row lg:items-center lg:justify-between">
            <div>
              <h2 className="font-display text-2xl leading-[1.2] font-extrabold md:text-3xl">{to('directoryTitle')}</h2>
              <p className="mt-3 max-w-[620px] text-base leading-[1.6] text-site-sky-text">{to('directoryBody')}</p>
            </div>
            <ContactButtons />
          </div>
        </section>
        <StoreHow />
      </main>
      <SiteFooter area="family" />
    </>
  );
}
