import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useId, type CSSProperties } from 'react';
import type { StoreCourse } from '@/shared/api/server';
import { formatUsd, usdFor } from '@/shared/price';
import { centerUrl } from '@/shared/urls';
import { planetImage, WORLD_BACKDROP, worldMapImg, worldOfCourse } from '@/shared/worlds';
import { CATEGORIES, CATEGORY_PLANET, isCategory, type Category } from '../categories';
import { buyHref, courseHref } from '../courses/data';
import { CountryPicker } from './CountryPicker';
import { ChevronIcon, SearchIcon } from './icons';
import { Rail } from './Rail';
import { BTN_ORANGE, BTN_OUTLINE, FOCUS, H2, LEAD } from './styles';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh và ảnh từ bucket công khai, không qua image optimizer (AGENTS.md) */

/**
 * Các khối của trang tìm khoá `/parents`, bày kiểu App Store: ô phân hệ, thẻ lớn vuốt ngang, rồi từng mục là danh sách hàng. Danh sách chỉ có
 * khoá học; trung tâm nào dạy thì mở trang khoá mới thấy.
 */

const FOCUS_RING = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';
const FIELD = 'h-12 rounded-full border border-site-line bg-site-paper-2 font-body text-base font-normal text-site-text outline-none focus:border-site-navy focus:bg-white focus:shadow-[0_0_0_4px_rgba(47,111,224,0.14)]';

export const PAGE_LINK = `inline-flex h-11 items-center rounded-full border border-site-line-2 bg-white px-4 font-display text-sm font-bold whitespace-nowrap text-site-text-2 transition-colors duration-150 hover:border-site-navy ${FOCUS_RING}`;

export type RailLabels = { prev: string; next: string };

/** Phần chung của link trên mọi thẻ khoá. `urlCountry` chỉ có khi URL đang có `?country=`; `country` là nước đang xem, để trang mua chọn sẵn. */
export type StoreLinks = { origin: string; country: string; urlCountry: string };

/** Ô tìm và ô nước. Form GET nên không cần JavaScript; có JavaScript thì đổi nước là mở lại trang ngay. */
export function StoreSearch({ action, q, country }: { action: string; q: string; country: string }) {
  const t = useTranslations('site.directory');
  const locale = useLocale();
  return (
    <form action={action} method="get" role="search" className="grid grid-cols-[1fr_auto] gap-2 sm:grid-cols-[1fr_220px_auto] lg:w-[640px] lg:shrink-0">
      <label className="relative col-span-2 block sm:col-span-1">
        <span className="sr-only">{t('searchLabel')}</span>
        <SearchIcon size={18} className="pointer-events-none absolute top-1/2 left-4 -translate-y-1/2 text-site-muted" />
        <input key={q} type="search" name="q" defaultValue={q} maxLength={80} placeholder={t('searchPlaceholder')} className={`${FIELD} w-full pr-4 pl-11 placeholder:text-site-muted`} />
      </label>
      <CountryPicker value={country} locale={locale} label={t('countryLabel')} placeholder={t('countryPlaceholder')} className={`${FIELD} w-full cursor-pointer appearance-none truncate pr-10 pl-4`} />
      <button type="submit" className={`${BTN_ORANGE} h-12 rounded-full px-6 text-[15px] ${FOCUS}`}>
        {t('submit')}
      </button>
    </form>
  );
}

