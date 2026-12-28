'use client';

import { useLocale } from 'next-intl';
import { defaultLocale, isLocale, LANGUAGES, locales, type Locale } from '@/i18n/config';

/** Ngôn ngữ giao diện đang dùng, đúng kiểu `Locale`: giá trị mặc định của các ô chọn ngôn ngữ (email, chứng chỉ, thẻ in). */
export function useUiLocale(): Locale {
  const locale = useLocale();
  return isLocale(locale) ? locale : defaultLocale;
}

/** Sáu `<option>` của một ô chọn ngôn ngữ, mỗi tên viết bằng chính ngôn ngữ đó. */
export function LanguageOptions() {
  return locales.map((locale) => (
    <option key={locale} value={locale} lang={LANGUAGES[locale].tag}>
      {LANGUAGES[locale].name}
    </option>
  ));
}
