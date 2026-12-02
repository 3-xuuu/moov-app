import type { CSSProperties } from 'react';

const COLORS = ['#f58440', '#50cddf', '#ffd23f', '#22a55b', '#9a4fb5', '#2f86d6'];

/**
 * Pháo giấy bung từ một điểm (đúng bài, xong bài học). Chỉ CSS (`kid-burst` ở globals.css), không thư viện. Vị trí và hướng
 * từng mảnh tính từ số thứ tự, không dùng `Math.random` lúc render (AGENTS.md, mục Hydration). Người dùng giảm chuyển động thì
 * không vẽ gì.
 */
export function Confetti({ count = 18, spread = 140, className = '' }: { count?: number; spread?: number; className?: string }) {
  return (
    <span aria-hidden="true" className={`pointer-events-none absolute motion-reduce:hidden ${className}`}>
      {Array.from({ length: count }, (_, i) => {
        const angle = (i / count) * Math.PI * 2 + (i % 3) * 0.35;
        const distance = spread * (0.55 + ((i * 37) % 45) / 100);
        const style: CSSProperties & Record<'--bx' | '--by' | '--br', string> = {
          '--bx': `${Math.round(Math.cos(angle) * distance)}px`,
          '--by': `${Math.round(Math.sin(angle) * distance - spread * 0.35)}px`,
          '--br': `${(i * 67) % 360}deg`,
          background: COLORS[i % COLORS.length],
          animationDelay: `${(i % 4) * 25}ms`,
        };
        return <span key={i} style={style} className={`absolute size-2.5 animate-[kid-burst_900ms_ease-out_forwards] ${i % 2 ? 'rounded-full' : 'rounded-[calc(2px*var(--tenant-radius-scale,1))]'}`} />;
      })}
    </span>
  );
}
