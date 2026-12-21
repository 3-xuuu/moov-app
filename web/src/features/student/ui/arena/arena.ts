'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentMe } from '../useStudentMe';
import { ARENA_KEY } from '../hub/keys';

export type ArenaLobby = components['schemas']['ArenaLobbyView'];
export type ArenaQueue = components['schemas']['ArenaQueueView'];
export type ArenaSnapshot = components['schemas']['ArenaSnapshot'];
export type ArenaBoard = components['schemas']['ArenaBoardView'];
export type ArenaTier = components['schemas']['ArenaTierView'];
export type ArenaPlayer = components['schemas']['ArenaPlayerView'];
export type ArenaResultRow = components['schemas']['ArenaResultRow'];
export type ArenaRecent = components['schemas']['ArenaRecentView'];
export type ArenaChallenge = components['schemas']['ArenaChallengeView'];
type ArenaChallengeState = components['schemas']['ArenaChallengeState'];
export type Referrals = components['schemas']['ReferralView'];

export type ArenaMode = 'DUEL' | 'GROUP';

const LOBBY_KEY = [...ARENA_KEY, 'lobby'] as const;
const QUEUE_KEY = [...ARENA_KEY, 'queue'] as const;
const BOARD_KEY = [...ARENA_KEY, 'board'] as const;
export type BoardScope = 'week' | 'month' | 'season';
const CHALLENGE_KEY = [...ARENA_KEY, 'challenge'] as const;
const REFERRALS_KEY = ['student', 'referrals'] as const;

/** Lựa chọn lần xếp hàng gần nhất (chủ đề và kiểu) để "Đấu lại" và để sảnh nhớ lựa chọn. Chỉ trên máy này; không có thì dùng mặc định. */
const LAST_KEY = 'moov.arena.last';
export type LastChoice = { topic: string; mode: ArenaMode };

export function readLastChoice(): LastChoice | null {
  try {
    const parsed: unknown = JSON.parse(window.sessionStorage.getItem(LAST_KEY) ?? 'null');
    if (typeof parsed === 'object' && parsed !== null && 'topic' in parsed && 'mode' in parsed && typeof parsed.topic === 'string' && (parsed.mode === 'DUEL' || parsed.mode === 'GROUP')) {
      return { topic: parsed.topic, mode: parsed.mode };
    }
  } catch {
    // trình duyệt chặn lưu trữ hay dữ liệu hỏng: coi như chưa có lựa chọn nào
  }
  return null;
}

function writeLastChoice(choice: LastChoice) {
  try {
    window.sessionStorage.setItem(LAST_KEY, JSON.stringify(choice));
  } catch {
    // không lưu được thì thôi
  }
}

/** Sảnh: mùa, điểm hạng và bậc, chủ đề, trận gần đây. Chỉ cần đăng nhập (api không qua cổng "máy đang học"). */
export function useArenaLobby() {
  const me = useStudentMe();
  return useQuery({ queryKey: LOBBY_KEY, queryFn: () => api.get<ArenaLobby>('/api/student/arena'), enabled: !!me.data, staleTime: 10_000 });
}

/**
 * Trạng thái hàng chờ. Hỏi mỗi giây khi đang chờ ghép trận (api không đẩy trạng thái hàng chờ), ngừng khi không còn chờ.
 * Không hiện ở trang khác: chỉ gọi từ màn sảnh.
 */
export function useArenaQueue() {
  const me = useStudentMe();
  return useQuery({
    queryKey: QUEUE_KEY,
    queryFn: () => api.get<ArenaQueue>('/api/student/arena/queue'),
    enabled: !!me.data,
    refetchInterval: (query) => (query.state.data?.state === 'WAITING' ? 1000 : false),
    // Không giữ bản cũ khi rời sảnh: trạng thái hàng chờ cũ (MATCHED với trận đã xong) mà còn trong bộ nhớ đệm thì lần mở sảnh sau sẽ chuyển em về trận đó trước khi lần hỏi mới trả về.
    gcTime: 0,
    // Mất mạng giữa lúc chờ: thử lại ở nhịp kế tiếp, không báo lỗi cả màn.
    retry: false,
  });
}

/** Xếp hàng ghép trận. Lỗi (409 NICKNAME_REQUIRED, ARENA_IN_MATCH, 403 ENROLLMENT_EXPIRED...) để màn gọi tự hiện theo `code`. */
export function useJoinQueue() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (choice: LastChoice) => {
      writeLastChoice(choice);
      return api.post<ArenaQueue>('/api/student/arena/queue', choice);
    },
    onSuccess: (queue) => queryClient.setQueryData(QUEUE_KEY, queue),
  });
}

export function useLeaveQueue() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.del<ArenaQueue>('/api/student/arena/queue'),
    onSuccess: (queue) => queryClient.setQueryData(QUEUE_KEY, queue),
  });
}

/**
 * Thách đấu bằng mã đang mở của em (`challenge` null nếu không có). Hỏi mỗi giây khi còn thách đấu chưa có trận (chờ bạn nhập mã, chờ cả hai
 * sẵn sàng, hoặc trận đang dựng); ngừng khi không có thách đấu hay đã có `matchId`. Không giữ bản cũ khi rời màn (như hàng chờ): thách đấu đã xong
 * mà còn trong bộ nhớ đệm sẽ làm màn mở lại thấy trạng thái cũ.
 */
