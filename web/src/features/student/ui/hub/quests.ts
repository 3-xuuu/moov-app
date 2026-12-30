'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { sfx } from '../fx/sfx';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentBrand } from '../brandContext';
import { useStudentMe } from '../useStudentMe';
import { QUESTS_KEY, SHOP_KEY } from './keys';

export type QuestBoard = components['schemas']['QuestBoard'];
export type QuestView = components['schemas']['QuestView'];
export type WeekChest = components['schemas']['WeekChest'];
export type ModuleChest = components['schemas']['ModuleChest'];
export type RewardClaim = components['schemas']['RewardClaim'];

export { QUESTS_KEY } from './keys';

/**
 * Nhiệm vụ hôm nay, rương tuần, rương chặng chưa nhận và số dư năng lượng (`GET /api/student/quests`). Chỉ cần đăng nhập, không
 * qua cổng "máy đang học". Em chưa có khoá nào ở trung tâm thì api trả 404 `PROFILE_NOT_FOUND`: đó là chuyện thường (chưa kích hoạt
 * mã), nên trả `null` chứ không phải lỗi, và thanh trên không hiện năng lượng.
 */
export function useStudentQuests(enabled = true) {
  const me = useStudentMe();
  // Thử thách chỉ làm được ở mục Luyện tập: trung tâm ẩn mục đó thì không bày một nhiệm vụ không có đường làm.
  const practiceHidden = useStudentBrand().layout.menu.hidden.includes('practice');
  return useQuery({
    queryKey: QUESTS_KEY,
    queryFn: async (): Promise<QuestBoard | null> => {
      try {
        return await api.get<QuestBoard>('/api/student/quests');
      } catch (error) {
        if (isApiError(error, 'PROFILE_NOT_FOUND')) return null;
        throw error;
      }
    },
    enabled: enabled && !!me.data,
    staleTime: 30_000,
    select: (board) => (board && practiceHidden ? { ...board, quests: (board.quests ?? []).filter((quest) => quest.kind !== 'DAILY_CHALLENGE') } : board),
  });
}

/** Nhiệm vụ làm xong và chưa nhận: con số trên thẻ trang chủ và nhãn thanh điều hướng. */
export function claimableCount(board: QuestBoard | null | undefined): number {
  if (!board) return 0;
  const quests = (board.quests ?? []).filter((quest) => quest.completed && !quest.claimed).length;
  const week = board.weekChest?.claimable && !board.weekChest.claimed ? 1 : 0;
  return quests + week + (board.moduleChests?.length ?? 0);
}

/**
 * Nhận thưởng (nhiệm vụ, rương tuần, rương chặng). Bấm lại trả 200 `alreadyClaimed: true`, không cộng lần hai, nên mạng lỗi rồi
 * bấm lại là an toàn. Làm mới bảng nhiệm vụ (số dư năng lượng ở thanh trên đổi theo).
 */
export function useClaim() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (target: { kind: 'quest'; key: string } | { kind: 'week'; weekStart: string } | { kind: 'module'; moduleId: string }) => {
      if (target.kind === 'quest') return api.post<RewardClaim>(`/api/student/quests/${encodeURIComponent(target.key)}/claim`);
      if (target.kind === 'week') return api.post<RewardClaim>(`/api/student/chests/week/claim?week=${encodeURIComponent(target.weekStart)}`);
      return api.post<RewardClaim>(`/api/student/chests/module/${target.moduleId}/claim`);
    },
    // Cửa hàng cũng hiện số dư năng lượng: nhận thưởng xong mà vào Cửa hàng bằng liên kết trong app (không tải lại trang) thì không được thấy số cũ.
    // Không trả Promise: TanStack chờ nó xong mới hết `isPending`, nên nút nhận thưởng chỉ báo xong sau các lượt tải lại.
    onSuccess: (claim) => {
      // Tiếng xu khi thật sự nhận (bấm lại phần đã nhận thì im).
      if (!claim.alreadyClaimed) sfx.reward();
      void queryClient.invalidateQueries({ queryKey: QUESTS_KEY });
      void queryClient.invalidateQueries({ queryKey: SHOP_KEY });
    },
  });
}

/** Loại nhiệm vụ có chỗ để đi làm ngay. Trung tâm ẩn Sổ từ hay mục Luyện tập (U6) thì không dẫn vào đó. */
export function questHref(kind: string | undefined, vocabHidden: boolean, practiceHidden: boolean): string | null {
  if (kind === 'REVIEW_WRONG_WORDS') return vocabHidden ? null : '/vocab?filter=WRONG';
  if (kind === 'DAILY_CHALLENGE') return practiceHidden ? null : '/practice/daily';
  if (kind === 'SPEAKING') return practiceHidden ? '/map' : '/practice/speaking';
  return kind === 'LESSONS_DONE' || kind === 'CORRECT_STREAK' ? '/map' : null;
}
