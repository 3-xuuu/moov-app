/**
 * Kho ngoại tuyến của app học sinh (U17): IndexedDB `moov-offline`, không thư viện. Hai kho:
 *   - `pending-attempts`: lần nộp bài chưa gửi được (mất mạng), khoá theo `clientAttemptId`. Gửi lại với CÙNG id, api trả `replay` cho lần gửi lặp nên không bao giờ tính hai lần.
 *   - `lessons`: phần chữ của bài học đang mở và bài kế tiếp, để mở lại khi mất mạng; và bài viết đang viết dở (khoá bắt đầu bằng `writing|`).
 * Mỗi dòng gắn với học sinh (`studentId`) và trung tâm (host): máy dùng chung trong nhà không để em sau thấy hay gửi nhầm dữ liệu của em trước. Xoá hết khi đăng xuất và khi một học
 * sinh khác mở app (`clearOtherStudents`). IndexedDB bị chặn (trình duyệt riêng tư, quota) thì mọi hàm trả rỗng/không làm gì: app chạy như trước, chỉ không giữ được ngoại tuyến.
 */
const DB_NAME = 'moov-offline';
const VERSION = 1;
const ATTEMPTS = 'pending-attempts';
const LESSONS = 'lessons';

export type PendingAttempt = {
  clientAttemptId: string;
  studentId: string;
  host: string;
  courseId: string;
  activityId: string;
  answer: unknown;
  /** Ngôn ngữ chữ của bài lúc em làm (khoá nhiều ngôn ngữ): gửi lại cùng lần nộp để chấm đúng bản đã phát. */
  language?: string;
  createdAt: number;
};

export type HeldLesson = { key: string; studentId: string; host: string; lesson: unknown; savedAt: number };

let opening: Promise<IDBDatabase | null> | null = null;

