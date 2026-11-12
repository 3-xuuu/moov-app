import type { MetadataRoute } from 'next';

const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

// Đọc APP_DOMAIN lúc chạy, không đóng băng lúc build (image dùng chung cho nhiều môi trường).
export const dynamic = 'force-dynamic';

/** Dùng chung cho trang Moov và mọi subdomain trung tâm: khu quản trị và api không cần lập chỉ mục. */
export default function robots(): MetadataRoute.Robots {
  return {
    rules: { userAgent: '*', allow: '/', disallow: ['/admin', '/moov-admin', '/api/'] },
    sitemap: `https://${APP_DOMAIN}/sitemap.xml`,
  };
}
