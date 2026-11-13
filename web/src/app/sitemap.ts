import type { MetadataRoute } from 'next';

const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

export const dynamic = 'force-dynamic';

/** Các trang công khai của trang Moov. App của từng trung tâm cần mã hoặc đăng nhập nên không liệt kê. */
export default function sitemap(): MetadataRoute.Sitemap {
  const base = `https://${APP_DOMAIN}`;
  return [
    { url: `${base}/`, changeFrequency: 'weekly', priority: 1 },
    { url: `${base}/parents`, changeFrequency: 'daily', priority: 0.9 },
    { url: `${base}/educators`, changeFrequency: 'monthly', priority: 0.8 },
    { url: `${base}/worlds`, changeFrequency: 'monthly', priority: 0.7 },
    { url: `${base}/pricing`, changeFrequency: 'monthly', priority: 0.8 },
    { url: `${base}/register`, changeFrequency: 'monthly', priority: 0.6 },
  ];
}
