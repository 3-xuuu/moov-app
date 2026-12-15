// Độ tuổi, số tuần và lời mở đầu của khoá (Nhóm 13). Hàm thuần, KHÔNG import gì ngoài kiểu: Playwright kiểm không cần trình duyệt. Cùng luật với `CourseTreeService.updateCourse`
// (độ tuổi 3 đến 18 đủ cặp và nhỏ không lớn hơn lớn, số tuần 1 đến 104, lời mở đầu 1 đến 4 khung, mỗi lời 1 đến 160 ký tự); api vẫn kiểm lại.
import type { Mood } from '@/features/activities/types';

export const AGE_LOW = 3;
export const AGE_HIGH = 18;
export const WEEKS_MAX = 104;
export const INTRO_MAX = 4;
export const INTRO_SAY_MAX = 160;

/** Một khung lời mở đầu khi soạn: `_k` là khoá React cục bộ (không gửi lên), `imageMediaId` trống là không có ảnh. */
export type IntroDraft = { _k: string; say: string; imageMediaId: string; mood: Mood };

/** Bản nháp của các trường hành trình: số giữ dạng chuỗi lúc gõ (trống là không đặt). */
export type JourneyDraft = { ageMin: string; ageMax: string; weeks: string; intro: IntroDraft[] };

/** Phần các trường này trong cây khoá của api (`CourseTree`); thiếu hay null là chưa đặt. */
export type JourneyBase = {
  ageMin?: number | null;
  ageMax?: number | null;
  durationWeeks?: number | null;
  intro?: { say?: string | null; imageMediaId?: string | null; mood?: string | null }[] | null;
};

/** Dựng bản nháp từ cây khoá; `newKey` sinh khoá React cho từng khung. */
export function journeyFromTree(base: JourneyBase, newKey: () => string): JourneyDraft {
  return {
    ageMin: base.ageMin == null ? '' : String(base.ageMin),
    ageMax: base.ageMax == null ? '' : String(base.ageMax),
    weeks: base.durationWeeks == null ? '' : String(base.durationWeeks),
    intro: (base.intro ?? []).map((frame) => ({ _k: newKey(), say: frame.say ?? '', imageMediaId: frame.imageMediaId ?? '', mood: moodOf(frame.mood) })),
  };
}

const MOOD_NAMES: readonly Mood[] = ['HAPPY', 'EXCITED', 'CURIOUS', 'THINKING', 'PROUD', 'SURPRISED', 'WAVE'];
const moodOf = (value: string | null | undefined): Mood => MOOD_NAMES.find((mood) => mood === value) ?? 'HAPPY';

export type JourneyProblem =
  | { code: 'ageBoth' | 'ageRange' | 'ageOrder' | 'weeks' | 'introCount' }
  | { code: 'introSayEmpty' | 'introSayLong'; n: number };

const whole = (text: string): number | null => (/^\d{1,4}$/.test(text.trim()) ? Number(text.trim()) : null);

/** Lỗi nhập của các trường hành trình, hoặc null. Cả hai ô tuổi trống là "không đặt"; chỉ một ô là lỗi (api đòi đủ cặp). */
export function journeyProblem(draft: JourneyDraft): JourneyProblem | null {
  const lo = draft.ageMin.trim();
  const hi = draft.ageMax.trim();
  if ((lo === '') !== (hi === '')) return { code: 'ageBoth' };
  if (lo !== '') {
    const a = whole(lo);
    const b = whole(hi);
    if (a === null || b === null || a < AGE_LOW || a > AGE_HIGH || b < AGE_LOW || b > AGE_HIGH) return { code: 'ageRange' };
    if (a > b) return { code: 'ageOrder' };
  }
  if (draft.weeks.trim() !== '') {
    const weeks = whole(draft.weeks);
    if (weeks === null || weeks < 1 || weeks > WEEKS_MAX) return { code: 'weeks' };
  }
  if (draft.intro.length > INTRO_MAX) return { code: 'introCount' };
  for (const [index, frame] of draft.intro.entries()) {
    if (frame.say.trim() === '') return { code: 'introSayEmpty', n: index + 1 };
    if (frame.say.length > INTRO_SAY_MAX) return { code: 'introSayLong', n: index + 1 };
  }
  return null;
}

