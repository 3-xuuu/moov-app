'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { locales, rememberLocale, type Locale } from '@/i18n/config';

/** Tên mỗi ngôn ngữ viết bằng chính ngôn ngữ đó: người không đọc được ngôn ngữ hiện tại vẫn nhận ra. */
const NAMES: Record<Locale, string> = { vi: 'Tiếng Việt', en: 'English' };

/**
 * Chọn ngôn ngữ cho hai khu quản trị (trung tâm và Moov admin). Cùng cách với `LocaleSwitch` của trang công khai: ghi
 * cookie `NEXT_LOCALE` mà `i18n/request.ts` đọc, rồi tải lại dữ liệu trang từ server (URL không đổi). Dùng token của
 * `admin-scope` nên cùng dáng với các chip khác ở thanh trên.
 */
export function LocaleSelect() {
  const t = useTranslations('common');
  const current = useLocale() as Locale;
  const router = useRouter();

  function choose(locale: Locale) {
    if (locale === current) return;
    rememberLocale(locale);
    router.refresh();
  }

  return (
    <div role="group" aria-label={t('language')} className="flex h-[38px] items-center gap-0.5 rounded-lg bg-raised p-1">
      {locales.map((locale) => (
        <button
          key={locale}
          type="button"
          lang={locale}
          aria-label={NAMES[locale]}
          aria-pressed={locale === current}
          onClick={() => choose(locale)}
          className={`grid h-[30px] min-w-9 touch-manipulation place-items-center rounded-md px-2 text-xs font-semibold uppercase transition-colors duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary ${locale === current ? 'bg-primary text-white' : 'text-muted hover:bg-surface hover:text-ink'}`}
        >
          {locale}
        </button>
      ))}
    </div>
  );
}
