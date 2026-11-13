import type { MetadataRoute } from 'next';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { WORLDS } from '@/features/public-site/worlds';

const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

export const dynamic = 'force-dynamic';

/** Các trang công khai của trang Moov. App của từng trung tâm cần mã hoặc đăng nhập nên không liệt kê. */
export default function sitemap(): MetadataRoute.Sitemap {
  const base = `https://${APP_DOMAIN}`;
  // Hai khu (plan mục "Web công khai"): gia đình ở gốc, trung tâm dưới /educators. /pricing cũ chuyển hẳn sang /educators/pricing.
  return [
    { url: `${base}/`, changeFrequency: 'weekly', priority: 1 },
    { url: `${base}/parents`, changeFrequency: 'daily', priority: 0.9 },
    { url: `${base}/worlds`, changeFrequency: 'monthly', priority: 0.8 },
    ...WORLDS.map((world) => ({ url: `${base}/worlds/${world.slug}`, changeFrequency: 'monthly' as const, priority: 0.6 })),
    { url: `${base}/start`, changeFrequency: 'monthly', priority: 0.8 },
    { url: `${base}/educators`, changeFrequency: 'monthly', priority: 0.8 },
    { url: `${base}/educators/features`, changeFrequency: 'monthly', priority: 0.7 },
    { url: `${base}/educators/pricing`, changeFrequency: 'monthly', priority: 0.7 },
    { url: `${base}/contact`, changeFrequency: 'monthly', priority: 0.5 },
    { url: `${base}/terms`, changeFrequency: 'yearly', priority: 0.3 },
    { url: `${base}/privacy`, changeFrequency: 'yearly', priority: 0.3 },
    // Chưa có backend thì /register chuyển sang /contact (proxy.ts), không đưa vào sitemap.
    ...(siteWithoutApi() ? [] : [{ url: `${base}/register`, changeFrequency: 'monthly' as const, priority: 0.6 }]),
  ];
}
