'use client';

import { useCallback, useEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import { ChevronIcon } from './icons';

const ARROW = 'grid size-11 place-items-center rounded-full bg-site-paper-2 text-site-night transition-colors duration-150 hover:bg-site-line disabled:text-site-line-2 disabled:hover:bg-site-paper-2 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';

/**
 * Dải cuộn ngang có bắt điểm kiểu App Store. Điện thoại vuốt, mép thẻ kế bên ló ra báo còn nữa; máy tính (chuột không vuốt
 * ngang được) có thêm hai nút cuộn, chỉ hiện khi nội dung thật sự tràn. `children` là các `<li>` do server render. Đệm quanh
 * dải chừa chỗ cho viền focus, vì khung cuộn cắt mọi thứ tràn ra ngoài.
 */
export function Rail({ head, prevLabel, nextLabel, className, style, children }: { head: ReactNode; prevLabel: string; nextLabel: string; className: string; style?: CSSProperties; children: ReactNode }) {
  const track = useRef<HTMLUListElement>(null);
  const [state, setState] = useState({ overflow: false, atStart: true, atEnd: false });

  const measure = useCallback(() => {
    const el = track.current;
    if (!el) return;
    const max = el.scrollWidth - el.clientWidth;
    const next = { overflow: max > 2, atStart: el.scrollLeft <= 2, atEnd: el.scrollLeft >= max - 2 };
    // Cuộn bắn sự kiện liên tục: giữ nguyên state khi không có gì đổi để không vẽ lại mỗi khung hình.
    setState((prev) => (prev.overflow === next.overflow && prev.atStart === next.atStart && prev.atEnd === next.atEnd ? prev : next));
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
    el.scrollBy({ left: direction * el.clientWidth, behavior: reduce ? 'auto' : 'smooth' });
  }

  return (
    <>
      <div className="flex items-center justify-between gap-4">
        <div className="min-w-0">{head}</div>
        {state.overflow ? (
          <div className="hidden shrink-0 gap-2 sm:flex">
            <button type="button" aria-label={prevLabel} disabled={state.atStart} onClick={() => scrollBy(-1)} className={ARROW}>
              <ChevronIcon dir="left" size={20} stroke={2.6} />
            </button>
            <button type="button" aria-label={nextLabel} disabled={state.atEnd} onClick={() => scrollBy(1)} className={ARROW}>
              <ChevronIcon dir="right" size={20} stroke={2.6} />
            </button>
          </div>
        ) : null}
      </div>
      <ul ref={track} style={style} className={`-mx-4 snap-x snap-mandatory py-1.5 scroll-px-4 overflow-x-auto px-4 [scrollbar-width:none] sm:-mx-8 sm:scroll-px-8 sm:px-8 lg:-mx-2 lg:scroll-px-2 lg:px-2 [&::-webkit-scrollbar]:hidden ${className}`}>
        {children}
      </ul>
    </>
  );
}
