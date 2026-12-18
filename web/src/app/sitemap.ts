import { COURSE_CENTER_SLUG, COURSES } from '@/features/public-site/courses/data';
import type { MetadataRoute } from 'next';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { WORLDS } from '@/features/public-site/worlds';
import { getDirectory } from '@/shared/api/server';

const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

export const dynamic = 'force-dynamic';

/** Trần số trang danh bạ đưa vào sitemap (48 trung tâm mỗi trang): giữ sitemap dưới 50.000 URL và số lượt gọi api nhỏ. */
const MAX_DIRECTORY_PAGES = 20;

/**
 * Trang riêng của các trung tâm trên danh bạ. Api lỗi thì bỏ phần này chứ không làm hỏng cả sitemap: các trang còn lại
 * vẫn phải lên được.
 */
async function centerPages(base: string): Promise<MetadataRoute.Sitemap> {
  if (siteWithoutApi()) return [];
  try {
    const out: MetadataRoute.Sitemap = [];
    for (let page = 0; page < MAX_DIRECTORY_PAGES; page++) {
      const directory = await getDirectory({ page });
      out.push(...directory.items.map((center) => ({ url: `${base}/parents/${center.slug}`, changeFrequency: 'weekly' as const, priority: 0.6 })));
      if ((page + 1) * directory.size >= directory.total) break;
    }
    return out;
  } catch {
    return [];
  }
}

/** Các trang công khai của trang Moov. App của từng trung tâm cần mã hoặc đăng nhập nên không liệt kê. */
export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  const base = `https://${APP_DOMAIN}`;
  const centers = await centerPages(base);
  // Hai khu (plan mục "Web công khai"): gia đình ở gốc, trung tâm dưới /educators. /pricing cũ chuyển hẳn sang /educators/pricing.
  return [
    { url: `${base}/`, changeFrequency: 'weekly', priority: 1 },
    { url: `${base}/parents`, changeFrequency: 'daily', priority: 0.9 },
    ...centers,
    ...COURSES.map((course) => ({ url: `${base}/parents/${COURSE_CENTER_SLUG}/courses/${course.key}`, changeFrequency: 'monthly' as const, priority: 0.7 })),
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
