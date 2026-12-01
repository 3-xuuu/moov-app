import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { redirect } from 'next/navigation';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { ContactButtons } from '@/features/public-site/ui/ContactLinks';
import { CenterCard } from '@/features/public-site/ui/CenterCard';
import { JsonLd, pageMetadata, SITE_ORIGIN } from '@/features/public-site/seo';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE, FOCUS, H2, LEAD } from '@/features/public-site/ui/styles';
import { getDirectory, requestOrigin } from '@/shared/api/server';
import { centerUrl } from '@/shared/urls';
import { worldForCenter } from '@/features/public-site/worlds';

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

const CHIP = 'inline-flex h-11 items-center rounded-full border px-4 font-display text-sm font-bold whitespace-nowrap transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy';
const HOW = ['how1', 'how2', 'how3'] as const;
const MAX_PAGE = 1000;

/**
 * app.moovpark.com/parents: danh bạ trung tâm cho phụ huynh và học sinh. Render ở server, bộ lọc nằm trên URL (form GET
 * và link), nên chạy được khi chưa có JavaScript và chia sẻ được link kết quả. Phụ huynh không có tài khoản ở trang này:
 * mỗi thẻ dẫn sang app của trung tâm (`<slug>.app.moovpark.com`), nơi kích hoạt mã và đăng nhập.
 */
export default async function DirectoryPage({ searchParams }: { searchParams: Promise<Search> }) {
  if (siteWithoutApi()) return <OfflineDirectory />;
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
              item: { '@type': 'EducationalOrganization', name: center.name, url: `${center.origin || centerUrl(origin, center.slug, '')}/`, description: center.description },
            })),
          },
        }}
      />
      <SiteHeader area="family" current="parents" />
      <main>
        <section className="border-b border-site-line bg-site-paper-2">
          <div className="mx-auto grid max-w-[1440px] gap-8 px-4 pt-10 pb-8 sm:px-8 lg:grid-cols-[1fr_auto] lg:items-end lg:px-20 lg:pt-16">
            <div>
              <h1 className="max-w-[760px] font-display text-[34px] leading-[1.1] font-extrabold tracking-[-0.01em] md:text-5xl lg:text-[50px] lg:leading-[1.08]">{t('title')}</h1>
              <p className="mt-3 max-w-[620px] text-[15px] leading-[1.55] text-site-muted md:mt-4 md:text-lg md:leading-[1.6]">{t('lead')}</p>
            </div>
            {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */}
            <img src="/site/mascot-wave.webp" alt="" width={436} height={640} className="site-float hidden w-[150px] lg:block" />
          </div>
          <form action="/parents" method="get" role="search" className="mx-auto grid max-w-[1440px] gap-3 px-4 pb-10 sm:px-8 md:grid-cols-[1fr_260px_auto] md:items-end lg:px-20 lg:pb-14">
            <label className="flex flex-col gap-2 font-display text-[13px] font-bold text-site-text-2">
              {t('searchLabel')}
              <input
                type="search"
                name="q"
                defaultValue={filters.q}
                maxLength={80}
                placeholder={t('searchPlaceholder')}
                className="h-14 rounded-[14px] border-2 border-site-line-2 bg-white px-4 font-body text-base font-normal text-site-text outline-none placeholder:text-site-muted focus:border-site-navy focus:shadow-[0_0_0_5px_rgba(47,111,224,0.14)]"
              />
            </label>
            <label className="flex flex-col gap-2 font-display text-[13px] font-bold text-site-text-2">
              {t('regionLabel')}
              <select name="region" defaultValue={regionValue} className="h-14 rounded-[14px] border-2 border-site-line-2 bg-white px-3 font-body text-base font-normal text-site-text outline-none focus:border-site-navy focus:shadow-[0_0_0_5px_rgba(47,111,224,0.14)]">
                <option value="">{t('regionAll')}</option>
                {regionOptions.map((region) => (
                  <option key={region} value={region}>
                    {region}
                  </option>
                ))}
              </select>
            </label>
            {filters.subject ? <input type="hidden" name="subject" value={filters.subject} /> : null}
            <button type="submit" className={`${BTN_ORANGE} h-14 px-8 text-base ${FOCUS}`}>
              {t('submit')}
            </button>
          </form>
        </section>

        <section className="site-reveal mx-auto max-w-[1440px] px-4 py-10 sm:px-8 lg:px-20 lg:py-14">
          {directory.subjects.length > 0 ? (
            <nav aria-label={t('subjectsLabel')} className="-mx-4 flex gap-2 overflow-x-auto px-4 pb-2 sm:mx-0 sm:flex-wrap sm:px-0">
              <Link href={link({ ...filters, subject: '' })} aria-current={filters.subject ? undefined : 'true'} className={`${CHIP} ${filters.subject ? 'border-site-line-2 bg-white text-site-text-2 hover:border-site-navy' : 'border-site-night bg-site-night text-white'}`}>
                {t('subjectAll')}
              </Link>
              {directory.subjects.map((subject) => {
                const active = subject.toLowerCase() === filters.subject.toLowerCase();
                return (
                  <Link key={subject} href={link({ ...filters, subject })} aria-current={active ? 'true' : undefined} className={`${CHIP} gap-2 pl-2 ${active ? 'border-site-night bg-site-night text-white' : 'border-site-line-2 bg-white text-site-text-2 hover:border-site-navy'}`}>
                    {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh nhỏ (AGENTS.md, mục Giao diện) */}
                    <img src={`/site/${worldForCenter([subject], subject).planet}.webp`} alt="" width={190} height={190} className="size-7 object-contain" />
                    {subject}
                  </Link>
                );
              })}
            </nav>
          ) : null}

          <h2 className="mt-8 font-display text-2xl leading-8 font-extrabold sm:text-[28px]">{t('count', { count: directory.total })}</h2>

          {directory.items.length > 0 ? (
            <ul className="site-reveal mt-6 grid gap-5 sm:grid-cols-2 xl:grid-cols-3">
              {directory.items.map((center) => (
                <CenterCard key={center.slug} center={center} href={`/parents/${center.slug}`} appHost={new URL(`${center.origin || centerUrl(origin, center.slug, '')}/`).host} labels={{ open: t('open'), subjects: t('subjects'), appAddress: t('appAddress') }} />
              ))}
            </ul>
          ) : (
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
          )}

          {pages > 1 ? (
            <nav aria-label={t('paginationLabel')} className="mt-10 flex items-center justify-between gap-4">
              {page > 0 ? (
                <Link href={link(filters, page - 1)} rel="prev" className={`${CHIP} border-site-line-2 bg-white text-site-text-2 hover:border-site-navy`}>
                  {t('prev')}
                </Link>
              ) : (
                <span />
              )}
              <p className="num text-[15px] font-medium text-site-muted">{t('pageOf', { page: Math.min(page + 1, pages), pages })}</p>
              {page + 1 < pages ? (
                <Link href={link(filters, page + 1)} rel="next" className={`${CHIP} border-site-line-2 bg-white text-site-text-2 hover:border-site-navy`}>
                  {t('next')}
                </Link>
              ) : (
                <span />
              )}
            </nav>
          ) : null}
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
