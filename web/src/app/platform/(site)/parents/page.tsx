import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { redirect } from 'next/navigation';
import { CenterCard } from '@/features/public-site/ui/CenterCard';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { getDirectory, requestOrigin } from '@/shared/api/server';
import { centerUrl } from '@/shared/urls';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.directory');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/parents' });
}

type Search = { q?: string | string[]; region?: string | string[]; subject?: string | string[]; page?: string | string[] };

function one(value: string | string[] | undefined): string {
  return (Array.isArray(value) ? value[0] : value)?.trim() ?? '';
}

/** Link giữ các bộ lọc đang chọn; đổi bộ lọc thì về trang đầu. */
function link(filters: { q: string; region: string; subject: string }, page = 0): string {
  const params = new URLSearchParams();
  if (filters.q) params.set('q', filters.q);
  if (filters.region) params.set('region', filters.region);
  if (filters.subject) params.set('subject', filters.subject);
  if (page > 0) params.set('page', String(page + 1));
  const query = params.toString();
  return query ? `/parents?${query}` : '/parents';
}

const CHIP = 'inline-flex h-11 items-center rounded-full px-4 text-[15px] font-semibold whitespace-nowrap transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy';
const HOW = ['how1', 'how2', 'how3'] as const;
const MAX_PAGE = 1000;

/**
 * app.moovpark.com/parents: danh bạ trung tâm cho phụ huynh và học sinh. Render ở server, bộ lọc nằm trên URL (form GET
 * và link), nên chạy được khi chưa có JavaScript và chia sẻ được link kết quả. Phụ huynh không có tài khoản ở trang này:
 * mỗi thẻ dẫn sang app của trung tâm (`<slug>.app.moovpark.com`), nơi kích hoạt mã và đăng nhập.
 */