function open(): Promise<IDBDatabase | null> {
  if (typeof indexedDB === 'undefined') return Promise.resolve(null);
  opening ??= new Promise((resolve) => {
    try {
      const request = indexedDB.open(DB_NAME, VERSION);
      request.onupgradeneeded = () => {
        const db = request.result;
        if (!db.objectStoreNames.contains(ATTEMPTS)) db.createObjectStore(ATTEMPTS, { keyPath: 'clientAttemptId' });
        if (!db.objectStoreNames.contains(LESSONS)) db.createObjectStore(LESSONS, { keyPath: 'key' });
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => resolve(null);
      request.onblocked = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
  return opening;
}

/** Chạy một giao dịch; lỗi (quota, bị chặn) thành `fallback`, không bao giờ ném. */
async function run<T>(store: string, mode: IDBTransactionMode, work: (store: IDBObjectStore) => IDBRequest | void, fallback: T): Promise<T> {
  const db = await open();
  if (!db) return fallback;
  return new Promise<T>((resolve) => {
    try {
      const tx = db.transaction(store, mode);
      const request = work(tx.objectStore(store));
      tx.oncomplete = () => resolve(request ? (request.result as T) : fallback);
      tx.onerror = () => resolve(fallback);
      tx.onabort = () => resolve(fallback);
    } catch {
      resolve(fallback);
    }
  });
}

export const host = (): string => window.location.host;

export async function putAttempt(attempt: PendingAttempt): Promise<boolean> {
  // `run` trả `fallback` (false) khi giao dịch lỗi hoặc bị chặn; thành công trả khoá vừa ghi.
  const key = await run<IDBValidKey | undefined>(ATTEMPTS, 'readwrite', (store) => store.put(attempt), undefined);
  return key !== undefined;
}

export function deleteAttempt(clientAttemptId: string): Promise<void> {
  return run<undefined>(ATTEMPTS, 'readwrite', (store) => {
    store.delete(clientAttemptId);
  }, undefined);
}

/** Các lần nộp chưa gửi của học sinh này ở trung tâm này, cũ nhất trước. */
export async function listAttempts(studentId: string): Promise<PendingAttempt[]> {
  const all = await run<PendingAttempt[]>(ATTEMPTS, 'readonly', (store) => store.getAll(), []);
  return all.filter((attempt) => attempt.studentId === studentId && attempt.host === host()).sort((a, b) => a.createdAt - b.createdAt);
}

export async function countAttempts(studentId: string): Promise<number> {
  return (await listAttempts(studentId)).length;
}

const lessonKey = (studentId: string, courseId: string, lessonId: string) => `${studentId}|${host()}|${courseId}|${lessonId}`;

export function putLesson(studentId: string, courseId: string, lessonId: string, lesson: unknown): Promise<void> {
  const row: HeldLesson = { key: lessonKey(studentId, courseId, lessonId), studentId, host: host(), lesson, savedAt: Date.now() };
  return run<undefined>(LESSONS, 'readwrite', (store) => {
    store.put(row);
  }, undefined);
}

export async function getLesson(studentId: string, courseId: string, lessonId: string): Promise<unknown | null> {
  const row = await run<HeldLesson | undefined>(LESSONS, 'readonly', (store) => store.get(lessonKey(studentId, courseId, lessonId)), undefined);
  return row ? row.lesson : null;
}

const writingKey = (studentId: string, courseId: string, activityId: string) => `writing|${studentId}|${host()}|${courseId}|${activityId}`;

/** Giữ bài viết đang viết dở của một bài tập. @returns false khi máy không giữ được (IndexedDB bị chặn, hết chỗ): màn hình phải nói thật, đừng ghi "đã lưu". */
export async function putWriting(studentId: string, courseId: string, activityId: string, text: string): Promise<boolean> {
  const row: HeldLesson = { key: writingKey(studentId, courseId, activityId), studentId, host: host(), lesson: { text }, savedAt: Date.now() };
  const key = await run<IDBValidKey | undefined>(LESSONS, 'readwrite', (store) => store.put(row), undefined);
  return key !== undefined;
}

export async function getWriting(studentId: string, courseId: string, activityId: string): Promise<string | null> {
  const row = await run<HeldLesson | undefined>(LESSONS, 'readonly', (store) => store.get(writingKey(studentId, courseId, activityId)), undefined);
  const text = (row?.lesson as { text?: unknown } | undefined)?.text;
  return typeof text === 'string' && text.trim() ? text : null;
}

export function deleteWriting(studentId: string, courseId: string, activityId: string): Promise<void> {
  return run<undefined>(LESSONS, 'readwrite', (store) => {
    store.delete(writingKey(studentId, courseId, activityId));
  }, undefined);
}

const SESSION_KEY = () => `session|${host()}`;

/** Nhớ học sinh đang dùng máy này ở trung tâm này: mở lại app khi mất mạng thì chưa hỏi được api "em là ai", cần id này để tìm bài và hàng đợi đã giữ. */
export function rememberStudent(studentId: string): Promise<void> {
  const row: HeldLesson = { key: SESSION_KEY(), studentId, host: host(), lesson: null, savedAt: Date.now() };
  return run<undefined>(LESSONS, 'readwrite', (store) => {
    store.put(row);
  }, undefined);
}

export async function lastStudent(): Promise<string | null> {
  const row = await run<HeldLesson | undefined>(LESSONS, 'readonly', (store) => store.get(SESSION_KEY()), undefined);
  return row ? row.studentId : null;
}

/** Xoá mọi thứ (đăng xuất). */
export async function clearAll(): Promise<void> {
  await run<undefined>(ATTEMPTS, 'readwrite', (store) => {
    store.clear();
  }, undefined);
  await run<undefined>(LESSONS, 'readwrite', (store) => {
    store.clear();
  }, undefined);
}

/** Xoá dữ liệu của mọi học sinh KHÁC `studentId` (một em khác mở app trên máy này). */
export async function clearOtherStudents(studentId: string): Promise<void> {
  const attempts = await run<PendingAttempt[]>(ATTEMPTS, 'readonly', (store) => store.getAll(), []);
  for (const attempt of attempts.filter((item) => item.studentId !== studentId)) await deleteAttempt(attempt.clientAttemptId);
  const lessons = await run<HeldLesson[]>(LESSONS, 'readonly', (store) => store.getAll(), []);
  for (const row of lessons.filter((item) => item.studentId !== studentId)) {
    await run<undefined>(LESSONS, 'readwrite', (store) => {
      store.delete(row.key);
    }, undefined);
  }
}
