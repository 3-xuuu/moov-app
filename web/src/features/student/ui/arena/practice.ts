'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import { ARENA_KEY, QUESTS_KEY } from '../hub/keys';
import { useStudentMe } from '../useStudentMe';

/** Kiểu của đấu thực hành (api `PracticeDuels`); chưa có trong schema sinh tự động, khai tay đúng hình dạng api. Chạy `npm run gen:api` thì thay bằng `components['schemas']`. */
export type PracticeTask = { courseId: string; lessonId: string; activityId: string; title: string; type: 'BLOCK_STAGE' | 'BLOCK_JR' | 'APP_BUILDER' };
export type PracticePlayer = { nickname?: string; level: number; look?: { avatar?: string; outfit?: string; frame?: string }; percent: number };
export type PracticeDuel = {
  role: 'CREATOR' | 'OPPONENT';
  code: string;
  status: 'WAITING' | 'RUNNING' | 'DONE';
  task: PracticeTask;
  endsAt?: string;
  remainingSeconds: number;
  waitExpiresInSeconds: number;
  me: PracticePlayer;
  other?: PracticePlayer;
  result?: 'WIN' | 'LOSE' | 'DRAW';
  energy: number;
};
type PracticeState = { duel?: PracticeDuel | null };

const TASKS_KEY = [...ARENA_KEY, 'practice', 'tasks'] as const;
const DUEL_KEY = [...ARENA_KEY, 'practice', 'duel'] as const;

/** Các bài dự án em có thể chọn để đấu (khoá còn hạn). */
export function usePracticeTasks(enabled: boolean) {
  const me = useStudentMe();
  return useQuery({ queryKey: TASKS_KEY, queryFn: () => api.get<{ tasks: PracticeTask[] }>('/api/student/arena/practice/tasks'), enabled: !!me.data && enabled, staleTime: 30_000 });
}

/** Trận hiện tại: hỏi mỗi giây khi còn chờ bạn hay đang chạy (api chốt trận ở lời gọi này khi hết giờ hay có người đạt đủ). */
export function usePracticeDuel() {
  const me = useStudentMe();
  return useQuery({
    queryKey: DUEL_KEY,
    queryFn: () => api.get<PracticeState>('/api/student/arena/practice/duel'),
    enabled: !!me.data,
    refetchInterval: (query) => {
      const status = query.state.data?.duel?.status;
      return status === 'WAITING' || status === 'RUNNING' ? 1000 : false;
    },
    gcTime: 0,
    retry: false,
  });
}

/** Tạo, vào, rời trận: mỗi lệnh trả trạng thái mới, đặt thẳng vào bộ nhớ đệm. Lỗi (PRACTICE_CODE_INVALID, PRACTICE_IN_PROGRESS...) để màn tự hiện theo `code`. */
export function usePracticeActions() {
  const queryClient = useQueryClient();
  const store = (state: PracticeState) => {
    queryClient.setQueryData(DUEL_KEY, state);
    if (state.duel?.status === 'DONE') void queryClient.invalidateQueries({ queryKey: QUESTS_KEY });
  };
  return {
    create: useMutation({ mutationFn: (task: PracticeTask) => api.post<PracticeState>('/api/student/arena/practice/duel', { courseId: task.courseId, activityId: task.activityId }), onSuccess: store }),
    join: useMutation({ mutationFn: (code: string) => api.post<PracticeState>('/api/student/arena/practice/duel/join', { code }), onSuccess: store }),
    leave: useMutation({ mutationFn: () => api.del<PracticeState>('/api/student/arena/practice/duel'), onSuccess: store }),
    /** Đóng màn kết quả để chọn bài mới (chỉ trên máy này: kết quả vẫn nằm ở api tới hết thời gian giữ). */
    dismiss: () => queryClient.setQueryData(DUEL_KEY, { duel: null } satisfies PracticeState),
  };
}
