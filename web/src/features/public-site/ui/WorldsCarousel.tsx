'use client';

import Link from 'next/link';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { ChevronIcon } from './icons';

export type World = { key: string; img: string; name: string; sub: string; href: string };

/**
 * Dải thẻ thế giới (`.ws-row`, `.ws-arrows`, `.ws-dots` của V0-07; `.m-worlds` của V0-08). Mỗi thẻ dẫn sang trang của thế giới (/worlds/<slug>). Kéo hoặc vuốt ngang như mọi
 * danh sách cuộn; hai nút mũi tên (máy tính) cuộn một khung nhìn. Chấm bên dưới chỉ báo vị trí, không phải nút.
 */
export function WorldsCarousel({ head, worlds, prevLabel, nextLabel, label }: { head: ReactNode; worlds: World[]; prevLabel: string; nextLabel: string; label: string }) {
  const track = useRef<HTMLUListElement>(null);
  const [state, setState] = useState({ atStart: true, atEnd: false, pages: 1, page: 0 });

  const measure = useCallback(() => {
    const el = track.current;
    if (!el) return;
    const max = el.scrollWidth - el.clientWidth;
    const pages = Math.max(1, Math.ceil(el.scrollWidth / el.clientWidth - 0.05));
    const next = {
      atStart: el.scrollLeft <= 2,
      atEnd: el.scrollLeft >= max - 2,
      pages,
      page: max <= 0 ? 0 : Math.round((el.scrollLeft / max) * (pages - 1)),
    };
    // Cuộn bắn sự kiện liên tục: giữ nguyên state khi không có gì đổi để không vẽ lại cả dải mỗi khung hình.
    setState((prev) => (prev.atStart === next.atStart && prev.atEnd === next.atEnd && prev.pages === next.pages && prev.page === next.page ? prev : next));
  }, []);

  useEffect(() => {
    const el = track.current;
    if (!el) return;
    measure();
    el.addEventListener('scroll', measure, { passive: true });
    const observer = new ResizeObserver(measure);
    observer.observe(el);
    return () => {
      el.removeEventListener('scroll', measure);
      observer.disconnect();
    };
  }, [measure]);

  function scrollBy(direction: 1 | -1) {
    const el = track.current;
    if (!el) return;
    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    el.scrollBy({ left: direction * el.clientWidth * 0.8, behavior: reduce ? 'auto' : 'smooth' });
  }

  const arrow = (enabled: boolean) =>
    `grid size-[52px] place-items-center rounded-full border-2 transition-colors duration-150 focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy ${
      enabled ? 'border-site-orange bg-site-orange text-site-night shadow-[0_4px_0_var(--site-orange-edge)] hover:-translate-y-px' : 'border-site-line-2 bg-white text-site-muted'
    }`;

  return (
    <>
      <div className="flex items-end justify-between gap-8">
        <div>{head}</div>
        <div className="hidden shrink-0 gap-3 md:flex">
        <button type="button" aria-label={prevLabel} disabled={state.atStart} onClick={() => scrollBy(-1)} className={arrow(!state.atStart)}>
          <ChevronIcon dir="left" size={24} stroke={3} />
        </button>
        <button type="button" aria-label={nextLabel} disabled={state.atEnd} onClick={() => scrollBy(1)} className={arrow(!state.atEnd)}>
          <ChevronIcon dir="right" size={24} stroke={3} />
        </button>
        </div>
      </div>
      <ul
        ref={track}
        aria-label={label}
        className="mt-[18px] -mr-4 flex snap-x snap-mandatory gap-3 overflow-x-auto pr-4 pb-3 [scrollbar-width:none] sm:-mr-8 sm:pr-8 md:mt-10 md:gap-5 lg:mr-0 lg:pr-0 [&::-webkit-scrollbar]:hidden"
      >
        {worlds.map((world) => (
          <li key={world.key} className="w-[150px] shrink-0 snap-start md:w-[236px]">
            <Link
              href={world.href}
              className="group block h-full rounded-[18px] border border-site-line bg-white px-2.5 pt-3 pb-3.5 text-center shadow-[0_6px_0_var(--site-lift)] transition-transform duration-150 hover:-translate-y-1 focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-site-navy md:rounded-3xl md:px-4 md:pt-4 md:pb-5"
            >
              {/* eslint-disable-next-line @next/next/no-img-element -- ảnh tĩnh trong public/site (AGENTS.md, mục Giao diện) */}
              <img src={`/site/${world.img}.webp`} alt="" width={190} height={190} loading="lazy" className="site-world mx-auto size-[120px] object-contain md:size-[190px]" />
              <h3 className="mt-2.5 font-display text-[15px] leading-[1.2] font-extrabold group-hover:text-site-navy md:text-lg">{world.name}</h3>
              <p className="mt-1 text-[13px] leading-[1.4] font-medium text-site-muted">{world.sub}</p>
            </Link>
          </li>
        ))}
      </ul>
      <div aria-hidden="true" className="mt-[30px] hidden justify-center gap-2 md:flex">
        {Array.from({ length: state.pages }, (_, index) => (
          <i key={index} className={`h-2.5 rounded-full transition-all duration-200 ${index === state.page ? 'w-8 bg-site-orange' : 'w-2.5 bg-site-line-2'}`} />
        ))}
      </div>
    </>
  );
}
