import type { Metadata } from 'next';

/** Cùng biến với `robots.ts` và `sitemap.ts`: đọc lúc chạy (các trang công khai render theo request vì CSP nonce). */
export const SITE_ORIGIN = `https://${process.env.APP_DOMAIN ?? 'app.moovpark.com'}`;

const OG_IMAGE = { url: '/site/og.jpg', width: 1200, height: 630 };

/**
 * Metadata chung của một trang công khai: canonical, Open Graph và thẻ Twitter. `path` là đường dẫn KHÔNG kèm bộ lọc
 * (`/parents?country=...` có canonical là `/parents`, để các biến thể của bộ lọc không bị coi là trang trùng).
 * `metadataBase` đặt ở layout của khu (site), nên các đường dẫn ở đây là tương đối.
 */
export function pageMetadata(opts: { title: string; description: string; path: string }): Metadata {
  return {
    title: opts.title,
    description: opts.description,
    alternates: { canonical: opts.path },
    openGraph: { type: 'website', siteName: 'Moov App', title: opts.title, description: opts.description, url: opts.path, images: [OG_IMAGE] },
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