/** Các trường hành trình của thân `PATCH /api/admin/courses/{id}` (trường vắng là giữ nguyên). */
export type JourneyPatch = { ageMin?: number; ageMax?: number; clearAge?: true; durationWeeks?: number; clearDuration?: true; intro?: { say: string; imageMediaId?: string; mood: Mood }[] };

/**
 * Phần của thân PATCH khoá cho các trường hành trình, CHỈ những gì đã đổi so với `base` (api giữ nguyên trường vắng; không gửi gì khi không đổi để khoá cũ lưu như trước). Xoá độ tuổi hay số tuần là
 * `clearAge`, `clearDuration`; `intro: []` là bỏ lời mở đầu. Gọi sau khi `journeyProblem` trả null.
 */
export function journeyPatch(draft: JourneyDraft, base: JourneyBase): JourneyPatch {
  const patch: JourneyPatch = {};
  if (draft.ageMin.trim() === '') {
    if (base.ageMin != null || base.ageMax != null) patch.clearAge = true;
  } else {
    const ageMin = Number(draft.ageMin.trim());
    const ageMax = Number(draft.ageMax.trim());
    if (ageMin !== base.ageMin || ageMax !== base.ageMax) {
      patch.ageMin = ageMin;
      patch.ageMax = ageMax;
    }
  }
  if (draft.weeks.trim() === '') {
    if (base.durationWeeks != null) patch.clearDuration = true;
  } else if (Number(draft.weeks.trim()) !== base.durationWeeks) {
    patch.durationWeeks = Number(draft.weeks.trim());
  }
  const next = draft.intro.map((frame) => ({ say: frame.say.trim(), imageMediaId: frame.imageMediaId || undefined, mood: frame.mood }));
  const before = (base.intro ?? []).map((frame) => ({ say: (frame.say ?? '').trim(), imageMediaId: frame.imageMediaId || undefined, mood: moodOf(frame.mood) }));
  if (JSON.stringify(next) !== JSON.stringify(before)) patch.intro = next;
  return patch;
}

/**
 * Trường `intro` gửi lên khi lưu bản dịch (api: bỏ trường là giữ nguyên, `[]` là xoá bản dịch): đủ mọi khung thì gửi (đã cắt khoảng trắng); xoá trống hết mà bản đã lưu đang có chữ thì gửi `[]`;
 * còn lại (không có khung gốc, hay trống hết từ đầu) thì không gửi. Gọi sau khi `introTranslationProblem` trả null.
 */
export function introTranslationPayload(texts: readonly string[], saved: readonly (string | null | undefined)[] | null | undefined): string[] | undefined {
  if (texts.length === 0) return undefined;
  if (texts.every((text) => text.trim() !== '')) return texts.map((text) => text.trim());
  const hadText = (saved ?? []).some((text) => (text ?? '').trim() !== '');
  return texts.every((text) => text.trim() === '') && hadText ? [] : undefined;
}

/** Bản dịch lời mở đầu (tab bản dịch): hoặc dịch ĐỦ mọi khung hoặc để trống hết (api đòi đúng số khung của bản gốc, mỗi lời 1 đến 160 ký tự). Trả mã lỗi, hoặc null khi gửi được (`all` true) hay bỏ qua (`all` false). */
export function introTranslationProblem(texts: readonly string[]): { code: 'introPartial' | 'introLong'; n?: number } | null {
  const filled = texts.filter((text) => text.trim() !== '').length;
  if (filled !== 0 && filled !== texts.length) return { code: 'introPartial' };
  const long = texts.findIndex((text) => text.length > INTRO_SAY_MAX);
  return long >= 0 ? { code: 'introLong', n: long + 1 } : null;
}
