/**
 * Bản nháp trên máy (S4): khi lưu lên máy chủ lỗi (mất mạng, hết phiên), dự án .sb3 vừa đóng gói được giữ lại ở IndexedDB để em không mất bài;
 * lần mở sau (hay lần lưu kế tiếp) nạp lại từ đó. Chỉ giữ MỘT bản mỗi (học sinh, bài), kèm `version` của máy chủ lúc đó: version đã đổi (máy khác lưu) thì bỏ, tránh ghi đè bài mới hơn.
 * Khoá theo HỌC SINH: máy dùng chung (iPad của lớp) thì bài nháp của em này không bao giờ nạp vào dự án của em kia.
 * Trình duyệt không có IndexedDB (chế độ riêng tư của vài trình duyệt) thì mọi hàm trả giá trị "không có", không ném lỗi.
 */

const DB = 'moov-stage-drafts';
const STORE = 'drafts';

type Draft = { version: number; data: ArrayBuffer };

function open(): Promise<IDBDatabase | null> {
  return new Promise((resolve) => {
    try {
      const request = indexedDB.open(DB, 1);
      request.onupgradeneeded = () => request.result.createObjectStore(STORE);
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => resolve(null);
      request.onblocked = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

/**
 * `null` khi không dùng được IndexedDB hay lệnh lỗi. Ghi chỉ coi là xong khi giao dịch ĐÃ commit (`oncomplete`): `request.onsuccess` tới trước commit,
 * nên hết dung lượng (`QuotaExceededError`) sẽ báo "đã giữ bản nháp" khi chưa có gì được lưu.
 */
function run<T>(mode: IDBTransactionMode, fn: (store: IDBObjectStore) => IDBRequest<T>): Promise<T | null> {
  return open().then(
    (db) =>
      new Promise<T | null>((resolve) => {
        if (!db) return resolve(null);
        try {
          const tx = db.transaction(STORE, mode);
          const request = fn(tx.objectStore(STORE));
          const finish = (value: T | null) => {
            db.close();
            resolve(value);
          };
          tx.oncomplete = () => finish(request.result);
          tx.onabort = () => finish(null);
          tx.onerror = () => finish(null);
        } catch {
          db.close();
          resolve(null);
        }
      }),
  );
}

const key = (studentId: string, courseId: string, activityId: string) => `${studentId}:${courseId}:${activityId}`;

/** @return true nếu đã giữ được bản nháp. */
export async function storeDraft(studentId: string, courseId: string, activityId: string, version: number, data: ArrayBuffer): Promise<boolean> {
  const value: Draft = { version, data };
  const stored = await run('readwrite', (store) => store.put(value, key(studentId, courseId, activityId)));
  return stored !== null;
}

export async function loadDraft(studentId: string, courseId: string, activityId: string): Promise<Draft | null> {
  const value = await run<unknown>('readonly', (store) => store.get(key(studentId, courseId, activityId)));
  if (typeof value !== 'object' || value === null) return null;
  const draft = value as Partial<Draft>;
  return typeof draft.version === 'number' && draft.data instanceof ArrayBuffer ? { version: draft.version, data: draft.data } : null;
}

export async function removeDraft(studentId: string, courseId: string, activityId: string): Promise<void> {
  await run('readwrite', (store) => store.delete(key(studentId, courseId, activityId)));
}