/** Sáu ô phân hệ. Phân hệ chưa có khoá ở nước đang xem vẫn bấm được, ghi "Sắp có". */
export function CategoryTiles({ counts, href }: { counts: Record<string, number>; href: (category: Category) => string }) {
  const t = useTranslations('site.directory');
  return (
    <nav aria-label={t('categoriesLabel')}>
      <ul className="grid grid-cols-2 gap-2.5 sm:grid-cols-3 sm:gap-3 lg:grid-cols-6">
        {CATEGORIES.map((category) => {
          const count = counts[category] ?? 0;
          return (
            <li key={category}>
              <Link href={href(category)} className={`flex h-full min-h-16 flex-wrap items-center gap-2.5 rounded-2xl bg-site-paper-2 p-3 transition-transform duration-150 hover:-translate-y-px motion-reduce:transition-none lg:flex-col lg:flex-nowrap lg:items-start lg:gap-3 lg:p-4 ${FOCUS_RING}`}>
                <img src={`/site/${CATEGORY_PLANET[category]}.webp`} alt="" width={190} height={190} className={`size-10 shrink-0 object-contain lg:size-14 ${count ? '' : 'opacity-55 grayscale'}`} />
                {/* Từ dài không vừa cạnh hình thì cả khối chữ xuống dưới, không cắt giữa từ. */}
                <span className="min-w-min flex-1 basis-0 lg:flex-none lg:basis-auto">
                  <span className="block font-display text-[15px] leading-[1.25] font-extrabold break-words text-site-text">{t(`categories.${category}`)}</span>
                  <span className="block text-[13px] leading-[1.45] text-site-muted">{t('tileCount', { count })}</span>
                </span>
              </Link>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}

/** Hàng chip chuyển phân hệ ở trang một phân hệ. */
export function CategoryChips({ active, href }: { active: Category; href: (category: Category) => string }) {
  const t = useTranslations('site.directory');
  // Chip đang chọn đứng đầu: điện thoại cuộn ngang, để nguyên chỗ thì nó có thể nằm khuất.
  const ordered = [active, ...CATEGORIES.filter((category) => category !== active)];
  return (
    <nav aria-label={t('categoriesLabel')} className="-mx-4 flex gap-2.5 overflow-x-auto px-4 pt-1 pb-2 [scrollbar-width:none] sm:mx-0 sm:flex-wrap sm:px-0 [&::-webkit-scrollbar]:hidden">
      {ordered.map((category) => (
        <Link
          key={category}
          href={href(category)}
          aria-current={category === active ? 'page' : undefined}
          className={`inline-flex h-12 shrink-0 items-center gap-2 rounded-full border pr-4 pl-2.5 font-display text-[15px] font-bold whitespace-nowrap transition-colors duration-150 ${category === active ? 'border-site-night bg-site-night text-white' : 'border-site-line bg-white text-site-text hover:border-site-navy'} ${FOCUS_RING}`}
        >
          <img src={`/site/${CATEGORY_PLANET[category]}.webp`} alt="" width={190} height={190} className="size-8 object-contain" />
          {t(`categories.${category}`)}
        </Link>
      ))}
    </nav>
  );
}

function useCourseText(course: StoreCourse, country: string) {
  const t = useTranslations('site.directory');
  const format = useFormatter();
  const usd = usdFor(country, course.priceUsdCents);
  const age = course.ageMin && course.ageMax ? t('age', { min: course.ageMin, max: course.ageMax }) : course.ageMin ? t('ageFrom', { min: course.ageMin }) : null;
  return {
    meta: [age, course.lessons > 0 ? t('lessons', { count: course.lessons }) : null].filter(Boolean).join(' · '),
    price: usd !== null ? formatUsd(usd) : format.number(course.priceVnd, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }),
    category: course.category && isCategory(course.category) ? t(`categories.${course.category}`) : t('courseEyebrow'),
    view: t('view'),
    buy: t('buy'),
  };
}

/**
 * Link của thẻ phủ kín thẻ (`after`), nên cả thẻ bấm được mà nút "Mua ngay" vẫn là link riêng: HTML không cho link nằm trong link. Khung thẻ cần
 * `relative isolate`: lớp phủ phải nằm trên ảnh, dưới nút mua, và không đè lên thanh trên của trang.
 */
const CARD_LINK = 'outline-none after:absolute after:inset-0 after:z-1 focus-visible:after:outline-3 focus-visible:after:outline-offset-2 focus-visible:after:outline-site-navy';

/** Nút "Mua ngay": sang thẳng trang mua của trung tâm. Tên khoá là mô tả của link, vì cả trang có nhiều nút cùng chữ. */
function BuyLink({ course, links, titleId, label }: { course: StoreCourse; links: StoreLinks; titleId: string; label: string }) {
  return (
    <a
      href={buyHref(course.centerOrigin || centerUrl(links.origin, course.centerSlug, ''), { course: course.courseId, country: links.country })}
      aria-describedby={titleId}
      className={`relative z-2 grid h-10 shrink-0 place-items-center rounded-full bg-site-orange px-3 font-display text-sm font-extrabold whitespace-nowrap text-site-night transition-[filter] sm:px-4 duration-150 hover:brightness-105 ${FOCUS_RING}`}
    >
      {label}
    </a>
  );
}

/** Biểu tượng khoá: ảnh đầu trang giới thiệu nếu trung tâm đã tải, không thì hành tinh của thế giới. */
function CourseIcon({ course }: { course: StoreCourse }) {
  const className = 'size-16 shrink-0 rounded-[15px] border border-black/5';
  if (course.imageUrl) return <img src={course.imageUrl} alt="" width={64} height={64} loading="lazy" className={`${className} object-cover`} />;
  const world = worldOfCourse(course.courseId, course.world);
  return (
    <span className={`${className} grid place-items-center bg-linear-to-br ${WORLD_BACKDROP[world.slug]}`}>
      <img src={planetImage(world)} alt="" width={190} height={190} loading="lazy" className="size-12 object-contain" />
    </span>
  );
}

/** Một hàng: biểu tượng, tên khoá, tuổi và số bài, giá, nút "Mua ngay" và "Xem". `detail` thêm hai dòng giới thiệu; `divider` là class đường kẻ dưới hàng. */
export function CourseRow({ course, detail = false, divider = 'border-b', links }: { course: StoreCourse; detail?: boolean; divider?: string; links: StoreLinks }) {
  const text = useCourseText(course, links.country);
  const titleId = useId();
  return (
    <li className="min-w-0 snap-start">
      <div className="group relative isolate flex h-full min-h-20 items-center gap-3">
        <CourseIcon course={course} />
        <div className={`flex min-w-0 flex-1 items-center gap-3 self-stretch border-site-line py-3 ${divider}`}>
          <div className="min-w-0 flex-1">
            <h3 className="font-display text-base leading-[1.35] font-bold break-words text-site-text group-hover:text-site-navy">
              <a id={titleId} href={courseHref(course.centerSlug, course.courseId, links.urlCountry)} className={`${CARD_LINK} after:rounded-xl`}>
                {course.title}
              </a>
            </h3>
            {text.meta ? <p className="truncate text-[13px] leading-[1.45] text-site-muted">{text.meta}</p> : null}
            {detail && course.description ? <p className="mt-0.5 line-clamp-2 text-[13px] leading-[1.45] text-site-text-2">{course.description}</p> : null}
            <p className="num text-[13px] leading-[1.45] font-bold text-site-text">{text.price}</p>
          </div>
          <div className="flex shrink-0 flex-col gap-1.5">
            <BuyLink course={course} links={links} titleId={titleId} label={text.buy} />
            <span aria-hidden="true" className="grid h-8 place-items-center rounded-full bg-site-line px-4 font-display text-sm font-extrabold text-site-navy transition-colors duration-150 group-hover:bg-site-navy group-hover:text-white">{text.view}</span>
          </div>
        </div>
      </div>
    </li>
  );
}

/**
 * Một mục: tối đa ba hàng mỗi cột, hết thì sang cột kế và cuộn ngang. Điện thoại thấy một cột (mép cột sau ló ra khi còn),
 * máy tính thấy ba cột; ít khoá thì trải ngang trước cho khỏi trống hai phần ba màn hình.
 */
export function CourseSection({ title, href, seeAll, courses, labels, links }: { title: string; href: string; seeAll: string; courses: StoreCourse[]; labels: RailLabels; links: StoreLinks }) {
  const rows = Math.min(3, courses.length);
  const rowsWide = Math.min(3, Math.ceil(courses.length / 3));
  const style: CSSProperties & Record<`--${string}`, string | number> = {
    '--rows': rows,
    '--rows-wide': rowsWide,
    '--col': courses.length > 3 ? 'calc(100% - 32px)' : '100%',
  };
  return (
    <section className="min-w-0">
      <Rail
        head={
          <h2 className="font-display text-[22px] leading-[1.25] font-extrabold sm:text-2xl">
            <Link href={href} className={`group inline-flex min-h-11 items-center gap-1 rounded-lg ${FOCUS_RING}`}>
              <span className="min-w-0 break-words">{title}</span>
              <ChevronIcon dir="right" size={22} stroke={3} className="shrink-0 text-site-muted transition-transform duration-150 group-hover:translate-x-0.5" />
              <span className="sr-only">{seeAll}</span>
            </Link>
          </h2>
        }
        prevLabel={labels.prev}
        nextLabel={labels.next}
        style={style}
        className="grid grid-flow-col auto-cols-(--col) gap-x-4 [grid-template-rows:repeat(var(--rows),auto)] sm:auto-cols-[calc((100%-16px)/2)] lg:auto-cols-[calc((100%-48px)/3)] lg:gap-x-6 lg:[grid-template-rows:repeat(var(--rows-wide),auto)]"
      >
        {courses.map((course, index) => {
          // Đường kẻ chỉ nằm GIỮA hai hàng của một cột: hàng cuối cột (khác nhau giữa hai bố cục) không có.
          const last = index === courses.length - 1;
          const divider = `${last || (index + 1) % rows === 0 ? '' : 'max-lg:border-b'} ${last || (index + 1) % rowsWide === 0 ? '' : 'lg:border-b'}`;
          return <CourseRow key={`${course.centerSlug}:${course.courseId}`} course={course} divider={divider} links={links} />;
        })}
      </Rail>
    </section>
  );
}

function FeaturedCard({ course, first, links }: { course: StoreCourse; first: boolean; links: StoreLinks }) {
  const text = useCourseText(course, links.country);
  const titleId = useId();
  const art = course.imageUrl ? { src: course.imageUrl } : { ...worldMapImg(worldOfCourse(course.courseId, course.world)), sizes: '(min-width: 640px) 50vw, 88vw' };
  return (
    <li className="w-[88%] shrink-0 snap-start sm:w-[calc(50%-8px)] lg:w-[calc(50%-12px)]">
      <div className="group relative isolate flex h-full flex-col">
        <p className="truncate text-xs font-bold tracking-wide text-site-navy uppercase">{text.category}</p>
        <h3 className="line-clamp-2 font-display text-xl leading-[1.35] font-extrabold break-words text-site-text sm:text-[22px]">
          <a id={titleId} href={courseHref(course.centerSlug, course.courseId, links.urlCountry)} className={`${CARD_LINK} after:rounded-t-md after:rounded-b-3xl`}>
            {course.title}
          </a>
        </h3>
        <p className="mb-2 truncate text-base leading-[1.45] text-site-muted">{course.description}</p>
        {/* mt-auto: tên dài hai dòng ở thẻ bên cạnh thì ảnh hai thẻ vẫn thẳng hàng. */}
        <div className="relative mt-auto aspect-[4/3] overflow-hidden rounded-3xl bg-site-night sm:aspect-[16/9]">
          <img {...art} alt="" loading={first ? 'eager' : 'lazy'} fetchPriority={first ? 'high' : 'auto'} className="size-full object-cover transition-transform duration-300 ease-out group-hover:scale-[1.03] motion-reduce:transition-none motion-reduce:group-hover:transform-none" />
          <div className="absolute inset-x-0 bottom-0 flex items-end gap-3 bg-linear-to-t from-site-night from-30% to-transparent px-4 pt-14 pb-4">
            <div className="min-w-0 flex-1 text-white">
              <p className="num truncate font-display text-[17px] leading-[1.35] font-extrabold">{text.price}</p>
              <p className="truncate text-[13px] leading-[1.45] text-white/85">{text.meta}</p>
            </div>
            {/* Thẻ hẹp không đủ chỗ cho giá và hai nút: bỏ chữ "Xem" (cả thẻ vẫn bấm được), không cắt giá. */}
            <span aria-hidden="true" className="hidden h-10 shrink-0 place-items-center rounded-full bg-white px-4 font-display text-sm font-extrabold text-site-night lg:grid">{text.view}</span>
            <BuyLink course={course} links={links} titleId={titleId} label={text.buy} />
          </div>
        </div>
      </div>
    </li>
  );
}

/** Thẻ lớn đầu trang. */
export function FeaturedCourses({ title, courses, labels, links }: { title: string; courses: StoreCourse[]; labels: RailLabels; links: StoreLinks }) {
  return (
    <section>
      {/* Hơn hai thẻ thì có nút cuộn, chỉ hiện sau khi đo ở máy khách: chừa sẵn chiều cao của nút để trang không nhảy xuống. */}
      <Rail head={<div className={courses.length > 2 ? 'sm:min-h-11' : ''}><h2 className="sr-only">{title}</h2></div>} prevLabel={labels.prev} nextLabel={labels.next} className="mt-2 flex gap-4 pb-1 lg:gap-6">
        {courses.map((course, index) => (
          <FeaturedCard key={`${course.centerSlug}:${course.courseId}`} course={course} first={index === 0} links={links} />
        ))}
      </Rail>
    </section>
  );
}

/** Lưới kết quả (tìm, xem tất cả, một phân hệ). */
export function CourseGrid({ courses, links }: { courses: StoreCourse[]; links: StoreLinks }) {
  return (
    <ul className="mt-3 grid gap-x-6 sm:grid-cols-2 xl:grid-cols-3">
      {courses.map((course) => (
        <CourseRow key={`${course.centerSlug}:${course.courseId}`} course={course} detail links={links} />
      ))}
    </ul>
  );
}

/** Khối báo trống, có mascot. `action` là link thoát ra (xoá tìm kiếm, về trang khám phá). */
export function StoreEmpty({ title, body, action }: { title?: string; body: string; action?: { href: string; label: string } }) {
  return (
    <div className="mt-6 flex flex-col items-start gap-6 rounded-3xl bg-site-paper-2 p-6 sm:flex-row sm:items-center sm:p-8">
      <img src="/site/mascot-wave.webp" alt="" width={436} height={640} className="site-float w-[88px] shrink-0" />
      <div className="flex flex-col items-start gap-3">
        {title ? <h2 className="font-display text-2xl leading-[1.25] font-extrabold">{title}</h2> : null}
        <p className="max-w-[560px] text-lg leading-7 text-site-text-2">{body}</p>
        {action ? (
          <Link href={action.href} className={`${BTN_OUTLINE} mt-2 h-12 px-5 text-[15px] ${FOCUS}`}>
            {action.label}
          </Link>
        ) : null}
      </div>
    </div>
  );
}

/** Phân trang của danh sách kết quả. `page` đếm từ 0. */
export function StorePager({ page, pages, href }: { page: number; pages: number; href: (page: number) => string }) {
  const t = useTranslations('site.directory');
  if (pages <= 1) return null;
  return (
    <nav aria-label={t('paginationLabel')} className="mt-10 flex items-center justify-between gap-4">
      {page > 0 ? (
        <Link href={href(page - 1)} rel="prev" className={PAGE_LINK}>
          {t('prev')}
        </Link>
      ) : (
        <span />
      )}
      <p className="num text-[15px] font-medium text-site-muted">{t('pageOf', { page: page + 1, pages })}</p>
      {page + 1 < pages ? (
        <Link href={href(page + 1)} rel="next" className={PAGE_LINK}>
          {t('next')}
        </Link>
      ) : (
        <span />
      )}
    </nav>
  );
}

const HOW = ['how1', 'how2', 'how3'] as const;

/** Ba bước sau khi đã chọn được khoá. */
export function StoreHow() {
  const t = useTranslations('site.directory');
  return (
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
  );
}
