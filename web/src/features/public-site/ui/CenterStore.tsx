import { useLocale } from 'next-intl';
import Link from 'next/link';
import type { CSSProperties } from 'react';
import { initials } from '@/shared/initials';
import { safeColor, type DirectoryEntry } from '@/shared/api/server';
import { countryName } from '@/shared/countries';
import { worldForCenter, worldMapImg } from '../worlds';
import { ChevronIcon } from './icons';
import { Rail } from './Rail';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh và logo từ bucket công khai, không qua image optimizer (AGENTS.md) */

/**
 * Các khối của danh bạ /parents, bày kiểu App Store: chip môn, thẻ lớn vuốt ngang, rồi từng mục là danh sách hàng. Mọi
 * link vào trung tâm dẫn sang trang riêng (`/parents/<slug>`); nút vào app nằm ở trang đó. Màu của trung tâm đi qua biến CSS
 * `--center`, không ghép class Tailwind động (AGENTS.md, mục Giao diện).
 */

const DEFAULT_COLOR = '#074694';
const FOCUS_RING = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';

export type StoreLabels = { view: string; prev: string; next: string };

/** Chữ trắng hay navy trên màu của trung tâm: chọn theo độ sáng tương đối (WCAG), để chữ cái đầu luôn đọc được. */
export function inkOn(hex: string): string {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.4 ? '#0b2551' : '#ffffff';
}

/** Logo trung tâm kiểu biểu tượng app; chưa có logo thì hai chữ cái đầu trên màu chính. */
function CenterIcon({ center, className }: { center: DirectoryEntry; className: string }) {
  const color = safeColor(center.primaryColor) ?? DEFAULT_COLOR;
  return center.logoUrl ? (
    <img src={center.logoUrl} alt="" width={64} height={64} loading="lazy" className={`${className} shrink-0 border border-site-line bg-white object-contain p-1`} />
  ) : (
    <span aria-hidden="true" className={`${className} grid shrink-0 place-items-center border border-black/5 font-display text-lg font-extrabold`} style={{ background: color, color: inkOn(color) }}>
      {initials(center.name)}
    </span>
  );
}

/**
 * Một hàng trong danh sách: biểu tượng, tên, quốc gia và môn, nút "Xem". Tên dài thì xuống dòng, không cắt (hai cơ sở của một
 * trung tâm chỉ khác nhau ở cuối tên). Quốc gia đứng trước môn vì dòng phụ bị cắt ở cuối. `detail` thêm hai dòng giới thiệu
 * (kết quả tìm); `divider` là class đường kẻ dưới hàng.
 */
export function CenterRow({ center, view, detail = false, divider = 'border-b' }: { center: DirectoryEntry; view: string; detail?: boolean; divider?: string }) {
  const locale = useLocale();
  return (
    <li className="min-w-0 snap-start">
      <a href={`/parents/${center.slug}`} className={`group flex h-full min-h-20 items-center gap-3 rounded-xl ${FOCUS_RING}`}>
        <CenterIcon center={center} className="size-16 rounded-[15px]" />
        <div className={`flex min-w-0 flex-1 items-center gap-3 self-stretch border-site-line py-3 ${divider}`}>
          <div className="min-w-0 flex-1">
            <h3 className="font-display text-base leading-[1.35] font-bold break-words text-site-text group-hover:text-site-navy">{center.name}</h3>
            <p className="truncate text-[13px] leading-[1.45] text-site-muted">{[countryName(center.country, locale), center.subjects.join(', ')].filter(Boolean).join(' · ')}</p>
            {detail && center.description ? <p className="mt-0.5 line-clamp-2 text-[13px] leading-[1.45] text-site-text-2">{center.description}</p> : null}
          </div>
          <span className="grid h-8 min-w-[68px] shrink-0 place-items-center rounded-full bg-site-line px-4 font-display text-sm font-extrabold text-site-navy transition-colors duration-150 group-hover:bg-site-navy group-hover:text-white">{view}</span>
        </div>
      </a>
    </li>
  );
}

