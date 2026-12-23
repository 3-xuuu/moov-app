import { initials } from '@/shared/initials';
import { safeColor, type DirectoryEntry } from '@/shared/api/server';

/* eslint-disable @next/next/no-img-element -- logo từ bucket công khai, không qua image optimizer (AGENTS.md) */

export const DEFAULT_CENTER_COLOR = '#074694';

/** Chữ trắng hay navy trên màu của trung tâm: chọn theo độ sáng tương đối (WCAG), để chữ cái đầu luôn đọc được. */
export function inkOn(hex: string): string {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.4 ? '#0b2551' : '#ffffff';
}

/** Logo trung tâm kiểu biểu tượng app; chưa có logo thì hai chữ cái đầu trên màu chính. */
export function CenterIcon({ center, className }: { center: DirectoryEntry; className: string }) {
  const color = safeColor(center.primaryColor) ?? DEFAULT_CENTER_COLOR;
  return center.logoUrl ? (
    <img src={center.logoUrl} alt="" width={64} height={64} loading="lazy" className={`${className} shrink-0 border border-site-line bg-white object-contain p-1`} />
  ) : (
    <span aria-hidden="true" className={`${className} grid shrink-0 place-items-center border border-black/5 font-display text-lg font-extrabold`} style={{ background: color, color: inkOn(color) }}>
      {initials(center.name)}
    </span>
  );
}
