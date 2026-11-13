import type { CSSProperties } from 'react';
import { safeColor, type DirectoryEntry } from '@/shared/api/server';
import { worldForCenter } from '../worlds';
import { ArrowRightIcon, GlobeLinkIcon, MapPinIcon } from './icons';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh và logo từ bucket công khai, không qua image optimizer (AGENTS.md) */

const DEFAULT_COLOR = '#074694';

/** Chữ trắng hay navy trên màu của trung tâm: chọn theo độ sáng tương đối (WCAG), để chữ cái đầu luôn đọc được. */
export function inkOn(hex: string): string {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.4 ? '#0b2551' : '#ffffff';
}

export function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean);
  // Array.from đếm theo ký tự, không theo đơn vị UTF-16: tên có emoji hay chữ Hán hiếm không bị cắt đôi.
  const first = (word: string) => Array.from(word)[0] ?? '';
  return (words.length > 1 ? first(words[0]) + first(words[1]) : Array.from(name.trim()).slice(0, 2).join('')).toUpperCase();
}

/**
 * Một trung tâm trên danh bạ. Cả thẻ là một link sang trang riêng của trung tâm (`/parents/<slug>`); địa chỉ app chỉ hiện
 * làm chữ (`appHost`), nút vào app nằm ở trang riêng.
 * Đầu thẻ là dải màu chính của trung tâm với một hành tinh gợi môn học (`worldForCenter`, chỉ để trang trí), logo nổi lên
 * trên dải; chưa có logo thì hiện hai chữ cái đầu trên màu chính. Màu của trung tâm đi qua biến CSS `--center`, không ghép
 * class Tailwind động (AGENTS.md, mục Giao diện); chip môn học là tông nhạt của màu đó, chữ vẫn màu chữ của trang.
 */
export function CenterCard({ center, href, appHost, labels }: { center: DirectoryEntry; href: string; appHost: string; labels: { open: string; subjects: string; appAddress: string } }) {
  const color = safeColor(center.primaryColor) ?? DEFAULT_COLOR;
  const world = worldForCenter(center.subjects, center.slug);
  const vars: CSSProperties & { '--center': string } = { '--center': color };

  return (
    <li className="flex">
      <a
        href={href}
        style={vars}
        className="group flex w-full flex-col overflow-hidden rounded-3xl border border-site-line bg-white shadow-[0_6px_0_var(--site-lift)] transition-transform duration-200 hover:-translate-y-1 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy active:translate-y-0"
      >
        <div aria-hidden="true" className="relative h-24 shrink-0 bg-(--center)">
          <img
            src={`/site/${world.planet}.webp`}
            alt=""
            width={190}
            height={190}
            loading="lazy"
            className="absolute -top-3 right-4 size-[120px] object-contain drop-shadow-[0_8px_12px_rgba(0,0,0,0.25)] transition-transform duration-300 ease-out group-hover:-translate-y-1.5 group-hover:rotate-6 motion-reduce:transition-none motion-reduce:group-hover:transform-none"
          />
        </div>
        <div className="flex flex-1 flex-col gap-4 px-6 pb-6">
          {center.logoUrl ? (
            <img src={center.logoUrl} alt="" width={80} height={80} className="relative -mt-10 size-20 rounded-2xl bg-white object-contain p-1.5 ring-4 ring-white" />
          ) : (
            <span aria-hidden="true" className="relative -mt-10 flex size-20 items-center justify-center rounded-2xl font-display text-[28px] font-extrabold ring-4 ring-white" style={{ background: color, color: inkOn(color) }}>
              {initials(center.name)}
            </span>
          )}
          <div className="min-w-0">
            <h3 className="font-display text-xl leading-[1.25] font-extrabold break-words text-site-text group-hover:text-site-navy">{center.name}</h3>
            <p className="mt-1.5 flex items-center gap-1.5 text-sm leading-[1.4] font-semibold text-site-text-2">
              <MapPinIcon size={16} className="shrink-0 text-site-orange" />
              {center.region}
            </p>
          </div>
          <p className="line-clamp-3 text-[15px] leading-[1.55] text-site-text-2">{center.description}</p>
          {center.subjects.length > 0 ? (
            <ul aria-label={labels.subjects} className="flex flex-wrap gap-2">
              {center.subjects.map((subject) => (
                <li key={subject} className="grid h-7 place-items-center rounded-full bg-[color-mix(in_srgb,var(--center)_14%,white)] px-3 text-[13px] font-bold text-site-text">
                  {subject}
                </li>
              ))}
            </ul>
          ) : null}
          <p className="mt-auto flex min-w-0 items-center gap-1.5 pt-1 text-[13px] text-site-muted">
            <GlobeLinkIcon size={15} className="shrink-0" />
            <span className="sr-only">{labels.appAddress}: </span>
            <span className="truncate">{appHost}</span>
          </p>
          <span className="flex h-12 items-center justify-center gap-2 rounded-[10px] bg-site-night font-display text-[15px] font-extrabold text-white transition-colors duration-150 group-hover:bg-site-orange group-hover:text-site-night">
            {labels.open}
            <ArrowRightIcon size={18} stroke={2.4} className="transition-transform duration-200 group-hover:translate-x-1" />
          </span>
        </div>
      </a>
    </li>
  );
}
