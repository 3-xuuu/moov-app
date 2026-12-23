import type { Metadata } from 'next';
import { getLocale, getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { redirect } from 'next/navigation';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { ContactButtons } from '@/features/public-site/ui/ContactLinks';
import { CenterRow, CenterSection, FeaturedRail, SubjectChips } from '@/features/public-site/ui/CenterStore';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { ChevronIcon, SearchIcon } from '@/features/public-site/ui/icons';
import { BTN_ORANGE, BTN_OUTLINE, FOCUS, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';
import { getBrowsePage, getDirectory, requestOrigin } from '@/shared/api/server';
import { countryName } from '@/shared/countries';
import { centerUrl } from '@/shared/urls';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.directory');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/parents' });
}

type Search = { q?: string | string[]; country?: string | string[]; subject?: string | string[]; page?: string | string[]; view?: string | string[] };

function one(value: string | string[] | undefined): string {
  return (Array.isArray(value) ? value[0] : value)?.trim() ?? '';
}

/** Link giữ các bộ lọc đang chọn; đổi bộ lọc thì về trang đầu. `all`: danh sách đầy đủ (`view=all`) thay vì trang khám phá. */
function link(filters: { q: string; country: string; subject: string }, page = 0, all = false): string {
  const params = new URLSearchParams();
  if (filters.q) params.set('q', filters.q);
  if (filters.country) params.set('country', filters.country);
  if (filters.subject) params.set('subject', filters.subject);
  if (page > 0) params.set('page', String(page + 1));
  else if (all && !params.size) params.set('view', 'all');
  const query = params.toString();
  return query ? `/parents?${query}` : '/parents';
}

const PAGE_LINK = 'inline-flex h-11 items-center rounded-full border border-site-line-2 bg-white px-4 font-display text-sm font-bold whitespace-nowrap text-site-text-2 transition-colors duration-150 hover:border-site-navy focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy';
const FIELD = 'h-12 rounded-full border border-site-line bg-site-paper-2 font-body text-base font-normal text-site-text outline-none focus:border-site-navy focus:bg-white focus:shadow-[0_0_0_4px_rgba(47,111,224,0.14)]';
const HOW = ['how1', 'how2', 'how3'] as const;
const MAX_PAGE = 1000;
/**
 * Trang khám phá chia mục ở web từ danh sách chưa lọc: mỗi lượt gọi 48 trung tâm (trần `size` của api), tối đa 4 lượt, từ lượt
 * thứ hai lấy ở `getBrowsePage` (nhớ 60 giây). Không gọi riêng cho từng mục: mười mục là mười lượt trong hạn mức
 * `directory.searches_per_minute` của một IP cho mỗi lần mở trang.
 */
const BROWSE_SIZE = 48;
const BROWSE_PAGES = 4;
const FEATURED = 6;
const SECTION_ITEMS = 12;
const SUBJECT_SECTIONS = 6;
const COUNTRY_SECTIONS = 4;
const COUNTRY_CODE = /^[A-Z]{2}$/;

/**
 * app.moovpark.com/parents: danh bạ trung tâm cho phụ huynh và học sinh, bày kiểu App Store. Không lọc gì thì là trang khám
 * phá (thẻ lớn, mục theo môn và quốc gia); có từ khoá, quốc gia, môn, `view=all` hay số trang thì là danh sách kết quả. Render
 * ở server, bộ lọc nằm trên URL (form GET và link) nên chia sẻ được link kết quả. Phụ
 * huynh không có tài khoản ở trang này: kích hoạt mã và đăng nhập nằm ở app của trung tâm (`<slug>.app.moovpark.com`).
 */
