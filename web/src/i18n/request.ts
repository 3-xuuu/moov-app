import { getRequestConfig } from 'next-intl/server';
import { cookies, headers } from 'next/headers';
import { getPublicCenter } from '@/shared/api/server';
import { SLUG } from '@/shared/slug';
import { defaultLocale, isLocale, LOCALE_COOKIE, type Locale } from './config';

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
 * Host Moov: cookie người dùng chọn → Accept-Language → tiếng Việt.
 */
async function resolveLocale(): Promise<Locale> {
  const fromCookie = (await cookies()).get(LOCALE_COOKIE)?.value;
  if (fromCookie && isLocale(fromCookie)) return fromCookie;

  const host = await requestHost();
  const suffix = `.${APP_DOMAIN}`;
  if (host.endsWith(suffix)) {
    const slug = host.slice(0, -suffix.length);
    return (SLUG.test(slug) ? await centerLocale(slug) : null) ?? defaultLocale;
  }

  const acceptLanguage = (await headers()).get('accept-language') ?? '';
  const preferred = acceptLanguage
    .split(',')
    .map((part) => part.split(';')[0].trim().slice(0, 2).toLowerCase())
    .find(isLocale);
  return preferred ?? defaultLocale;
}

export default getRequestConfig(async () => {
  const locale = await resolveLocale();
  return {
    locale,
    messages: (await import(`../../messages/${locale}.json`)).default,
  };
});