export function useArenaChallenge() {
  const me = useStudentMe();
  return useQuery({
    queryKey: CHALLENGE_KEY,
    queryFn: () => api.get<ArenaChallengeState>('/api/student/arena/challenges/current'),
    enabled: !!me.data,
    refetchInterval: (query) => {
      const challenge = query.state.data?.challenge;
      return challenge && !challenge.matchId ? 1000 : false;
    },
    gcTime: 0,
    retry: false,
  });
}

/** Tạo, vào, sẵn sàng, rời thách đấu: mỗi lệnh trả trạng thái mới, đặt thẳng vào bộ nhớ đệm. Lỗi (CHALLENGE_NOT_FOUND, CHALLENGE_FULL...) để màn tự hiện theo `code`. */
export function useChallengeActions() {
  const queryClient = useQueryClient();
  const store = (state: ArenaChallengeState) => queryClient.setQueryData(CHALLENGE_KEY, state);
  return {
    create: useMutation({ mutationFn: (topic: string) => api.post<ArenaChallengeState>('/api/student/arena/challenges', { topic }), onSuccess: store }),
    join: useMutation({ mutationFn: (code: string) => api.post<ArenaChallengeState>('/api/student/arena/challenges/join', { code }), onSuccess: store }),
    ready: useMutation({ mutationFn: () => api.post<ArenaChallengeState>('/api/student/arena/challenges/current/ready'), onSuccess: store }),
    leave: useMutation({ mutationFn: () => api.del<ArenaChallengeState>('/api/student/arena/challenges/current'), onSuccess: store }),
  };
}

/** Mã mời, số lượt trong tháng và danh sách bạn đã mời (chỉ biệt danh và trạng thái). Chỉ cần đăng nhập. */
export function useReferrals() {
  const me = useStudentMe();
  return useQuery({ queryKey: REFERRALS_KEY, queryFn: () => api.get<Referrals>('/api/student/referrals'), enabled: !!me.data, staleTime: 15_000 });
}

/** Bảng của trung tâm: tuần, tháng (điểm hạng kiếm được trong kỳ) hay mùa (điểm hạng hiện có). `enabled` false khi trung tâm tắt bảng xếp hạng. */
export function useArenaBoard(enabled: boolean, scope: BoardScope = 'week') {
  const me = useStudentMe();
  return useQuery({ queryKey: [...BOARD_KEY, scope], queryFn: () => api.get<ArenaBoard>(`/api/student/arena/board?scope=${scope}`), enabled: !!me.data && enabled, staleTime: 15_000 });
}

/** Khi kết quả trận vừa được lưu: điểm hạng, trận gần đây và bảng tuần đã đổi, đọc lại. Gọi ở màn kết quả với `saved`. */
export function useRefreshArenaWhen(saved: boolean) {
  const queryClient = useQueryClient();
  useEffect(() => {
    if (!saved) return;
    void queryClient.invalidateQueries({ queryKey: LOBBY_KEY });
    void queryClient.invalidateQueries({ queryKey: BOARD_KEY });
  }, [saved, queryClient]);
}

export function lobbyFromCache(queryClient: ReturnType<typeof useQueryClient>): ArenaLobby | undefined {
  return queryClient.getQueryData<ArenaLobby>(LOBBY_KEY);
}

export function answerArena(matchId: string, questionNo: number, optionId: number) {
  return api.post<void>(`/api/student/arena/matches/${encodeURIComponent(matchId)}/answers`, { questionNo, optionId });
}

export function fetchArenaMatch(matchId: string, signal?: AbortSignal) {
  return api.get<ArenaSnapshot>(`/api/student/arena/matches/${encodeURIComponent(matchId)}`, undefined, signal);
}

// ── Bậc ───────────────────────────────────────────────────────────────────────────────────────────────────────────────────

export const TIER_KEYS = ['BRONZE', 'SILVER', 'GOLD', 'DIAMOND'] as const;
const DIVISIONS = 3;

/** Số thứ tự của bậc con (0 là Đồng I, 11 là Kim cương III). Cùng công thức với `Tiers.of` của api. */
export function tierStep(tier: ArenaTier | undefined): number {
  const index = TIER_KEYS.indexOf((tier?.key ?? 'BRONZE') as (typeof TIER_KEYS)[number]);
  return Math.max(0, index) * DIVISIONS + Math.max(1, tier?.division ?? 1) - 1;
}

export function tierFromStep(step: number): ArenaTier {
  const clamped = Math.min(TIER_KEYS.length * DIVISIONS - 1, Math.max(0, step));
  return { key: TIER_KEYS[Math.floor(clamped / DIVISIONS)], division: (clamped % DIVISIONS) + 1 };
}

/**
 * Thanh lên bậc: điểm đã có trong bậc con hiện tại, độ rộng một bậc con (`tierPoints`) và bậc con kế tiếp (null ở Kim cương III, bậc cuối:
 * điểm cao hơn vẫn ở đó).
 */
export function tierProgress(rating: number, tierPoints: number): { tier: ArenaTier; into: number; width: number; next: ArenaTier | null } {
  const step = Math.min(TIER_KEYS.length * DIVISIONS - 1, Math.floor(Math.max(0, rating) / Math.max(1, tierPoints)));
  const last = step === TIER_KEYS.length * DIVISIONS - 1;
  return { tier: tierFromStep(step), into: last ? tierPoints : Math.max(0, rating) - step * tierPoints, width: tierPoints, next: last ? null : tierFromStep(step + 1) };
}
