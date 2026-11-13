import { safeColor, type DirectoryEntry } from '@/shared/api/server';

const DEFAULT_COLOR = '#074694';

/** Chữ trắng hay navy trên màu của trung tâm: chọn theo độ sáng tương đối (WCAG), để chữ cái đầu luôn đọc được. */
function inkOn(hex: string): string {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.4 ? '#0b2551' : '#ffffff';
}

function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean);
  // Array.from đếm theo ký tự, không theo đơn vị UTF-16: tên có emoji hay chữ Hán hiếm không bị cắt đôi.
  const first = (word: string) => Array.from(word)[0] ?? '';
  return (words.length > 1 ? first(words[0]) + first(words[1]) : Array.from(name.trim()).slice(0, 2).join('')).toUpperCase();
}

/**
 * Một trung tâm trên danh bạ. Cả thẻ là một link sang app của trung tâm (`href` dựng ở server từ origin của request).
 * Chưa có logo thì hiện hai chữ cái đầu trên màu chính của trung tâm.
 */
export function CenterCard({ center, href, openLabel }: { center: DirectoryEntry; href: string; openLabel: string }) {
  const color = safeColor(center.primaryColor) ?? DEFAULT_COLOR;

  return (
    <li className="flex">
      <a
        href={href}
        className="group flex w-full flex-col gap-4 rounded-3xl border border-site-line bg-white p-6 shadow-[0_6px_0_var(--site-lift)] transition-transform duration-200 hover:-translate-y-1 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy active:translate-y-0"
      >
        <div className="flex items-center gap-4">
          {center.logoUrl ? (
            // eslint-disable-next-line @next/next/no-img-element -- ảnh từ bucket công khai, không qua image optimizer (AGENTS.md)
            <img src={center.logoUrl} alt="" width={64} height={64} className="size-16 shrink-0 rounded-2xl bg-white object-contain" />
          ) : (
            <span aria-hidden="true" className="flex size-16 shrink-0 items-center justify-center rounded-2xl font-display text-2xl font-extrabold" style={{ background: color, color: inkOn(color) }}>
              {initials(center.name)}
            </span>
          )}
          <div className="min-w-0">
            <h3 className="font-display text-lg leading-[1.3] font-extrabold break-words text-site-text">{center.name}</h3>
            <p className="mt-1 text-[13px] leading-[1.4] font-medium text-site-muted">{center.region}</p>
          </div>
        </div>
        <p className="text-[15px] leading-[1.55] text-site-text-2">{center.description}</p>
        {center.subjects.length > 0 ? (
          <ul className="flex flex-wrap gap-2">
            {center.subjects.map((subject) => (
              <li key={subject} className="grid h-[26px] place-items-center rounded-full border border-site-line bg-site-paper-2 px-2.5 text-xs font-semibold text-site-text-2">
                {subject}
              </li>
            ))}
          </ul>
        ) : null}
        <span className="mt-auto flex h-12 items-center justify-center gap-2 rounded-[10px] bg-site-night font-display text-[15px] font-extrabold text-white transition-colors duration-150 group-hover:bg-site-orange group-hover:text-site-night">
          {openLabel}
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className="transition-transform duration-200 group-hover:translate-x-1">
            <path d="M5 12h14" />
            <path d="m12 5 7 7-7 7" />
          </svg>
        </span>
      </a>
    </li>
  );
}
