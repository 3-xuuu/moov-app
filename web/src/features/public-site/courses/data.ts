/**
 * Tên ngắn của 3 khoá Future Education trên URL trang phụ huynh (`/parents/future-education-group/courses/<khoá>`). Chỉ là bảng tra key → id khoá:
 * mọi nội dung (chặng, bài, số liệu, kỹ năng, chứng chỉ, tính năng phụ huynh) đọc từ dữ liệu khoá qua `CourseIntro`, không viết tay ở đây.
 */

/** Slug của trung tâm bán lẻ của Moov: tên ngắn của khoá chỉ có ở trung tâm này. */
export const COURSE_CENTER_SLUG = 'future-education-group';

export type CourseKey = { key: string; /** Id khoá ở trung tâm (prod). */ courseId: string; name: string; /** Hành tinh minh hoạ ở `/site/<planet>.webp`. */ planet: string };

/** Thứ tự theo Track của bản mô tả khoá (Track 1 ScratchJr, 2 Scratch 3.0, 3 App Inventor). `name` phải khớp tên khoá trong dữ liệu (V141): đổi tên ở Studio thì sửa cả ở đây. */
export const COURSES: readonly CourseKey[] = [
  { key: 'scratch-jr', courseId: '1fdd60f2-1d1b-4ba9-b66e-f030eafaceb9', name: 'Moov Little Coders: Story & Motion', planet: 'planet-sky' },
  { key: 'scratch-3', courseId: '1a39ac7e-b31d-466b-a027-c25d0c88791d', name: 'Moov Global Game & Animation Creator', planet: 'planet-robot' },
  { key: 'app-inventor', courseId: '8db60e79-5408-453f-ac56-d7252e01d3f0', name: 'Moov Global Mobile App Builder', planet: 'planet-space' },
];

export const courseByKeyOrId = (value: string) => COURSES.find((course) => course.key === value || course.courseId === value) ?? null;
