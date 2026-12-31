import type { Metadata } from 'next';
import { getLocale, getTranslations } from 'next-intl/server';
import { htmlLang } from '@/i18n/config';
import Link from 'next/link';
import { notFound, redirect } from 'next/navigation';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { isCategory } from '@/features/public-site/categories';
import { courseHref } from '@/features/public-site/courses/data';
import { JsonLd, pageMetadata, pageUrl, SITE_ORIGIN } from '@/features/public-site/seo';
import { CategoryChips, CourseGrid, PAGE_LINK, StoreEmpty, StorePager, StoreSearch } from '@/features/public-site/ui/CourseStore';
import { ArrowRightIcon } from '@/features/public-site/ui/icons';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { WRAP } from '@/features/public-site/ui/styles';
import { viewerCountry } from '@/features/public-site/viewerCountry';
import { getCatalog, requestOrigin } from '@/shared/api/server';

type Params = { category: string };
type Search = { q?: string | string[]; country?: string | string[]; page?: string | string[] };

const one = (value: string | string[] | undefined): string => (Array.isArray(value) ? value[0] : value)?.trim() ?? '';
const MAX_PAGE = 1000;

export async function generateMetadata({ params }: { params: Promise<Params> }): Promise<Metadata> {
  const { category } = await params;
  const t = await getTranslations('site.directory');
  if (!isCategory(category)) return { title: t('metaTitle'), robots: { index: false } };
  const name = t(`categories.${category}`);
  return pageMetadata({ title: t('categoryMetaTitle', { category: name }), description: t('categoryMetaDescription', { category: name }), path: `/parents/category/${category}` });
}

/** app.moovpark.com/parents/category/<phân hệ>: khoá của một phân hệ bán ở nước của khách. Phân hệ chưa có khoá báo "sắp có". */
export default async function CategoryPage({ params, searchParams }: { params: Promise<Params>; searchParams: Promise<Search> }) {
  const [{ category }, raw] = await Promise.all([params, searchParams]);
  if (!isCategory(category)) notFound();
  // Chưa có backend thì không có danh mục: về trang khám phá, ở đó có lời báo sắp mở.
  if (siteWithoutApi()) redirect('/parents');
  const q = one(raw.q).slice(0, 80);
  const urlCountry = one(raw.country).toUpperCase();
  const fromUrl = /^[A-Z]{2}$/.test(urlCountry) ? urlCountry : '';
  const page = Math.min(MAX_PAGE, Math.max(0, (Number.parseInt(one(raw.page), 10) || 1) - 1));
  const country = await viewerCountry(fromUrl);
  const lang = await getLocale();
  const [t, origin, catalog] = await Promise.all([getTranslations('site.directory'), requestOrigin(), getCatalog({ category, q, country, page, lang })]);
  const pages = Math.max(1, Math.ceil(catalog.total / catalog.size));
  const link = (next: number) => {
    const search = new URLSearchParams();
    if (q) search.set('q', q);
    if (fromUrl) search.set('country', fromUrl);
    if (next > 0) search.set('page', String(next + 1));
    return `/parents/category/${category}${search.size ? `?${search}` : ''}`;
  };
  if (page >= pages && page > 0) redirect(link(pages - 1));
  const name = t(`categories.${category}`);
  const home = fromUrl ? `/parents?country=${fromUrl}` : '/parents';

  return (
    <>
      {catalog.items.length > 0 ? (
        <JsonLd
          data={{
            '@context': 'https://schema.org',
            '@type': 'CollectionPage',
            name: t('categoryMetaTitle', { category: name }),
            url: await pageUrl(`/parents/category/${category}`),
            inLanguage: htmlLang(await getLocale()),
            mainEntity: {
              '@type': 'ItemList',
              numberOfItems: catalog.total,
              itemListElement: catalog.items.map((course, i) => ({ '@type': 'ListItem', position: page * catalog.size + i + 1, name: course.title, url: `${SITE_ORIGIN}${courseHref(course.centerSlug, course.courseId)}` })),
            },
          }}
        />
      ) : null}
      <SiteHeader area="family" current="parents" />
      <main>
        <div className={`${WRAP} pt-4 pb-14 lg:pt-8 lg:pb-20`}>
          <Link href={home} className={`${PAGE_LINK} mb-3 gap-2`}>
            <ArrowRightIcon size={16} stroke={2.4} className="rotate-180" />
            {t('back')}
          </Link>
          <div className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between lg:gap-10">
            <h1 className="font-display text-[clamp(26px,8vw,34px)] leading-[1.15] font-extrabold tracking-[-0.01em] md:text-[44px]">{name}</h1>
            <StoreSearch action={`/parents/category/${category}`} q={q} country={country} />
          </div>
          <div className="mt-5">
            <CategoryChips active={category} href={(next) => `/parents/category/${next}${fromUrl ? `?country=${fromUrl}` : ''}`} />
          </div>
          {country ? null : <p className="mt-3 text-[15px] leading-[1.55] font-semibold text-site-navy">{t('unknownCountry')}</p>}

          {catalog.items.length > 0 ? (
            <>
              <h2 className="mt-4 font-display text-2xl leading-8 font-extrabold">{t('count', { count: catalog.total })}</h2>
              <CourseGrid courses={catalog.items} links={{ origin, country, urlCountry: fromUrl }} />
              <StorePager page={page} pages={pages} href={link} />
            </>
          ) : q ? (
            <StoreEmpty body={t('emptyFiltered')} action={{ href: `/parents/category/${category}`, label: t('clear') }} />
          ) : (
            <StoreEmpty title={t('soonTitle', { category: name })} body={t('soonBody')} action={{ href: home, label: t('back') }} />
          )}
        </div>
      </main>
      <SiteFooter area="family" />
    </>
  );
}
