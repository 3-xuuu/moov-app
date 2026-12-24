/**
 * Tên ngắn của 3 khoá Future Education trên URL trang phụ huynh (`/parents/future-education-group/courses/<khoá>`). Chỉ là bảng tra key → id khoá:
 * mọi nội dung (chặng, bài, số liệu, kỹ năng, chứng chỉ, tính năng phụ huynh) đọc từ dữ liệu khoá qua `CourseIntro`, không viết tay ở đây.
 */

/** Slug của trung tâm bán lẻ của Moov: tên ngắn của khoá chỉ có ở trung tâm này. */
export const COURSE_CENTER_SLUG = 'future-education-group';

export type CourseKey = { key: string; /** Id khoá ở trung tâm (prod). */ courseId: string; /** Hành tinh minh hoạ ở `/site/<planet>.webp`. */ planet: string };

/** Thứ tự theo Track của bản mô tả khoá (Track 1 ScratchJr, 2 Scratch 3.0, 3 App Inventor). Không giữ tên khoá: tên luôn đọc từ dữ liệu khoá. */
export const COURSES: readonly CourseKey[] = [
  { key: 'scratch-jr', courseId: '1fdd60f2-1d1b-4ba9-b66e-f030eafaceb9', planet: 'planet-sky' },
  { key: 'scratch-3', courseId: '1a39ac7e-b31d-466b-a027-c25d0c88791d', planet: 'planet-robot' },
  { key: 'app-inventor', courseId: '8db60e79-5408-453f-ac56-d7252e01d3f0', planet: 'planet-space' },
];

export const courseByKeyOrId = (value: string) => COURSES.find((course) => course.key === value || course.courseId === value) ?? null;

/**
 * Trang mua của trung tâm, chọn sẵn đúng gói phụ huynh vừa thấy giá: `product` nếu biết gói, không thì gói rẻ nhất có `course` (`BuyScreen`). Không có
 * hai cái đó thì trang mua chọn gói đầu danh sách, thường là Combo. Cookie nước của trang Moov không sang host của trung tâm nên nước đi theo link.
 */
export function buyHref(appBase: string, { course, product, country }: { course: string; product?: string; country?: string }): string {
  return `${appBase}/buy?${new URLSearchParams({ course, ...(product ? { product } : {}), ...(country ? { country } : {}) })}`;
}

/** Địa chỉ trang khoá: ba khoá Future Education có tên ngắn, khoá khác dùng id. */
export function courseHref(centerSlug: string, courseId: string, urlCountry = ''): string {
  const key = centerSlug === COURSE_CENTER_SLUG ? courseByKeyOrId(courseId)?.key : undefined;
  const path = `/parents/${centerSlug}/courses/${key ?? courseId}`;
  // Nước trên link chia sẻ không được nhớ ở cookie, nên phải đi theo link.
  return urlCountry ? `${path}?country=${urlCountry}` : path;
}
