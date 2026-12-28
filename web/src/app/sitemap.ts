import { COURSE_CENTER_SLUG, courseHref, COURSES } from '@/features/public-site/courses/data';
import type { MetadataRoute } from 'next';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { langAlternates, type Locale } from '@/i18n/config';
import { WORLDS } from '@/features/public-site/worlds';
import { getCatalogLinks, getDirectory } from '@/shared/api/server';

const APP_DOMAIN = process.env.APP_DOMAIN ?? 'app.moovpark.com';

export const dynamic = 'force-dynamic';

const LEGAL_PAGES = /\/(terms|privacy)$/;
const LEGAL_LANGUAGES: readonly Locale[] = ['vi', 'en'];

/** Trần số trang danh bạ đưa vào sitemap (48 trung tâm mỗi trang): giữ sitemap dưới 50.000 URL và số lượt gọi api nhỏ. */
const MAX_DIRECTORY_PAGES = 20;

/**
 * Trang phân hệ có khoá và trang khoá, ở mọi nước (khoá giới hạn nước vẫn có trang). Ba khoá Future Education có trang viết sẵn nên luôn có
 * trong sitemap, kể cả khi api lỗi hay khoá đang không có gói.
 */
async function coursePages(base: string): Promise<MetadataRoute.Sitemap> {
  if (siteWithoutApi()) return [];
  const categories = new Set<string>();
  const courses = new Set<string>(COURSES.map((course) => courseHref(COURSE_CENTER_SLUG, course.courseId)));
  try {
    for (const link of await getCatalogLinks()) {
      courses.add(courseHref(link.centerSlug, link.courseId));
      if (link.category) categories.add(link.category);
    }
  } catch {
    // Giữ phần viết sẵn: api lỗi không được làm mất trang đã có trong sitemap.
  }
  return [
    ...[...categories].map((category) => ({ url: `${base}/parents/category/${category}`, changeFrequency: 'weekly' as const, priority: 0.8 })),
    ...[...courses].map((path) => ({ url: `${base}${path}`, changeFrequency: 'weekly' as const, priority: 0.7 })),
  ];
}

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
  const [centers, courses] = await Promise.all([centerPages(base), coursePages(base)]);
  // Hai khu (plan mục "Web công khai"): gia đình ở gốc, trung tâm dưới /educators. /pricing cũ chuyển hẳn sang /educators/pricing.
  const pages: MetadataRoute.Sitemap = [
    { url: `${base}/`, changeFrequency: 'weekly', priority: 1 },
    { url: `${base}/parents`, changeFrequency: 'daily', priority: 0.9 },
    ...courses,
    ...centers,
    { url: `${base}/worlds`, changeFrequency: 'monthly', priority: 0.8 },
    ...WORLDS.map((world) => ({ url: `${base}/worlds/${world.slug}`, changeFrequency: 'monthly' as const, priority: 0.6 })),
    { url: `${base}/start`, changeFrequency: 'monthly', priority: 0.8 },
    { url: `${base}/educators`, changeFrequency: 'monthly', priority: 0.8 },
    { url: `${base}/educators/features`, changeFrequency: 'monthly', priority: 0.7 },
    { url: `${base}/educators/pricing`, changeFrequency: 'monthly', priority: 0.7 },
    { url: `${base}/contact`, changeFrequency: 'monthly', priority: 0.5 },
    { url: `${base}/terms`, changeFrequency: 'yearly', priority: 0.3 },
    { url: `${base}/privacy`, changeFrequency: 'yearly', priority: 0.3 },
  ];
  return [
    // Mỗi trang kèm bản ngôn ngữ `?lang=`, cùng danh sách với thẻ hreflang của trang (`pageMetadata`).
    ...pages.map((page) => ({ ...page, alternates: { languages: langAlternates(page.url, null, LEGAL_PAGES.test(page.url) ? LEGAL_LANGUAGES : undefined).languages } })),
    // Chưa có backend thì /register chuyển sang /contact (proxy.ts), không đưa vào sitemap. Trang đăng ký không có `?lang=`.
    ...(siteWithoutApi() ? [] : [{ url: `${base}/register`, changeFrequency: 'monthly' as const, priority: 0.6 }]),
  ];
}
