import { findWorld, type WorldSlug } from '@/shared/worlds';

/** Hình nền em chọn khi làm bài: theo thế giới của khoá (mặc định), nền trơn, hay một trong 8 cảnh. */
export type SceneChoice = 'course' | 'plain' | WorldSlug;

/** Chữ đọc từ máy là dữ liệu không tin cậy: chưa chọn hoặc giá trị lạ (thế giới đã bỏ, ai đó sửa tay) là null. */
export function parseScene(raw: string | null | undefined): SceneChoice | null {
  if (raw === 'plain' || raw === 'course') return raw;
  return (raw ? findWorld(raw)?.slug : undefined) ?? null;
}

/** Cảnh sẽ vẽ, null là nền trơn. Em chưa chọn gì thì theo khoá, trừ khi máy bật tiết kiệm dữ liệu; em đã tự chọn (kể cả "Theo khoá học") thì luôn nghe em. */
export function sceneToShow(choice: SceneChoice | null, world: WorldSlug | null, saveData: boolean): WorldSlug | null {
  if (choice === 'plain') return null;
  if (choice === null) return saveData ? null : world;
  return choice === 'course' ? world : choice;
}

const keyOf = (studentId: string) => `moov:scene:${studentId}`;
// Chỉ dùng khi KHÔNG ghi được localStorage (chế độ riêng tư, chính sách trường): lựa chọn vẫn giữ khi sang bài khác. Ghi được thì localStorage là nguồn duy nhất, để tab khác đổi là thấy.
const session = new Map<string, SceneChoice>();
const listeners = new Set<() => void>();

export function readScene(studentId: string | undefined): SceneChoice | null {
  if (!studentId) return null;
  const held = session.get(studentId);
  if (held) return held;
  try {
    return parseScene(window.localStorage.getItem(keyOf(studentId)));
  } catch {
    return null;
  }
}

export function writeScene(studentId: string, choice: SceneChoice): void {
  try {
    window.localStorage.setItem(keyOf(studentId), choice);
    session.delete(studentId);
  } catch {
    session.set(studentId, choice);
  }
  listeners.forEach((notify) => notify());
}

export function subscribeScene(notify: () => void): () => void {
  listeners.add(notify);
  // Em đổi nền ở tab khác thì tab này đổi theo.
  const onStorage = (event: StorageEvent) => {
    if (event.key === null || event.key.startsWith('moov:scene:')) notify();
  };
  window.addEventListener('storage', onStorage);
  return () => {
    listeners.delete(notify);
    window.removeEventListener('storage', onStorage);
  };
}