/** Tiêu đề mục bấm được ("Lập trình cho trẻ em ›"), sang danh sách đầy đủ của mục đó. */
function SectionHead({ title, href, seeAll }: { title: string; href: string; seeAll: string }) {
  return (
    <h2 className="font-display text-[22px] leading-[1.25] font-extrabold sm:text-2xl">
      <Link href={href} className={`group inline-flex min-h-11 items-center gap-1 rounded-lg ${FOCUS_RING}`}>
        <span className="min-w-0 break-words">{title}</span>
        <ChevronIcon dir="right" size={22} stroke={3} className="shrink-0 text-site-muted transition-transform duration-150 group-hover:translate-x-0.5" />
        <span className="sr-only">{seeAll}</span>
      </Link>
    </h2>
  );
}

/**
 * Một mục: tối đa ba hàng mỗi cột, hết thì sang cột kế và cuộn ngang. Điện thoại thấy một cột (mép cột sau ló ra khi còn),
 * máy tính thấy ba cột; ít trung tâm thì trải ngang trước cho khỏi trống hai phần ba màn hình.
 */
export function CenterSection({ title, href, seeAll, centers, labels }: { title: string; href: string; seeAll: string; centers: DirectoryEntry[]; labels: StoreLabels }) {
  const rows = Math.min(3, centers.length);
  const rowsWide = Math.min(3, Math.ceil(centers.length / 3));
  const style: CSSProperties & Record<`--${string}`, string | number> = {
    '--rows': rows,
    '--rows-wide': rowsWide,
    '--col': centers.length > 3 ? 'calc(100% - 32px)' : '100%',
  };
  return (
    <section className="min-w-0">
      <Rail
        head={<SectionHead title={title} href={href} seeAll={seeAll} />}
        prevLabel={labels.prev}
        nextLabel={labels.next}
        style={style}
        className="grid grid-flow-col auto-cols-(--col) gap-x-4 [grid-template-rows:repeat(var(--rows),auto)] sm:auto-cols-[calc((100%-16px)/2)] lg:auto-cols-[calc((100%-48px)/3)] lg:gap-x-6 lg:[grid-template-rows:repeat(var(--rows-wide),auto)]"
      >
        {centers.map((center, index) => {
          // Đường kẻ chỉ nằm GIỮA hai hàng của một cột: hàng cuối cột (khác nhau giữa hai bố cục) không có.
          const last = index === centers.length - 1;
          const divider = `${last || (index + 1) % rows === 0 ? '' : 'max-lg:border-b'} ${last || (index + 1) % rowsWide === 0 ? '' : 'lg:border-b'}`;
          return <CenterRow key={center.slug} center={center} view={labels.view} divider={divider} />;
        })}
      </Rail>
    </section>
  );
}

/**
 * Thẻ lớn đầu trang. Ảnh là bản đồ thế giới gợi môn học (`worldForCenter`, chỉ trang trí): danh bạ chưa có ảnh bìa của
 * trung tâm. `hosts` là địa chỉ app của từng trung tâm, khoá theo slug.
 */
