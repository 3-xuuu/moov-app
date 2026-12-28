import { getRequestConfig } from 'next-intl/server';
import { cookies, headers } from 'next/headers';
import { getPublicCenter } from '@/shared/api/server';
import { slugOfCustomHost } from '@/shared/customHost';
import { SLUG } from '@/shared/slug';
import { defaultLocale, fromAcceptLanguage, isLocale, LANG_HEADER, LOCALE_COOKIE, type Locale } from './config';
import { withFallback, type Tree } from './messages';

const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

/** Host của request, không cổng, chữ thường (như `proxy.ts`). */
async function requestHost(): Promise<string> {
  return ((await headers()).get('host') ?? '').split(':')[0].toLowerCase();
}

/** Ngôn ngữ của trung tâm có slug này (C1: đặt lúc đăng ký theo quốc gia, đổi ở mục Thương hiệu); null khi không có hay api lỗi. */
async function centerLocale(slug: string): Promise<Locale | null> {
  try {
    // `getPublicCenter` có `cache` của React: layout của khu học sinh và khu quản trị cũng gọi đúng hàm này, nên trong cùng request chỉ một lần gọi api
    // (không thêm lần nào so với trước C1). Không cache giữa các request để đổi ngôn ngữ ở Thương hiệu có hiệu lực ngay.
    const center = await getPublicCenter(slug);
    return center?.locale && isLocale(center.locale) ? center.locale : null;
  } catch {
    // Ngôn ngữ chỉ là thứ tự ưu tiên: api lỗi không được làm hỏng trang.
    return null;
  }
}

/**
 * Ngôn ngữ không nằm trên URL, để link QR (`/activate?code=...`) chỉ có một dạng.
 * Host trung tâm: cookie người dùng chọn → ngôn ngữ của trung tâm → tiếng Việt (không đoán theo trình duyệt).
 * Host Moov: `?lang=` của trang công khai (proxy.ts đưa vào header, để công cụ tìm kiếm đọc được từng bản) → cookie người dùng chọn → Accept-Language → tiếng Việt.
 */
async function resolveLocale(): Promise<Locale> {
  if ((await requestHost()) === APP_DOMAIN) {
    const fromUrl = (await headers()).get(LANG_HEADER);
    if (isLocale(fromUrl)) return fromUrl;
  }
  const fromCookie = (await cookies()).get(LOCALE_COOKIE)?.value;
  if (fromCookie && isLocale(fromCookie)) return fromCookie;

  const host = await requestHost();
  const suffix = `.${APP_DOMAIN}`;
  if (host.endsWith(suffix)) {
    const slug = host.slice(0, -suffix.length);
    return (SLUG.test(slug) ? await centerLocale(slug) : null) ?? defaultLocale;
  }

  return fromAcceptLanguage((await headers()).get('accept-language') ?? '') ?? defaultLocale;
}

/** Chuỗi của một ngôn ngữ. `vi`, `en` đủ khoá; bốn ngôn ngữ còn lại được bù bằng tiếng Anh (`messages.ts`). */
async function loadMessages(locale: Locale): Promise<Tree> {
  const own: Tree = (await import(`../../messages/${locale}.json`)).default;
  if (locale === 'vi' || locale === 'en') return own;
  const en: Tree = (await import('../../messages/en.json')).default;
  return withFallback(en, own);
}

/** Giờ hiện trên mọi màn khi không biết trung tâm (khu Moov, host lạ, api lỗi). */
const DEFAULT_TIME_ZONE = 'Asia/Ho_Chi_Minh';

/**
 * Múi giờ của trung tâm theo host (subdomain hay tên miền riêng). Không đặt thì next-intl lấy múi giờ của MÁY CHỦ (UTC trong container): giờ nộp bài hiện lệch 7 tiếng.
 */
async function resolveTimeZone(): Promise<string> {
  const host = await requestHost();
  if (host === APP_DOMAIN) return DEFAULT_TIME_ZONE;
  const suffix = `.${APP_DOMAIN}`;
  try {
    const slug = host.endsWith(suffix) ? host.slice(0, -suffix.length) : await slugOfCustomHost(host);
    const zone = slug && SLUG.test(slug) ? (await getPublicCenter(slug))?.timezone : null;
    if (!zone) return DEFAULT_TIME_ZONE;
    // Tên múi giờ mà trình duyệt/Node không biết thì Intl ném lỗi: kiểm ở đây, không để hỏng cả trang.
    new Intl.DateTimeFormat('en', { timeZone: zone });
    return zone;
  } catch {
    return DEFAULT_TIME_ZONE;
  }
}

export default getRequestConfig(async () => {
  const locale = await resolveLocale();
  return {
    locale,
    timeZone: await resolveTimeZone(),
    messages: await loadMessages(locale),
  };
});
