'use client';

import { useLocale } from 'next-intl';
import { useRouter } from 'next/navigation';
import { LOCALE_COOKIE, locales, type Locale } from '@/i18n/config';

function rememberLocale(locale: Locale) {
  document.cookie = `${LOCALE_COOKIE}=${locale}; path=/; max-age=31536000; samesite=lax`;
}

/** Đổi ngôn ngữ: ghi cookie mà `i18n/request.ts` đọc, rồi tải lại dữ liệu trang từ server (URL không đổi). */
export function LocaleSwitch({ label }: { label: string }) {
  const current = useLocale();
  const router = useRouter();

  function choose(locale: Locale) {
    rememberLocale(locale);
    router.refresh();
  }

  return (
    <div role="group" aria-label={label} className="flex gap-0.5 rounded-lg bg-site-paper p-1">
      {locales.map((locale) => (
        <button
          key={locale}
          type="button"
          lang={locale}
          aria-pressed={locale === current}
          onClick={() => choose(locale)}
          className={`h-9 min-w-11 rounded-md px-2 text-[13px] font-bold uppercase transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-site-navy ${locale === current ? 'bg-site-ink text-white' : 'text-site-ink hover:bg-white'}`}
        >
          {locale}
        </button>
      ))}
    </div>
  );
}
