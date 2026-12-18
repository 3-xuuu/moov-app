import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { COURSE_CENTER_SLUG, COURSES, courseByKeyOrId, genericCourse, type CourseContent } from '@/features/public-site/courses/data';
import { CoursePage } from '@/features/public-site/courses/CoursePage';
import { pageMetadata } from '@/features/public-site/seo';
import { getCourseLanding, getDirectoryEntry, requestOrigin, type CenterShopProduct, type CourseLanding, type LandingCustom } from '@/shared/api/server';
import { centerUrl } from '@/shared/urls';

type Params = { slug: string; course: string };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Trang giới thiệu khoá cho phụ huynh, của mọi trung tâm: `<khoá>` là id khoá (trang tự dựng từ dữ liệu khoá, `genericCourse`) hay, ở Future Education,
 * tên ngắn của 3 khoá có bản viết tay (`COURSES`). Khoá không có, chưa xuất bản hay thuộc trung tâm khác là 404.
 */
async function resolve({ slug, course: param }: Params): Promise<{ course: CourseContent; products: CenterShopProduct[]; centerName: string; formCourses: { key: string; name: string }[]; custom?: LandingCustom } | null> {
  const noApi = siteWithoutApi();
  const handwritten = slug === COURSE_CENTER_SLUG ? courseByKeyOrId(param) : null;
  const courseId = handwritten?.courseId ?? (UUID.test(param) ? param : null);
  if (!courseId) return null;
  let landing: CourseLanding | null = null;
  let centerName = slug === COURSE_CENTER_SLUG ? 'Future Education' : slug;
  if (!noApi) {
    const [found, center] = await Promise.all([getCourseLanding(slug, courseId), getDirectoryEntry(slug)]);
    landing = found;
    if (center) centerName = center.name;
  }
  // Chưa có api (bản tạm) hay api chưa có khoá: chỉ bản viết tay hiện được.
  if (!landing && !handwritten) return null;
  const course = handwritten ?? genericCourse(landing!);
  const formCourses = handwritten ? COURSES.map((c) => ({ key: c.key, name: c.name })) : [{ key: course.key, name: course.name }];
  return { course, products: landing?.products ?? [], centerName, formCourses, custom: landing?.custom };
}

export async function generateMetadata({ params }: { params: Promise<Params> }): Promise<Metadata> {
  const route = await params;
  const found = await resolve(route);
  if (!found) return { title: 'Khoá học', robots: { index: false } };
  const { course, centerName } = found;
  return pageMetadata({
    title: `${course.name}${course.ageLabel ? ` cho bé ${course.ageLabel}` : ''} | ${centerName}`,
    description: `${course.benefit} Xem lộ trình, học phí và đăng ký hoặc nhận tư vấn miễn phí.`.slice(0, 300),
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
      products={found.products}
      appBase={centerUrl(origin, route.slug, '')}
      zaloOnly={siteWithoutApi()}
      centerSlug={route.slug}
      centerName={found.centerName}
      formCourses={found.formCourses}
      custom={found.custom}
    />
  );
}
