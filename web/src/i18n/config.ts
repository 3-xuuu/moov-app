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

/*
 * `?lang=` của trang công khai trên trang Moov (B29 L6). Ngôn ngữ không nằm trong đường dẫn nên công cụ tìm kiếm chỉ thấy một bản; tham số này cho mỗi ngôn ngữ một địa chỉ.
 * Host của trung tâm và link QR không dùng.
 */
export const LANG_PARAM = 'lang';
/** Header nội bộ `proxy.ts` đặt cho `request.ts` (và `pageMetadata`): ngôn ngữ của `?lang=`. Proxy luôn xoá giá trị client gửi vào. */
export const LANG_HEADER = 'x-moov-lang';

/** Các trang công khai dưới `app/platform/(site)` có metadata riêng. Trang đăng nhập, `/verify` và khu quản trị không nhận `?lang=`. */
const LANG_PAGES = /^\/($|(parents|worlds|start|contact|educators|terms|privacy)(\/|$))/;

/** Ngôn ngữ `?lang=` chọn cho đường dẫn này; null khi trang không nhận hay giá trị lạ. */
export function urlLocale(pathname: string, value: string | null): Locale | null {
  return LANG_PAGES.test(pathname) && isLocale(value) ? value : null;
}

const langUrl = (path: string, locale: Locale) => `${path}?${LANG_PARAM}=${locale}`;

/**
 * Canonical và hreflang của một trang. `path` không kèm query (đường dẫn hay URL đầy đủ). Canonical là chính trang đang xem: kèm `?lang=` khi địa chỉ có, không thì không.
 * `available` là các ngôn ngữ trang thật sự có (Điều khoản, Chính sách bảo mật chỉ vi và en); xin ngôn ngữ khác thì canonical là bản tiếng Anh đang hiện.
 */
export function langAlternates(path: string, lang: Locale | null, available: readonly Locale[] = locales) {
  const languages: Record<string, string> = Object.fromEntries(available.map((locale) => [locale === 'zh' ? 'zh-Hans' : locale, langUrl(path, locale)]));
  languages['x-default'] = path;
  return { canonical: lang ? langUrl(path, available.includes(lang) ? lang : 'en') : path, languages };
}

/** `og:locale` (dạng `fr_FR`). */
export function ogLocale(locale: string): string {
  return localeTag(locale).replace('-', '_');
}

/** Đường dẫn cùng query đã bỏ `lang` (các tham số khác giữ nguyên); null khi địa chỉ không có `lang`. */
export function withoutLang(pathname: string, search: string): string | null {
  const params = new URLSearchParams(search);
  if (!params.has(LANG_PARAM)) return null;
  params.delete(LANG_PARAM);
  const rest = params.toString();
  return rest ? `${pathname}?${rest}` : pathname;
}
