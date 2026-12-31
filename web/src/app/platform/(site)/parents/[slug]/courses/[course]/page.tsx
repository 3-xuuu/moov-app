import type { Metadata } from 'next';
import { getLocale, getTranslations } from 'next-intl/server';
import { notFound } from 'next/navigation';
import { localeTag } from '@/i18n/config';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { isCategory } from '@/features/public-site/categories';
import { introFromLanding } from '@/features/course-intro/model';
import type { CourseIntroData } from '@/features/course-intro/types';
import { COURSE_CENTER_SLUG, COURSES, courseByKeyOrId } from '@/features/public-site/courses/data';
import { CoursePage, type CourseRef } from '@/features/public-site/courses/CoursePage';
import { pageMetadata } from '@/features/public-site/seo';
import { viewerCountry } from '@/features/public-site/viewerCountry';
import { getCenterPaymentMethods, getCenterShopProducts, getCourseLanding, getDirectoryEntry, requestOrigin, type CenterShopProduct, type CourseLanding, type DirectoryEntry } from '@/shared/api/server';
import { centerUrl } from '@/shared/urls';

type Params = { slug: string; course: string };
type Search = { country?: string | string[] };

/** Gói mua được ở nước của khách; chưa biết nước thì giữ cả. */
const sellable = (country: string) => (product: CenterShopProduct) => !product.countries || !country || product.countries.includes(country);

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Trang giới thiệu khoá cho phụ huynh, của mọi trung tâm: `<khoá>` là id khoá hay, ở Future Education, tên ngắn của 3 khoá (`COURSES`). Mọi nội dung đọc từ dữ liệu khoá
 * (cùng `CourseIntro` với trang trong app). Khoá không có, chưa xuất bản hay thuộc trung tâm khác là 404.
 */
async function resolve({ slug, course: param }: Params): Promise<{ course: CourseRef; landing: CourseLanding; intro: CourseIntroData; center: DirectoryEntry | null; centerName: string; sold: CenterShopProduct[] } | null> {
  if (siteWithoutApi()) return null;
  const known = slug === COURSE_CENTER_SLUG ? courseByKeyOrId(param) : null;
  const courseId = known?.courseId ?? (UUID.test(param) ? param : null);
  if (!courseId) return null;
  const locale = await getLocale();
  const [landing, center] = await Promise.all([getCourseLanding(slug, courseId, locale), getDirectoryEntry(slug)]);
  const intro = landing ? introFromLanding(landing) : null;
  if (!landing || !intro) return null;
  const course: CourseRef = { key: known?.key ?? courseId, courseId, name: landing.title };
  const sold = known ? await getCenterShopProducts(slug, locale) : [];
  return { course, landing, intro, center, centerName: center?.name ?? (slug === COURSE_CENTER_SLUG ? 'Future Education' : slug), sold };
}

/** Ô chọn khoá của form tư vấn: các khoá trung tâm đang bán ở nước của khách, tên lấy từ dữ liệu khoá (đổi tên ở Studio là đổi theo). */
function formCoursesFor(course: CourseRef, sold: CenterShopProduct[], country: string): { key: string; name: string }[] {
  const names = new Map<string, string>([[course.courseId, course.name]]);
  for (const detail of sold.filter(sellable(country)).flatMap((p) => p.courseDetails ?? [])) if (!names.has(detail.id)) names.set(detail.id, detail.title);
  const order = (id: string) => COURSES.findIndex((c) => c.courseId === id);
  return [...names].sort(([a], [b]) => order(a) - order(b)).map(([id, name]) => ({ key: courseByKeyOrId(id)?.key ?? id, name }));
}

export async function generateMetadata({ params }: { params: Promise<Params> }): Promise<Metadata> {
  const route = await params;
  const [found, t, locale] = await Promise.all([resolve(route), getTranslations('site.coursePage.meta'), getLocale()]);
  if (!found) return { title: t('notFound'), robots: { index: false } };
  const { course, intro, centerName } = found;
  const names = new Intl.DisplayNames([localeTag(locale)], { type: 'language' });
  const languages = new Intl.ListFormat(localeTag(locale), { type: 'conjunction' }).format(intro.languages.map((code) => names.of(code) ?? code));
  const about = intro.description ?? course.name;
  return pageMetadata({
    title: intro.ageMin && intro.ageMax ? t('titleAge', { name: course.name, min: intro.ageMin, max: intro.ageMax, center: centerName }) : t('title', { name: course.name, center: centerName }),
    // Đoạn mở đầu dài: cắt ngắn trước để phần ngôn ngữ và lời mời ở cuối không bị cắt mất.
    description: t('description', { intro: about.length > 150 ? `${about.slice(0, 150).trimEnd()}…` : about, languages }),
    path: `/parents/${route.slug}/courses/${course.key}`,
  });
}

export default async function CourseLandingPage({ params, searchParams }: { params: Promise<Params>; searchParams: Promise<Search> }) {
  const [route, search] = await Promise.all([params, searchParams]);
  const param = Array.isArray(search.country) ? search.country[0] : search.country;
  const [found, origin, country] = await Promise.all([resolve(route), requestOrigin(), viewerCountry(param)]);
  if (!found) notFound();
  const paymentMethods = await getCenterPaymentMethods(route.slug);
  const { category } = found.landing;
  return (
    <CoursePage
      course={found.course}
      intro={found.intro}
      world={found.landing.world ?? null}
      products={found.landing.products.filter(sellable(country))}
      paymentMethods={paymentMethods}
      // Tên miền riêng nếu có: cổng thanh toán đưa khách về đó, và token xem đơn chỉ có ở host đã đặt đơn.
      appBase={found.center?.origin || centerUrl(origin, route.slug, '')}
      zaloOnly={siteWithoutApi()}
      centerSlug={route.slug}
      centerName={found.centerName}
      formCourses={formCoursesFor(found.course, found.sold, country)}
      custom={found.landing.custom}
      center={found.center}
      category={category && isCategory(category) ? category : null}
      country={country}
      restricted={Boolean(found.landing.countries) || found.landing.products.some((product) => product.countries)}
      urlCountry={/^[A-Za-z]{2}$/.test(param ?? '') ? param!.toUpperCase() : ''}
      countries={found.landing.countries ?? null}
    />
  );
}
