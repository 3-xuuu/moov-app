import type { Metadata } from 'next';
import { headers } from 'next/headers';
import { getLocale } from 'next-intl/server';
import { isLocale, LANG_HEADER, langAlternates, locales, ogLocale, type Locale } from '@/i18n/config';

/** Cùng biến với `robots.ts` và `sitemap.ts`: đọc lúc chạy (các trang công khai render theo request vì CSP nonce). */
export const SITE_ORIGIN = `https://${process.env.APP_DOMAIN ?? 'app.moovpark.com'}`;

const OG_IMAGE = { url: '/site/og.jpg', width: 1200, height: 630 };

/** `?lang=` của request này (proxy.ts đã kiểm); null khi địa chỉ không có. */
async function urlLang(): Promise<Locale | null> {
  const value = (await headers()).get(LANG_HEADER);
  return isLocale(value) ? value : null;
}

/** URL đầy đủ của trang đang xem cho JSON-LD: cùng địa chỉ với canonical. */
export async function pageUrl(path: string): Promise<string> {
  return `${SITE_ORIGIN}${langAlternates(path, await urlLang()).canonical}`;
}

/**
 * Metadata chung của một trang công khai: canonical, hreflang, Open Graph và thẻ Twitter. `path` là đường dẫn KHÔNG kèm bộ lọc
 * (`/parents?country=...` có canonical là `/parents`, để các biến thể của bộ lọc không bị coi là trang trùng); `?lang=` thì giữ
 * (mỗi ngôn ngữ một bản, `langAlternates`). `languages` chỉ truyền khi trang không có đủ sáu ngôn ngữ.
 * `metadataBase` đặt ở layout của khu (site), nên các đường dẫn ở đây là tương đối.
 */
export async function pageMetadata(opts: { title: string; description: string; path: string; languages?: readonly Locale[] }): Promise<Metadata> {
  const [lang, locale] = await Promise.all([urlLang(), getLocale()]);
  const available = opts.languages ?? locales;
  const alternates = langAlternates(opts.path, lang, available);
  const shown = isLocale(locale) && available.includes(locale) ? locale : 'en';
  return {
    title: opts.title,
    description: opts.description,
    alternates,
    openGraph: { type: 'website', siteName: 'Moov App', locale: ogLocale(shown), title: opts.title, description: opts.description, url: alternates.canonical, images: [OG_IMAGE] },
    twitter: { card: 'summary_large_image', title: opts.title, description: opts.description, images: [OG_IMAGE.url] },
  };
}

/**
 * Dữ liệu có cấu trúc (JSON-LD) cho công cụ tìm kiếm. Là khối dữ liệu `application/ld+json`, trình duyệt không chạy nó
 * nên CSP không cần nonce. Dấu `<` được escape để chuỗi trong dữ liệu (tên trung tâm do người dùng nhập) không đóng
 * thẻ script sớm.
 */
export function JsonLd({ data }: { data: Record<string, unknown> }) {
  return <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: JSON.stringify(data).replace(/</g, '\\u003c') }} />;
}