export default async function DirectoryPage({ searchParams }: { searchParams: Promise<Search> }) {
  const raw = await searchParams;
  const filters = { q: one(raw.q), region: one(raw.region), subject: one(raw.subject) };
  // Giới hạn như api (DirectoryController.MAX_PAGE): số quá lớn trên URL không được làm api trả 400.
  const page = Math.min(MAX_PAGE, Math.max(0, (Number.parseInt(one(raw.page), 10) || 1) - 1));
  const [t, directory, origin] = await Promise.all([getTranslations('site.directory'), getDirectory({ ...filters, page }), requestOrigin()]);
  const pages = Math.max(1, Math.ceil(directory.total / directory.size));
  // Trang vượt quá cuối (link cũ, danh bạ đã ngắn lại): về trang cuối thay vì báo "chưa có trung tâm".
  if (page >= pages && page > 0) redirect(link(filters, pages - 1));
  const filtered = Boolean(filters.q || filters.region || filters.subject);
  // Khu vực đang lọc có thể không nằm trong danh sách gợi ý (hiếm, hoặc gõ khác hoa thường trên link chia sẻ): vẫn phải
  // hiện đúng ở ô chọn, nếu không gửi lại form sẽ lặng lẽ bỏ bộ lọc.
  const knownRegion = directory.regions.find((region) => region.toLowerCase() === filters.region.toLowerCase());
  const regionValue = knownRegion ?? filters.region;
  const regionOptions = filters.region && !knownRegion ? [...directory.regions, filters.region] : directory.regions;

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
            itemListElement: directory.items.map((center, i) => ({
              '@type': 'ListItem',
              position: page * directory.size + i + 1,
              item: { '@type': 'EducationalOrganization', name: center.name, url: centerUrl(origin, center.slug, '/'), description: center.description },
            })),
          },
        }}
      />
      <SiteHeader audience="parent" />
      <main>
        <section className="bg-site-cyan-soft">
          <div className="mx-auto grid max-w-[1440px] gap-8 px-4 pt-12 pb-10 sm:px-8 lg:grid-cols-[1fr_auto] lg:items-end lg:px-16 lg:pt-20">
            <div>
              <h1 className="max-w-[760px] text-[34px] leading-[1.1] font-bold tracking-[-0.02em] text-site-ink sm:text-[52px]">{t('title')}</h1>
              <p className="mt-5 max-w-[620px] text-lg leading-7 text-ink">{t('lead')}</p>
            </div>
            {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */}
            <img src="/site/mascot-wave.webp" alt="" width={436} height={640} className="site-float hidden w-[150px] lg:block" />
          </div>
          <form action="/parents" method="get" role="search" className="mx-auto grid max-w-[1440px] gap-3 px-4 pb-10 sm:px-8 md:grid-cols-[1fr_260px_auto] md:items-end lg:px-16 lg:pb-14">
            <label className="flex flex-col gap-2 text-[15px] font-semibold text-site-ink">
              {t('searchLabel')}
              <input
                type="search"
                name="q"
                defaultValue={filters.q}
                maxLength={80}
                placeholder={t('searchPlaceholder')}
                className="h-14 rounded-xl border-2 border-transparent bg-white px-4 text-base font-normal text-ink outline-none placeholder:text-muted focus:border-site-navy"
              />
            </label>
            <label className="flex flex-col gap-2 text-[15px] font-semibold text-site-ink">
              {t('regionLabel')}
              <select name="region" defaultValue={regionValue} className="h-14 rounded-xl border-2 border-transparent bg-white px-3 text-base font-normal text-ink outline-none focus:border-site-navy">
                <option value="">{t('regionAll')}</option>
                {regionOptions.map((region) => (
                  <option key={region} value={region}>
                    {region}
                  </option>
                ))}
              </select>
            </label>
            {filters.subject ? <input type="hidden" name="subject" value={filters.subject} /> : null}
            <button type="submit" className="h-14 rounded-xl bg-site-navy px-8 text-base font-bold text-white transition-transform duration-150 hover:-translate-y-0.5 active:translate-y-px focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy">
              {t('submit')}
            </button>
          </form>
        </section>

        <section className="mx-auto max-w-[1440px] px-4 py-10 sm:px-8 lg:px-16 lg:py-14">
          {directory.subjects.length > 0 ? (
            <nav aria-label={t('subjectsLabel')} className="-mx-4 flex gap-2 overflow-x-auto px-4 pb-2 sm:mx-0 sm:flex-wrap sm:px-0">
              <Link href={link({ ...filters, subject: '' })} aria-current={filters.subject ? undefined : 'true'} className={`${CHIP} ${filters.subject ? 'bg-site-paper text-site-ink hover:bg-site-cyan-soft' : 'bg-site-navy text-white'}`}>
                {t('subjectAll')}
              </Link>
              {directory.subjects.map((subject) => {
                const active = subject.toLowerCase() === filters.subject.toLowerCase();
                return (
                  <Link key={subject} href={link({ ...filters, subject })} aria-current={active ? 'true' : undefined} className={`${CHIP} ${active ? 'bg-site-navy text-white' : 'bg-site-paper text-site-ink hover:bg-site-cyan-soft'}`}>
                    {subject}
                  </Link>
                );
              })}
            </nav>
          ) : null}

          <h2 className="mt-8 text-2xl leading-8 font-bold text-site-ink sm:text-[28px]">{t('count', { count: directory.total })}</h2>

          {directory.items.length > 0 ? (
            <ul className="mt-6 grid gap-5 sm:grid-cols-2 xl:grid-cols-3">
              {directory.items.map((center) => (
                <CenterCard key={center.slug} center={center} href={centerUrl(origin, center.slug, '/')} openLabel={t('open')} />
              ))}
            </ul>
          ) : (
            <div className="mt-6 flex flex-col items-start gap-5 rounded-[20px] bg-site-paper p-8">
              <p className="max-w-[560px] text-lg leading-7 text-ink">{filtered ? t('emptyFiltered') : t('emptyAll')}</p>
              {filtered ? (
                <Link href="/parents" className="inline-flex h-12 items-center rounded-xl bg-site-navy px-5 text-[15px] font-bold text-white focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy">
                  {t('clear')}
                </Link>
              ) : null}
            </div>
          )}

          {pages > 1 ? (
            <nav aria-label={t('paginationLabel')} className="mt-10 flex items-center justify-between gap-4">
              {page > 0 ? (
                <Link href={link(filters, page - 1)} rel="prev" className={`${CHIP} bg-site-paper text-site-ink hover:bg-site-cyan-soft`}>
                  {t('prev')}
                </Link>
              ) : (
                <span />
              )}
              <p className="num text-[15px] font-medium text-muted">{t('pageOf', { page: Math.min(page + 1, pages), pages })}</p>
              {page + 1 < pages ? (
                <Link href={link(filters, page + 1)} rel="next" className={`${CHIP} bg-site-paper text-site-ink hover:bg-site-cyan-soft`}>
                  {t('next')}
                </Link>
              ) : (
                <span />
              )}
            </nav>
          ) : null}
        </section>

        <section className="bg-site-navy-deep text-white">
          <div className="mx-auto grid max-w-[1440px] gap-10 px-4 py-16 sm:px-8 lg:grid-cols-[5fr_7fr] lg:gap-16 lg:px-16 lg:py-24">
            <div>
              <h2 className="max-w-[440px] text-[32px] leading-[1.12] font-bold tracking-[-0.02em] sm:text-[40px]">{t('howTitle')}</h2>
              <p className="mt-4 max-w-[440px] text-lg leading-7 text-site-sky-text">{t('howLead')}</p>
            </div>
            <ol className="flex flex-col gap-6">
              {HOW.map((step) => (
                <li key={step}>
                  <h3 className="text-xl leading-7 font-bold text-site-cyan">{t(`${step}Title`)}</h3>
                  <p className="mt-1 text-base leading-6 text-site-sky-text">{t(`${step}Body`)}</p>
                </li>
              ))}
            </ol>
          </div>
        </section>

        <section className="mx-auto flex max-w-[1440px] flex-col items-start gap-4 px-4 py-16 sm:px-8 md:flex-row md:items-center md:justify-between lg:px-16 lg:py-20">
          <div>
            <h2 className="text-2xl leading-8 font-bold text-site-ink">{t('ownerTitle')}</h2>
            <p className="mt-2 max-w-[560px] text-base leading-6 text-ink">{t('ownerBody')}</p>
          </div>
          <Link href="/" className="inline-flex h-12 shrink-0 items-center rounded-xl bg-site-paper px-5 text-[15px] font-bold text-site-ink hover:bg-site-cyan-soft focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy">
            {t('ownerCta')}
          </Link>
        </section>
      </main>
      <SiteFooter />
    </>
  );
}
