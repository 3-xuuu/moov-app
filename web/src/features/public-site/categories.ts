/** Sáu phân hệ của trang tìm khoá (spec mục 4), khớp api `CourseSubjects.CATEGORIES`: đổi một bên thì đổi cả hai. */
export const CATEGORIES = ['languages', 'stem', 'coding', 'business', 'skills', 'sports'] as const;

export type Category = (typeof CATEGORIES)[number];

export function isCategory(value: string): value is Category {
  return (CATEGORIES as readonly string[]).includes(value);
}

/** Hành tinh trang trí ô phân hệ (`public/site/planet-*.webp`). */
export const CATEGORY_PLANET: Record<Category, string> = {
  languages: 'planet-sky',
  stem: 'planet-space',
  coding: 'planet-robot',
  business: 'planet-desert',
  skills: 'planet-castle',
  sports: 'planet-jungle',
};