export function FeaturedRail({ title, centers, hosts, fallbackEyebrow, appAddress, labels }: { title: string; centers: DirectoryEntry[]; hosts: Record<string, string>; fallbackEyebrow: string; appAddress: string; labels: StoreLabels }) {
  const locale = useLocale();
  return (
    <section>
      {/* Hơn hai thẻ thì có nút cuộn, chỉ hiện sau khi đo ở máy khách: chừa sẵn chiều cao của nút để trang không nhảy xuống. */}
      <Rail head={<div className={centers.length > 2 ? 'sm:min-h-11' : ''}><h2 className="sr-only">{title}</h2></div>} prevLabel={labels.prev} nextLabel={labels.next} className="mt-2 flex gap-4 pb-1 lg:gap-6">
        {centers.map((center, index) => {
          const art = worldMapImg(worldForCenter(center.subjects, center.slug));
          const color = safeColor(center.primaryColor) ?? DEFAULT_COLOR;
          const vars: CSSProperties & { '--center': string } = { '--center': color };
          return (
            <li key={center.slug} className="w-[88%] shrink-0 snap-start sm:w-[calc(50%-8px)] lg:w-[calc(50%-12px)]">
              <a href={`/parents/${center.slug}`} style={vars} className={`group flex h-full flex-col rounded-t-md rounded-b-3xl ${FOCUS_RING}`}>
                <p className="truncate text-xs font-bold tracking-wide text-site-navy uppercase">{center.subjects[0] ?? fallbackEyebrow}</p>
                <h3 className="line-clamp-2 font-display text-xl leading-[1.35] font-extrabold break-words text-site-text sm:text-[22px]">{center.name}</h3>
                <p className="mb-2 truncate text-base leading-[1.45] text-site-muted">{center.description}</p>
                {/* mt-auto: tên dài hai dòng ở thẻ bên cạnh thì ảnh hai thẻ vẫn thẳng hàng. */}
                <div className="relative mt-auto aspect-[4/3] overflow-hidden rounded-3xl bg-(--center) sm:aspect-[16/9]">
                  {/* sizes hẹp hơn mặc định của worldMapImg: thẻ chỉ rộng nửa trang, điện thoại lấy bản -sm. */}
                  <img {...art} sizes="(min-width: 640px) 50vw, 88vw" alt="" loading={index === 0 ? 'eager' : 'lazy'} fetchPriority={index === 0 ? 'high' : 'auto'} className="size-full object-cover transition-transform duration-300 ease-out group-hover:scale-[1.03] motion-reduce:transition-none motion-reduce:group-hover:transform-none" />
                  {/* Pha đen 60% vào màu trung tâm: trung tâm chọn màu sáng thì chữ trắng vẫn đọc được. */}
                  <div className="absolute inset-x-0 bottom-0 flex items-center gap-3 bg-linear-to-t from-[color-mix(in_srgb,var(--center)_40%,black)] from-30% to-transparent px-4 pt-14 pb-4">
                    <CenterIcon center={center} className="size-12 rounded-xl" />
                    <div className="min-w-0 flex-1 text-white">
                      <p className="truncate font-display text-[15px] leading-[1.35] font-bold">{countryName(center.country, locale)}</p>
                      <p className="hidden truncate text-[13px] leading-[1.45] text-white/85 md:block">
                        <span className="sr-only">{appAddress}: </span>
                        {hosts[center.slug]}
                      </p>
                    </div>
                    <span className="grid h-9 min-w-[72px] shrink-0 place-items-center rounded-full bg-white px-4 font-display text-sm font-extrabold text-site-night">{labels.view}</span>
                  </div>
                </div>
              </a>
            </li>
          );
        })}
      </Rail>
    </section>
  );
}

const CHIP = `inline-flex h-12 shrink-0 items-center gap-2 rounded-full border px-4 font-display text-[15px] font-bold whitespace-nowrap shadow-[0_4px_14px_rgba(15,23,42,0.08)] transition-colors duration-150 ${FOCUS_RING}`;

/** Hàng chip môn học cuộn ngang, chip đầu là "Tất cả". Chọn môn vẫn là link (lọc ở server, chia sẻ được). */
export function SubjectChips({ label, allLabel, allHref, chips }: { label: string; allLabel: string; allHref: string; chips: { name: string; href: string; active: boolean }[] }) {
  const tone = (active: boolean) => (active ? 'border-site-night bg-site-night text-white' : 'border-site-line bg-white text-site-text hover:border-site-navy');
  const all = !chips.some((chip) => chip.active);
  // Môn đang chọn đứng ngay sau "Tất cả": ở điện thoại hàng chip cuộn ngang, để nguyên chỗ thì chip đang chọn có thể nằm khuất.
  const ordered = [...chips.filter((chip) => chip.active), ...chips.filter((chip) => !chip.active)];
  return (
    <nav aria-label={label} className="-mx-4 flex gap-2.5 overflow-x-auto px-4 pt-1 pb-4 [scrollbar-width:none] sm:mx-0 sm:flex-wrap sm:px-0 [&::-webkit-scrollbar]:hidden">
      <Link href={allHref} aria-current={all ? 'true' : undefined} className={`${CHIP} ${tone(all)}`}>
        <span aria-hidden="true" className="grid shrink-0 grid-cols-2 gap-0.5">
          {[0, 1, 2, 3].map((i) => (
            <span key={i} className="size-2 rounded-[3px] bg-site-orange" />
          ))}
        </span>
        {allLabel}
      </Link>
      {ordered.map((chip) => (
        <Link key={chip.name} href={chip.href} aria-current={chip.active ? 'true' : undefined} className={`${CHIP} pl-2.5 ${tone(chip.active)}`}>
          <img src={`/site/${worldForCenter([chip.name], chip.name).planet}.webp`} alt="" width={190} height={190} className="size-8 object-contain" />
          {chip.name}
        </Link>
      ))}
    </nav>
  );
}
