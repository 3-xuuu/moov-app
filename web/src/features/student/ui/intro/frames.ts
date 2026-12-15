import { isRecord, parseMood, type Mood } from '@/features/activities/types';
import { introHash } from '@/features/activities/story/scenes';

/** Một khung của truyện mở đầu khoá học (`CourseState.intro` của api, Nhóm 13). Các trường đọc to như khối SAY. */
export type IntroFrame = { say: string; mood: Mood; imageUrl?: string; speak?: boolean; lang?: string; audioUrl?: string; autoplay?: boolean };

/**
 * Đọc `intro` của sườn khoá. Schema OpenAPI chưa có trường này (api mới, chưa chạy `gen:api`), nên đọc bằng type guard như `features/activities/types.ts`: sai hình dạng thì coi như
 * khoá không có truyện mở đầu (null), không làm vỡ bản đồ. Rỗng cũng là null.
 */
export function introOf(course: unknown): IntroFrame[] | null {
  if (!isRecord(course) || !Array.isArray(course.intro)) return null;
  const frames: IntroFrame[] = [];
  for (const entry of course.intro) {
    if (!isRecord(entry) || typeof entry.say !== 'string' || entry.say.trim() === '') return null;
    const frame: IntroFrame = { say: entry.say, mood: parseMood(entry.mood) };
    if (typeof entry.imageUrl === 'string') frame.imageUrl = entry.imageUrl;
    if (entry.speak === true) frame.speak = true;
    if (typeof entry.lang === 'string') frame.lang = entry.lang;
    if (typeof entry.audioUrl === 'string') frame.audioUrl = entry.audioUrl;
    if (entry.autoplay === true) frame.autoplay = true;
    frames.push(frame);
  }
  return frames.length > 0 ? frames : null;
}

/** Khung chung theo thế giới (i18n `student.intro.world.<slug>`, ba câu): chỉ cho nút "Xem lại truyện" khi khoá chưa có truyện riêng. Chỉ có `speechSynthesis` của máy để đọc (không có audio dựng sẵn). */
export function worldFrames(t: (key: string) => string, slug: string, lang: string): IntroFrame[] {
  const moods: Mood[] = ['WAVE', 'CURIOUS', 'EXCITED'];
  return moods.map((mood, i) => ({ say: t(`${slug}.${i + 1}`), mood, speak: true, lang }));
}

/** Khoá localStorage nhớ em đã xem truyện mở đầu: theo em, khoá và nội dung truyện (đổi chữ thì xem lại một lần). */
export function introSeenKey(studentId: string, courseId: string, frames: readonly IntroFrame[]): string {
  return `moov:intro:${studentId}:${courseId}:${introHash(frames.map((frame) => frame.say))}`;
}

// Bộ nhớ phiên mức module: trình duyệt chặn localStorage (chế độ riêng tư, chính sách trường) thì vẫn không hiện lại truyện mỗi lần mở bản đồ trong cùng phiên.
const seenInSession = new Set<string>();

export function readIntroSeen(key: string): boolean {
  if (seenInSession.has(key)) return true;
  try {
    return window.localStorage.getItem(key) === '1';
  } catch {
    return false; // trình duyệt chặn lưu trữ và phiên này chưa xem: coi như chưa xem
  }
}

export function writeIntroSeen(key: string): void {
  seenInSession.add(key);
  try {
    window.localStorage.setItem(key, '1');
  } catch {
    // không lưu được thì thôi: đã nhớ trong phiên (`seenInSession`)
  }
}
