import type { Metadata } from 'next';
import { getLocale } from 'next-intl/server';
import { notFound } from 'next/navigation';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { introFromLanding } from '@/features/course-intro/model';
import type { CourseIntroData } from '@/features/course-intro/types';
import { COURSE_CENTER_SLUG, COURSES, courseByKeyOrId } from '@/features/public-site/courses/data';
import { CoursePage, type CourseRef } from '@/features/public-site/courses/CoursePage';
import { pageMetadata } from '@/features/public-site/seo';
import { getCenterShopProducts, getCourseLanding, getDirectoryEntry, requestOrigin, type CourseLanding } from '@/shared/api/server';
import { centerUrl } from '@/shared/urls';

type Params = { slug: string; course: string };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Trang giới thiệu khoá cho phụ huynh, của mọi trung tâm: `<khoá>` là id khoá hay, ở Future Education, tên ngắn của 3 khoá (`COURSES`). Mọi nội dung đọc từ dữ liệu khoá
 * (cùng `CourseIntro` với trang trong app). Khoá không có, chưa xuất bản hay thuộc trung tâm khác là 404.
 */
async function resolve({ slug, course: param }: Params): Promise<{ course: CourseRef; landing: CourseLanding; intro: CourseIntroData; centerName: string; formCourses: { key: string; name: string }[] } | null> {
  if (siteWithoutApi()) return null;
  const known = slug === COURSE_CENTER_SLUG ? courseByKeyOrId(param) : null;
  const courseId = known?.courseId ?? (UUID.test(param) ? param : null);
  if (!courseId) return null;
  const [landing, center] = await Promise.all([getCourseLanding(slug, courseId, await getLocale()), getDirectoryEntry(slug)]);
  const intro = landing ? introFromLanding(landing) : null;
  if (!landing || !intro) return null;
  const course: CourseRef = { key: known?.key ?? courseId, courseId, name: landing.title };
  // Ô chọn khoá của form tư vấn: các khoá trung tâm đang bán, tên lấy từ dữ liệu khoá (đổi tên ở Studio là đổi theo).
  const sold = known ? await getCenterShopProducts(slug) : [];
  const names = new Map<string, string>([[courseId, landing.title]]);
  for (const detail of sold.flatMap((p) => p.courseDetails ?? [])) if (!names.has(detail.id)) names.set(detail.id, detail.title);
  const order = (id: string) => COURSES.findIndex((c) => c.courseId === id);
  const formCourses = [...names]
    .sort(([a], [b]) => order(a) - order(b))
    .map(([id, name]) => ({ key: courseByKeyOrId(id)?.key ?? id, name }));
  return { course, landing, intro, centerName: center?.name ?? (slug === COURSE_CENTER_SLUG ? 'Future Education' : slug), formCourses };
}

export async function generateMetadata({ params }: { params: Promise<Params> }): Promise<Metadata> {
  const route = await params;
  const found = await resolve(route);
  if (!found) return { title: 'Khoá học', robots: { index: false } };
  const { course, intro, centerName } = found;
  const age = intro.ageMin && intro.ageMax ? ` cho bé ${intro.ageMin} đến ${intro.ageMax} tuổi` : '';
  return pageMetadata({
    title: `${course.name}${age} | ${centerName}`,
    // Đoạn mở đầu dài: cắt ngắn trước để lời kêu gọi ở cuối không bị cắt mất.
    description: `${(intro.description ?? course.name).slice(0, 170).trimEnd()}… Xem lộ trình, học phí và đăng ký hoặc nhận tư vấn miễn phí.`,
    path: `/parents/${route.slug}/courses/${route.course}`,
  });
}

export default async function CourseLandingPage({ params }: { params: Promise<Params> }) {
  const route = await params;
  const [found, origin] = await Promise.all([resolve(route), requestOrigin()]);
  if (!found) notFound();
  return (
    <CoursePage
      course={found.course}
      intro={found.intro}
      world={found.landing.world ?? null}
      products={found.landing.products}
      appBase={centerUrl(origin, route.slug, '')}
      zaloOnly={siteWithoutApi()}
      centerSlug={route.slug}
      centerName={found.centerName}
      formCourses={found.formCourses}
      custom={found.landing.custom}
    />
  );
}
