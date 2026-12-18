'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentMe } from '../useStudentMe';
import { ARENA_KEY } from './keys';

export type Leaderboard = components['schemas']['Leaderboard'];
export type LeaderboardEntry = components['schemas']['LeaderboardEntry'];

/** Bảng xếp hạng tuần (`GET /api/student/leaderboard`): của một khoá, hoặc cả trung tâm khi `courseId` null. Không qua cổng máy đang học. */
export function useLeaderboard(courseId: string | null) {
  const me = useStudentMe();
  return useQuery({
    queryKey: ['student', 'leaderboard', courseId ?? 'center'],
    queryFn: () => api.get<Leaderboard>('/api/student/leaderboard', courseId ? { courseId } : undefined),
    enabled: !!me.data,
  });
}

/** Đặt hoặc bỏ biệt danh (bỏ = rút khỏi bảng xếp hạng). Xong thì tải lại tiến độ (biệt danh, chữ đầu ở avatar) và bảng xếp hạng. */
export function useNickname() {
  const queryClient = useQueryClient();
  const done = () => {
    void queryClient.invalidateQueries({ queryKey: ['student', 'progress'] });
    void queryClient.invalidateQueries({ queryKey: ['student', 'leaderboard'] });
    // Sảnh Đấu trường chỉ cho xếp hàng khi em đã có biệt danh (`me` null): đặt xong thì đọc lại.
    void queryClient.invalidateQueries({ queryKey: ARENA_KEY });
  };
  const save = useMutation({ mutationFn: (nickname: string) => api.put<void>('/api/student/nickname', { nickname }), onSuccess: done });
  const clear = useMutation({ mutationFn: () => api.del<void>('/api/student/nickname'), onSuccess: done });
  return { save, clear };
}

/** Chọn avatar miễn phí (`PUT /api/student/avatar`): làm mới tiến độ để mọi avatar đang hiện đổi theo. */
export function useAvatar() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (avatar: string) => api.put<void>('/api/student/avatar', { avatar }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['student', 'progress'] }),
  });
}

/** Huy hiệu của api (`Gamification.Badge`) theo thứ tự hiện, kèm hình. Thêm huy hiệu ở api thì thêm vào đây và i18n `student.badges`. */
export const BADGES = [
  { id: 'FIRST_ACTIVITY', image: '/site/badge-book.webp' },
  { id: 'STREAK_3', image: '/site/badge-streak.webp' },
  { id: 'STREAK_7', image: '/site/badge-streak.webp' },
  { id: 'STREAK_30', image: '/site/badge-streak.webp' },
  { id: 'COURSE_25', image: '/site/badge-book.webp' },
  { id: 'COURSE_50', image: '/site/badge-book.webp' },
  { id: 'COURSE_100', image: '/site/badge-trophy.webp' },
  { id: 'EXAM_PERFECT', image: '/site/badge-energy.webp' },
  { id: 'WEEK_TOP3', image: '/site/badge-trophy.webp' },
  { id: 'ARENA_CHAMPION', image: '/site/badge-trophy.webp' },
  { id: 'CODE_ROBOT', image: '/site/badge-energy.webp' },
  { id: 'CODE_STAGE', image: '/site/badge-energy.webp' },
  { id: 'CODE_APP', image: '/site/badge-energy.webp' },
  { id: 'CODE_TEXT', image: '/site/badge-energy.webp' },
  { id: 'CODE_JR', image: '/site/badge-energy.webp' },
] as const;

export type BadgeId = (typeof BADGES)[number]['id'];

/** Ngày cuối của tuần xếp hạng: tuần bắt đầu thứ Hai (`weekStart`, theo múi giờ trung tâm), hết Chủ nhật. Tính trên lịch, không giờ. */
export function weekEnd(weekStart: string): Date {
  const start = new Date(`${weekStart}T00:00:00Z`);
  return new Date(start.getTime() + 6 * 86_400_000);
}
