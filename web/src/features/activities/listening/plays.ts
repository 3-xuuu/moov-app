import { ApiError, api } from '@/shared/api/http';
import type { PlaysState } from './api';

/**
 * Lượt nghe của một bài. Chỉ tính khi nghe HẾT (`finish`); `start` báo một lượt đang mở (đề thi: máy chủ tính lượt đó nếu em tải lại trang để nghe thêm).
 * `used` là số lượt đã tính lúc player dựng. Cả hai hàm trả số của máy chủ, null nếu không có máy chủ đếm hay chưa gửi được.
 */
export type ListeningPlays = {
  used: number;
  start: (playId: string) => Promise<PlaysState | null>;
  finish: (playId: string) => Promise<PlaysState | null>;
  /** Đang trong đề thi: nhắc đồng hồ vẫn chạy khi đang nghe. */
  exam?: true;
};

// Bài học thường đếm trên máy bé, chỉ trong bộ nhớ: tải lại trang là nghe lại được (chủ dự án chốt).
const lessonUsed = new Map<string, number>();

export function lessonPlays(activityId: string): ListeningPlays {
  return {
    used: lessonUsed.get(activityId) ?? 0,
    start: async () => null,
    finish: async () => {
      lessonUsed.set(activityId, (lessonUsed.get(activityId) ?? 0) + 1);
      return null;
    },
  };
}

/** Em đã nộp bài: lần làm lại đếm từ đầu (lời băng đã xem rồi, giữ số cũ không để làm gì). */
export function resetLessonPlays(activityId: string): void {
  lessonUsed.delete(activityId);
}

/** Lần gửi lại cách nhau bao lâu (ms) khi mạng lỗi lúc báo đã nghe hết; cùng `playId` thì máy chủ không đếm thêm. */
const RETRY_AFTER = [2000, 5000, 15_000, 30_000];

/** Đề thi: máy chủ đếm. `onUsed` giữ số mới nhất ở màn đề, để player dựng lại không quay về số cũ. */
export function examPlays(attemptId: string, activityId: string, used: number, onUsed: (used: number) => void): ListeningPlays {
  const path = `/api/student/exams/${attemptId}/plays/${activityId}`;
  const send = async (body: { playId: string; started?: true }) => {
    const state = await api.post<PlaysState>(path, body);
    onUsed(state.used);
    return state;
  };
  return {
    used,
    exam: true,
    // Không gửi được lúc bắt đầu thì vẫn cho nghe: lỗi mạng không làm mất lượt.
    start: (playId) => send({ playId, started: true }).catch(() => null),
    finish: async (playId) => {
      onUsed(used + 1);
      for (let attempt = 0; ; attempt++) {
        try {
          return await send({ playId });
        } catch (error) {
          const temporary = error instanceof ApiError && (error.code === 'NETWORK' || error.status >= 500);
          if (!temporary || attempt >= RETRY_AFTER.length) return null;
          await new Promise((resolve) => setTimeout(resolve, RETRY_AFTER[attempt]));
        }
      }
    },
  };
}
