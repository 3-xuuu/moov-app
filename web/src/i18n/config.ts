/**
 * Sáu ngôn ngữ giao diện (B29): MỘT chỗ. `name` là tên viết bằng chính ngôn ngữ đó (người không đọc được ngôn ngữ hiện tại vẫn nhận ra), `tag` là mã BCP 47 cho `Intl` và giọng đọc,
 * nhận giọng của trình duyệt. File này không import gì: client, server và `node --test` cùng dùng.
 */
export const LANGUAGES = {
  vi: { name: 'Tiếng Việt', tag: 'vi-VN' },
  en: { name: 'English', tag: 'en-US' },
  zh: { name: '简体中文', tag: 'zh-CN' },
  fr: { name: 'Français', tag: 'fr-FR' },
  es: { name: 'Español', tag: 'es-ES' },
  id: { name: 'Bahasa Indonesia', tag: 'id-ID' },
} as const;

export type Locale = keyof typeof LANGUAGES;
export const locales = ['vi', 'en', 'zh', 'fr', 'es', 'id'] as const satisfies readonly Locale[];

export const defaultLocale: Locale = 'vi';

/** Cookie lưu ngôn ngữ người dùng chọn. */
export const LOCALE_COOKIE = 'NEXT_LOCALE';

export function isLocale(value: unknown): value is Locale {
  return (locales as readonly unknown[]).includes(value);
}

/**
 * Chỗ chỉ có tiếng Việt và tiếng Anh (chữ của khoá học, AI trả lời, ảnh Pixabay...): người dùng tiếng Việt nhận tiếng Việt, MỌI ngôn ngữ khác nhận tiếng Anh. Đừng viết
 * `locale === 'en' ? 'en' : 'vi'`: bốn ngôn ngữ mới sẽ thành tiếng Việt.
 */
export function viOrEn(locale: string): 'vi' | 'en' {
  return locale === 'vi' ? 'vi' : 'en';
}

/** Mã BCP 47 đầy đủ của ngôn ngữ giao diện; lạ thì tiếng Anh. */
export function localeTag(locale: string): string {
  return LANGUAGES[isLocale(locale) ? locale : 'en'].tag;
}

/**
 * Giá trị cho thuộc tính `lang` của HTML. Chữ Trung phải nói rõ giản thể (`zh-CN`): với `zh` trần, trình duyệt có thể chọn font chữ Nhật cho chữ Hán.
 */
export function htmlLang(locale: string): string {
  return locale === 'zh' ? LANGUAGES.zh.tag : locale;
}

/**
 * `lang` cho phần màn chỉ có tiếng Anh ở bốn ngôn ngữ mới (khu Moov admin, Điều khoản, Chính sách bảo mật), để trình đọc màn hình đọc đúng giọng. Tiếng Việt thì không đặt.
 */
export function englishOnlyLang(locale: string): 'en' | undefined {
  return locale === 'vi' ? undefined : 'en';
}

/** Một mục của `Accept-Language` thành ngôn ngữ giao diện; null khi app không có. Đài Loan, Hồng Kông, Ma Cao và chữ phồn thể nhận tiếng Anh. */
function fromTag(tag: string): Locale | null {
  const [primary, ...rest] = tag.toLowerCase().split('-');
  if (primary === 'zh') {
    if (rest.includes('hant')) return 'en';
    if (rest.includes('hans')) return 'zh';
    return rest.some((part) => part === 'tw' || part === 'hk' || part === 'mo') ? 'en' : 'zh';
  }
  // `in` là mã cũ của tiếng Indonesia (một số máy Android vẫn gửi).
  if (primary === 'in') return 'id';
  return isLocale(primary) ? primary : null;
}

/** Ngôn ngữ đầu tiên app có trong `Accept-Language`, theo thứ tự ưu tiên của trình duyệt (`q`, bằng nhau thì theo thứ tự viết); null khi không có. */
export function fromAcceptLanguage(header: string): Locale | null {
  const ranked = header
    .split(',')
    .map((part) => {
      const [tag, ...params] = part.split(';').map((piece) => piece.trim());
      const q = params.find((param) => param.startsWith('q='));
      return { tag, q: q ? Number(q.slice(2)) : 1 };
    })
    .filter((entry) => entry.q > 0)
    .sort((a, b) => b.q - a.q);
  for (const { tag } of ranked) {
    const locale = fromTag(tag);
    if (locale) return locale;
  }
  return null;
}

/** Ghi ngôn ngữ người dùng chọn (chỉ gọi ở trình duyệt); `i18n/request.ts` đọc cookie này ở request sau. */
export function rememberLocale(locale: Locale) {
  document.cookie = `${LOCALE_COOKIE}=${locale}; path=/; max-age=31536000; samesite=lax`;
}
