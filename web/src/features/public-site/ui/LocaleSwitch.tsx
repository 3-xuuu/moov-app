'use client';

import { useLocale } from 'next-intl';
import { useRouter } from 'next/navigation';
import { LOCALE_COOKIE, locales, type Locale } from '@/i18n/config';
import { GlobeIcon } from './icons';

/** Tên mỗi ngôn ngữ viết bằng chính ngôn ngữ đó: người không đọc được ngôn ngữ hiện tại vẫn nhận ra. */
const NAMES: Record<Locale, string> = { vi: 'Tiếng Việt', en: 'English' };

function rememberLocale(locale: Locale) {
  document.cookie = `${LOCALE_COOKIE}=${locale}; path=/; max-age=31536000; samesite=lax`;
}

/**
 * Đổi ngôn ngữ: ghi cookie mà `i18n/request.ts` đọc, rồi tải lại dữ liệu trang từ server (URL không đổi).
 * Máy tính: ô chia đoạn VI/EN (`.lang` của V0-07). Điện thoại (`compact`): một nút quả địa cầu kèm ngôn ngữ đang dùng
 * (`.lang1` của V0-08), bấm là đổi sang ngôn ngữ còn lại. Thiết kế có thêm FR/JA/KO, app mới có vi và en nên chỉ hiện hai.
 */
export function LocaleSwitch({ label, compact = false }: { label: string; compact?: boolean }) {
  const current = useLocale() as Locale;
  const router = useRouter();

  function choose(locale: Locale) {
    rememberLocale(locale);
    router.refresh();
  }

  if (compact) {
    const next = locales.find((locale) => locale !== current) ?? current;
    return (
      <button
        type="button"
        // Tên truy cập chứa đúng chữ đang hiện ("VI") để lệnh giọng nói "bấm VI" khớp (WCAG 2.5.3).
        aria-label={`${current.toUpperCase()}. ${label}: ${NAMES[next]}`}
        onClick={() => choose(next)}
        className="flex h-11 items-center gap-1.5 rounded-[10px] border border-site-line px-2.5 font-display text-[13px] font-bold text-site-text-2 uppercase group-data-[top=true]/header:border-white/40 group-data-[top=true]/header:text-white focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
      >
        <GlobeIcon />
        {current}
      </button>
    );
  }

  return (
    <div role="group" aria-label={label} className="flex items-center gap-0.5 rounded-[10px] border border-site-line bg-site-paper-2 p-1 group-data-[top=true]/header:border-white/30 group-data-[top=true]/header:bg-white/10">
      {locales.map((locale) => (
        <button
          key={locale}
          type="button"
          lang={locale}
          aria-label={NAMES[locale]}
          aria-pressed={locale === current}
          onClick={() => choose(locale)}
          className={`grid h-[30px] min-w-9 place-items-center rounded-[7px] px-2 font-display text-xs font-bold uppercase transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${locale === current ? 'bg-site-night text-white' : 'text-site-text-2 hover:bg-white group-data-[top=true]/header:text-white group-data-[top=true]/header:hover:bg-white/15'}`}
        >
          {locale}
        </button>
      ))}
    </div>
  );
}