export default async function DirectoryPage({ searchParams }: { searchParams: Promise<Search> }) {
  if (siteWithoutApi()) return <OfflineDirectory />;
  const raw = await searchParams;
  const country = one(raw.country).toUpperCase();
  // Không phải mã nước (gõ tay trên URL) thì coi như không lọc.
  const filters = { q: one(raw.q), country: COUNTRY_CODE.test(country) ? country : '', subject: one(raw.subject) };
  // Giới hạn như api (DirectoryController.MAX_PAGE): số quá lớn trên URL không được làm api trả 400.
  const page = Math.min(MAX_PAGE, Math.max(0, (Number.parseInt(one(raw.page), 10) || 1) - 1));
  const filtered = Boolean(filters.q || filters.country || filters.subject);
  const listing = filtered || one(raw.view) === 'all' || page > 0;
  const [t, locale, directory, origin] = await Promise.all([getTranslations('site.directory'), getLocale(), getDirectory({ ...filters, page, size: listing ? undefined : BROWSE_SIZE }), requestOrigin()]);
  const pages = Math.max(1, Math.ceil(directory.total / directory.size));
  // Trang vượt quá cuối (link cũ, danh bạ đã ngắn lại): về trang cuối thay vì báo "chưa có trung tâm".
  if (page >= pages && page > 0) redirect(link(filters, pages - 1, true));
  const more = listing ? [] : await Promise.all(Array.from({ length: Math.min(pages, BROWSE_PAGES) - 1 }, (_, i) => getBrowsePage(i + 1, BROWSE_SIZE)));
  // Các trang sau có thể cũ hơn trang đầu tới 60 giây: danh bạ vừa đổi thì một trung tâm nằm ở cả hai trang, chỉ giữ lần đầu.
  const seen = new Set<string>();
  const centers = [...directory.items, ...more.flatMap((next) => next?.items ?? [])].filter((center) => !seen.has(center.slug) && seen.add(center.slug));
  // Quốc gia đang lọc có thể chưa có trung tâm nào (link cũ): vẫn phải hiện ở ô chọn, nếu không gửi lại form sẽ lặng lẽ bỏ bộ lọc.
  const countries = filters.country && !directory.countries.includes(filters.country) ? [...directory.countries, filters.country] : directory.countries;
  // Môn đang lọc cũng vậy: thiếu chip của nó thì trang trông như không lọc môn nào.
  const subjects = filters.subject && !directory.subjects.some((subject) => subject.toLowerCase() === filters.subject.toLowerCase()) ? [filters.subject, ...directory.subjects] : directory.subjects;
  const hosts = Object.fromEntries(centers.slice(0, FEATURED).map((center) => [center.slug, new URL(`${center.origin || centerUrl(origin, center.slug, '')}/`).host]));
  const labels = { view: t('view'), prev: t('scrollPrev'), next: t('scrollNext') };
  const same = (a: string, b: string) => a.toLowerCase() === b.toLowerCase();
  // Thứ tự môn và quốc gia theo api (nhiều trung tâm trước). Cả danh bạ ở một nước thì không có mục theo nước (trùng "Tất cả
  // trung tâm"). Nước chỉ có một trung tâm cũng không thành mục, vẫn chọn được ở ô quốc gia; chưa lấy đủ danh bạ thì chưa biết
  // nước đó có mấy trung tâm, nên một hàng cũng giữ mục (tiêu đề dẫn sang danh sách đầy đủ).
  const countryMin = centers.length < directory.total ? 1 : 2;
  const countrySections = directory.countries.length > 1 ? directory.countries.slice(0, COUNTRY_SECTIONS) : [];
  const sections = listing
    ? []
    : [
        { title: t('allCenters'), href: link(filters, 0, true), centers, min: 1 },
        ...directory.subjects.slice(0, SUBJECT_SECTIONS).map((subject) => ({ title: subject, href: link({ ...filters, subject }), centers: centers.filter((center) => center.subjects.some((s) => same(s, subject))), min: 1 })),
        ...countrySections.map((code) => ({ title: t('inCountry', { country: countryName(code, locale) }), href: link({ ...filters, country: code }), centers: centers.filter((center) => center.country === code), min: countryMin })),
      ].filter((section) => section.centers.length >= section.min);

  return (
    <>
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@type': 'CollectionPage',
          name: t('metaTitle'),
          description: t('metaDescription'),
          url: `${SITE_ORIGIN}/parents`,
          mainEntity: {
            '@type': 'ItemList',
            numberOfItems: directory.total,
            itemListElement: centers.map((center, i) => ({
              '@type': 'ListItem',
              position: page * directory.size + i + 1,
              item: { '@type': 'EducationalOrganization', name: center.name, url: `${center.origin || centerUrl(origin, center.slug, '')}/`, description: center.description },
            })),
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
            <form action="/parents" method="get" role="search" className="grid grid-cols-[1fr_auto] gap-2 sm:grid-cols-[1fr_200px_auto] lg:w-[620px] lg:shrink-0">
              <label className="relative col-span-2 block sm:col-span-1">
                <span className="sr-only">{t('searchLabel')}</span>
                <SearchIcon size={18} className="pointer-events-none absolute top-1/2 left-4 -translate-y-1/2 text-site-muted" />
                <input type="search" name="q" defaultValue={filters.q} maxLength={80} placeholder={t('searchPlaceholder')} className={`${FIELD} w-full pr-4 pl-11 placeholder:text-site-muted`} />
              </label>
              <label className="relative min-w-0">
                <span className="sr-only">{t('countryLabel')}</span>
                <select name="country" defaultValue={filters.country} className={`${FIELD} w-full cursor-pointer appearance-none truncate pr-10 pl-4`}>
                  <option value="">{t('countryAll')}</option>
                  {countries.map((code) => (
                    <option key={code} value={code}>
                      {countryName(code, locale)}
                    </option>
                  ))}
                </select>
                <ChevronIcon dir="right" size={18} stroke={2.4} className="pointer-events-none absolute top-1/2 right-4 -translate-y-1/2 rotate-90 text-site-muted" />
              </label>
              {filters.subject ? <input type="hidden" name="subject" value={filters.subject} /> : null}
              <button type="submit" className={`${BTN_ORANGE} h-12 rounded-full px-6 text-[15px] ${FOCUS}`}>
                {t('submit')}
              </button>
            </form>
          </div>

          {subjects.length > 0 ? (
            <div className="mt-5">
              <SubjectChips
                label={t('subjectsLabel')}
                allLabel={t('subjectAll')}
                allHref={link({ ...filters, subject: '' })}
                chips={subjects.map((subject) => ({ name: subject, href: link({ ...filters, subject }), active: same(subject, filters.subject) }))}
              />
            </div>
          ) : null}

          {listing ? (
            <div className="mt-4 flex flex-wrap items-center justify-between gap-3">
              <h2 className="font-display text-2xl leading-8 font-extrabold">{t('count', { count: directory.total })}</h2>
              {/* Không có kết quả thì nút xoá bộ lọc nằm trong khối báo trống bên dưới. */}
              {directory.items.length > 0 ? (
                <Link href="/parents" className={PAGE_LINK}>
                  {filtered ? t('clear') : t('back')}
                </Link>
              ) : null}
            </div>
          ) : null}

          {directory.items.length === 0 ? (
            <div className="mt-6 flex flex-col items-start gap-6 rounded-3xl bg-site-paper-2 p-8 sm:flex-row sm:items-center">
              {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh (AGENTS.md, mục Giao diện) */}
              <img src="/site/mascot-wave.webp" alt="" width={436} height={640} className="site-float w-[88px] shrink-0" />
              <div className="flex flex-col items-start gap-5">
                <p className="max-w-[560px] text-lg leading-7 text-site-text-2">{filtered ? t('emptyFiltered') : t('emptyAll')}</p>
                {filtered ? (
                  <Link href="/parents" className={`${BTN_OUTLINE} h-12 px-5 text-[15px] ${FOCUS}`}>
                    {t('clear')}
                  </Link>
                ) : null}
              </div>
            </div>
          ) : listing ? (
            <ul className="mt-3 grid gap-x-6 sm:grid-cols-2 xl:grid-cols-3">
              {directory.items.map((center) => (
                <CenterRow key={center.slug} center={center} view={t('view')} detail />
              ))}
            </ul>
          ) : (
            <>
              <div className="mt-2">
                <FeaturedRail title={t('featured')} centers={centers.slice(0, FEATURED)} hosts={hosts} fallbackEyebrow={t('eyebrow')} appAddress={t('appAddress')} labels={labels} />
              </div>
              <div className="mt-10 flex flex-col gap-10">
                {sections.map((section) => (
                  <CenterSection key={section.href} title={section.title} href={section.href} seeAll={t('seeAll')} centers={section.centers.slice(0, SECTION_ITEMS)} labels={labels} />
                ))}
              </div>
            </>
          )}

          {listing && pages > 1 ? (
            <nav aria-label={t('paginationLabel')} className="mt-10 flex items-center justify-between gap-4">
              {page > 0 ? (
                <Link href={link(filters, page - 1, true)} rel="prev" className={PAGE_LINK}>
                  {t('prev')}
                </Link>
              ) : (
                <span />
              )}
              <p className="num text-[15px] font-medium text-site-muted">{t('pageOf', { page: Math.min(page + 1, pages), pages })}</p>
              {page + 1 < pages ? (
                <Link href={link(filters, page + 1)} rel="next" className={PAGE_LINK}>
                  {t('next')}
                </Link>
              ) : (
                <span />
              )}
            </nav>
          ) : null}
        </div>

        <section className="bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
          <div className="site-reveal mx-auto grid max-w-[1440px] gap-10 px-4 py-10 sm:px-8 md:py-[88px] lg:grid-cols-[5fr_7fr] lg:gap-16 lg:px-20">
            <div>
              <h2 className={`${H2} max-w-[440px]`}>{t('howTitle')}</h2>
              <p className={`${LEAD} max-w-[440px] text-site-sky-text`}>{t('howLead')}</p>
            </div>
            <ol className="flex flex-col gap-3.5">
              {HOW.map((step, index) => (
                <li key={step} className="flex items-start gap-4 rounded-[10px] border border-white/15 bg-white/[0.06] p-4 md:p-5">
                  <span aria-hidden="true" className="grid size-[30px] shrink-0 place-items-center rounded-full bg-site-orange font-display text-sm font-extrabold text-site-night shadow-[0_3px_0_var(--site-orange-edge)]">
                    {index + 1}
                  </span>
                  <div>
                    <h3 className="font-display text-lg leading-[1.3] font-bold">{t(`${step}Title`)}</h3>
                    <p className="mt-1 text-[15px] leading-[1.55] text-site-sky-text">{t(`${step}Body`)}</p>
                  </div>
                </li>
              ))}
            </ol>
          </div>
        </section>

      </main>
      <SiteFooter area="family" />
    </>
  );
}

/**
 * /parents khi chưa có backend (apiMode.ts): danh bạ đọc từ api nên chưa hiện được. Giữ tiêu đề và cách vào học, thay lưới
 * trung tâm bằng lời báo sắp mở và kênh liên hệ của Moov; không gọi api, không có JSON-LD danh sách.
 */
async function OfflineDirectory() {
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
        <section className="bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
          <div className="site-reveal mx-auto grid max-w-[1440px] gap-10 px-4 py-10 sm:px-8 md:py-[88px] lg:grid-cols-[5fr_7fr] lg:gap-16 lg:px-20">
            <div>
              <h2 className={`${H2} max-w-[440px]`}>{t('howTitle')}</h2>
              <p className={`${LEAD} max-w-[440px] text-site-sky-text`}>{t('howLead')}</p>
            </div>
            <ol className="flex flex-col gap-3.5">
              {HOW.map((step, index) => (
                <li key={step} className="flex items-start gap-4 rounded-[10px] border border-white/15 bg-white/[0.06] p-4 md:p-5">
                  <span aria-hidden="true" className="grid size-[30px] shrink-0 place-items-center rounded-full bg-site-orange font-display text-sm font-extrabold text-site-night shadow-[0_3px_0_var(--site-orange-edge)]">
                    {index + 1}
                  </span>
                  <div>
                    <h3 className="font-display text-lg leading-[1.3] font-bold">{t(`${step}Title`)}</h3>
                    <p className="mt-1 text-[15px] leading-[1.55] text-site-sky-text">{t(`${step}Body`)}</p>
                  </div>
                </li>
              ))}
            </ol>
          </div>
        </section>
      </main>
      <SiteFooter area="family" />
    </>
  );
}
