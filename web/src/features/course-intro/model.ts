import type { LandingIntro } from '@/shared/api/server';
import { currentLesson, flattenLessons, lessonDone, type CourseState } from '@/features/student/ui/map/model';
import type { CourseIntroData, IntroItem, IntroStage } from './types';

type Overview = NonNullable<CourseState['overview']>;

// Tên chặng đã dịch mang tiền tố theo tiếng của bản dịch (6 tiếng, cùng từ với `courseIntro.path.stage`); không bỏ thì màn hình đánh số chặng hai lần.
const STAGE_PREFIX = /^\s*(?:(?:Chặng|Stage|Étape|Etapa|Tahap)\s*\d+|第\s*[\d一二三四五六七八九十]+\s*阶段|阶段\s*\d+)\s*[:：·.-]\s*/i;

/** Mô tả khoá có nhiều đoạn (cấu trúc, điều kiện chứng chỉ…) mà các con số trong đó dễ lệch: hero chỉ lấy đoạn mở đầu, còn lại tính từ dữ liệu. */
const lead = (text: string | null | undefined) => text?.trim().split(/\n\s*\n/)[0]?.trim() || null;

export const stageName = (title: string | undefined) => (title ?? '').replace(STAGE_PREFIX, '').trim();

const items = (list: { title?: string; body?: string }[] | undefined): IntroItem[] => (list ?? []).map((item) => ({ title: item.title ?? '', body: item.body ?? '' })).filter((item) => item.title);

function common(overview: Overview | undefined) {
  return {
    badges: items(overview?.badges),
    skills: items(overview?.skills),
    certificate: items(overview?.certificate),
    parentTools: items(overview?.parentTools),
    projects: overview?.stats?.projects ?? [],
  };
}

const copyOf = (overview: Overview | undefined, id: string | undefined) => overview?.stages?.find((stage) => stage.moduleId === id);

/** Trang trong app: chặng, bài và tiến độ của học sinh. */
export function introFromCourse(course: CourseState): CourseIntroData {
  const stages: IntroStage[] = (course.modules ?? []).map((module, index) => ({
    id: module.id ?? String(index),
    title: stageName(module.title),
    theme: copyOf(course.overview, module.id)?.theme ?? null,
    outcome: copyOf(course.overview, module.id)?.outcome ?? null,
    lessons: (module.lessons ?? []).map((lesson, lessonIndex) => ({ id: lesson.id ?? `${index}-${lessonIndex}`, title: lesson.title ?? '', done: lessonDone(lesson) })),
  }));
  return {
    title: course.title ?? '',
    description: lead(course.description),
    ageMin: course.ageMin ?? null,
    ageMax: course.ageMax ?? null,
    ...common(course.overview),
    stages,
    lessonsTotal: course.overview?.stats?.lessonsTotal ?? stages.reduce((sum, stage) => sum + stage.lessons.length, 0),
    hasCertificate: flattenLessons(course).some(({ lesson }) => lesson.examRole === 'CERT'),
    languages: course.languages ?? [],
    language: course.language ?? null,
  };
}

/** Trang công khai: cùng cấu trúc, không có tiến độ. */
export function introFromLanding(landing: { title: string; description?: string | null; ageMin?: number | null; ageMax?: number | null; intro?: LandingIntro | null }): CourseIntroData | null {
  const { intro } = landing;
  if (!intro) return null;
  const copies = new Map((intro.overview.stages ?? []).map((stage) => [stage.moduleId, stage]));
  const stages: IntroStage[] = intro.stages.map((stage) => ({
    id: stage.id,
    title: stageName(stage.title),
    theme: copies.get(stage.id)?.theme ?? null,
    outcome: copies.get(stage.id)?.outcome ?? null,
    lessons: stage.lessons.map((lesson) => ({ id: lesson.id, title: lesson.title })),
  }));
  return {
    title: landing.title,
    description: lead(landing.description),
    ageMin: landing.ageMin ?? null,
    ageMax: landing.ageMax ?? null,
    ...common(intro.overview),
    stages,
    lessonsTotal: intro.overview.stats?.lessonsTotal ?? stages.reduce((sum, stage) => sum + stage.lessons.length, 0),
    hasCertificate: intro.stages.some((stage) => stage.lessons.some((lesson) => lesson.examRole === 'CERT')),
    languages: intro.languages,
    language: intro.language ?? null,
  };
}

/** Chặng đang học (chứa bài kế tiếp) để mở sẵn trong lộ trình; học hết hoặc chưa có bài thì chặng đầu. */
export function currentStageIndex(course: CourseState): number {
  return currentLesson(flattenLessons(course))?.moduleIndex ?? 0;
}
