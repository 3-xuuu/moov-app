'use client';

import { clearProjectData } from '@/features/workshop/tinyDb';
import { useSyncExternalStore } from 'react';
import { ApiError, api } from '@/shared/api/http';
import { clearAll, deleteAttempt, listAttempts, putAttempt, host, type PendingAttempt } from './store';

/**
 * Hàng đợi nộp bài ngoại tuyến (U17). `queueAttempt` giữ một lần nộp trên máy; `flushAttempts` gửi lại các lần đang giữ (mỗi lần mở app, khi có mạng trở lại, và ngay sau khi
 * giữ) với CÙNG `clientAttemptId`: api chấm đúng một lần và trả `replay` cho lần gửi lặp. Số lần đang chờ là một giá trị dùng chung (banner "đã lưu, sẽ gửi khi có mạng").
 */
let pending = 0;
const listeners = new Set<() => void>();
const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};
const setPending = (n: number) => {
  if (n === pending) return;
  pending = n;
  listeners.forEach((listener) => listener());
};

/** Số lần nộp đang chờ gửi. */
export const usePendingAttempts = (): number => useSyncExternalStore(subscribe, () => pending, () => 0);

export async function refreshPending(studentId: string): Promise<void> {
  setPending((await listAttempts(studentId)).length);
}

export async function queueAttempt(studentId: string, attempt: Omit<PendingAttempt, 'studentId' | 'host' | 'createdAt'>): Promise<boolean> {
  const stored = await putAttempt({ ...attempt, studentId, host: host(), createdAt: Date.now() });
  if (stored) {
    await refreshPending(studentId);
    // Máy báo còn mạng mà lần nộp vẫn lỗi (api chập chờn, wifi yếu) thì không có sự kiện `online` nào: thử gửi lại ngay và hẹn thử tiếp.
    if (navigator.onLine) void flushAttempts(studentId);
  }
  return stored;
}

const sentListeners = new Set<() => void>();
/** Gọi `listener` mỗi khi có lần nộp được api nhận (để tải lại XP, nhiệm vụ, huy hiệu). Trả hàm huỷ. */
export function onAttemptsSent(listener: () => void): () => void {
  sentListeners.add(listener);
  return () => sentListeners.delete(listener);
}

/** Đăng xuất: xoá hết dữ liệu ngoại tuyến và số chờ (banner không được hiện số của em trước), huỷ hẹn gửi lại. */
export async function clearOffline(): Promise<void> {
  retryTimers.forEach((timer) => window.clearTimeout(timer));
  retryTimers.clear();
  retryDelay.clear();
  await clearAll();
  clearProjectData();
  setPending(0);
}

/**
 * Trước khi đăng xuất: gửi nốt hàng đợi; còn lần nộp chưa gửi được (mất mạng, api lỗi) thì hỏi em, vì đăng xuất xoá chúng.
 * @returns true nếu được đăng xuất
 */
export async function confirmSignOut(studentId: string | undefined, message: (count: number) => string): Promise<boolean> {
  if (!studentId) return true;
  if (navigator.onLine) await flushAttempts(studentId).catch(() => 0);
  const left = (await listAttempts(studentId)).length;
  return left === 0 || window.confirm(message(left));
}

const retryTimers = new Map<string, number>();
const retryDelay = new Map<string, number>();
const RETRY_FIRST_MS = 5_000;
const RETRY_MAX_MS = 5 * 60_000;

/** Còn lần nộp chưa gửi được mà máy báo online: thử lại sau 5 giây, rồi giãn dần (gấp đôi) tới 5 phút. */
function scheduleRetry(studentId: string) {
  if (retryTimers.has(studentId) || !navigator.onLine) return;
  const delay = retryDelay.get(studentId) ?? RETRY_FIRST_MS;
  retryDelay.set(studentId, Math.min(RETRY_MAX_MS, delay * 2));
  retryTimers.set(studentId, window.setTimeout(() => {
    retryTimers.delete(studentId);
    void flushAttempts(studentId);
  }, delay));
}

/** Lỗi không bao giờ thành công khi gửi lại (câu trả lời sai định dạng, bài tập đã bị xoá, khoá không còn): bỏ lần nộp thay vì thử mãi. */
const UNRECOVERABLE = new Set(['ANSWER_INVALID', 'INVALID_REQUEST', 'ENROLLMENT_EXPIRED', 'ACTIVITY_NOT_FOUND', 'COURSE_NOT_FOUND', 'ATTEMPT_ID_REUSED', 'LESSON_NOT_FOUND']);

// Theo từng học sinh: máy dùng chung, em B không được nhận kết quả (hay số chờ) của lần gửi đang chạy của em A.
const flushing = new Map<string, Promise<number>>();

/**
 * Gửi lần lượt các lần nộp đang giữ. Dừng ở lỗi tạm thời (mất mạng, 401, 429, 5xx, máy khác đang học) để lần sau gửi tiếp theo đúng thứ tự.
 * @returns số lần đã gửi xong (api đã nhận)
 */
export function flushAttempts(studentId: string): Promise<number> {
  const running = flushing.get(studentId);
  if (running) return running;
  const job = (async () => {
    let sent = 0;
    try {
      for (const attempt of await listAttempts(studentId)) {
        try {
          await api.post(`/api/student/courses/${attempt.courseId}/activities/${attempt.activityId}/attempts`, { clientAttemptId: attempt.clientAttemptId, answer: attempt.answer, language: attempt.language });
          await deleteAttempt(attempt.clientAttemptId);
          sent++;
        } catch (error) {
          if (error instanceof ApiError && UNRECOVERABLE.has(error.code)) {
            await deleteAttempt(attempt.clientAttemptId);
            continue;
          }
          break;
        }
      }
    } finally {
      flushing.delete(studentId);
      await refreshPending(studentId);
    }
    if (sent > 0) {
      retryDelay.delete(studentId);
      sentListeners.forEach((listener) => listener());
    }
    if ((await listAttempts(studentId)).length > 0) scheduleRetry(studentId);
    return sent;
  })();
  flushing.set(studentId, job);
  return job;
}
