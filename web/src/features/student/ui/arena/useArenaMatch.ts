'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import { isApiError } from '@/shared/api/http';
import { fetchArenaMatch, type ArenaSnapshot } from './arena';

/**
 * Tình trạng kết nối của màn trận:
 * - `connecting`: đang mở luồng SSE lần đầu.
 * - `live`: luồng đang chạy.
 * - `reconnecting`: luồng đứt, trình duyệt đang nối lại (hoặc đã chuyển sang hỏi định kỳ).
 * - `replaced`: em mở trận này ở tab khác, tab này đã bị đóng (không tự nối lại, để hai tab không đá nhau mãi).
 * - `ended`: trận xong và đã lưu, luồng đã đóng.
 */
export type ArenaConnection = 'connecting' | 'live' | 'reconnecting' | 'replaced' | 'ended';

export type ArenaMatchState = {
  snapshot: ArenaSnapshot | null;
  /** `performance.now()` lúc nhận ảnh chụp: thời gian còn lại của giai đoạn đếm tiếp từ đây (đồng hồ server chỉ cho thời gian còn lại tại lúc chụp). */
  receivedAt: number;
  connection: ArenaConnection;
  /** Không có trận này (hoặc em không phải người chơi: api không phân biệt), hay trận đã bị dọn khỏi bộ nhớ. */
  missing: boolean;
  /**
   * Lỗi không tự hết của api (409 OTHER_DEVICE_ACTIVE, DEVICE_NOT_REGISTERED, 403 ENROLLMENT_EXPIRED...): luồng và lần hỏi định kỳ đều dùng cùng cổng thiết bị, nên màn phải nói em cần làm gì thay vì kẹt ở "Đang vào trận".
   * Null khi không có. Xử lý xong thì gọi `reopen`.
   */
  error: unknown;
  /** Mở lại luồng ở tab này (sau `replaced`, hay sau khi xử lý `error`). Tab kia sẽ nhận `replaced`. */
  reopen: () => void;
};

/** Không có sự kiện nào trong ngần này thì chuyển sang hỏi định kỳ: SSE bị proxy hay mạng công ty đệm lại thì trận vẫn chạy (chậm hơn). */
const STALL_MS = 4000;
const POLL_MS = 1000;

function isSnapshot(value: unknown): value is ArenaSnapshot {
  return typeof value === 'object' && value !== null && 'seq' in value && typeof value.seq === 'number' && 'phase' in value && typeof value.phase === 'string';
}

const isFinished = (snapshot: ArenaSnapshot) => snapshot.phase === 'DONE' && snapshot.result?.saved === true;

/**
 * Theo dõi một trận qua SSE (`GET /api/student/arena/matches/{id}/events`). Api gửi theo TRẠNG THÁI: mỗi sự kiện `state` là ảnh chụp đầy đủ riêng
 * của em, có `seq` tăng dần; ảnh có `seq` cũ hơn ảnh đã nhận bị bỏ. Kết nối lại nhận ngay ảnh mới nhất. Khi luồng không dùng được (proxy đệm,
 * 401 vì phiên hết hạn giữa trận, mạng chập chờn) thì hỏi `GET /matches/{id}` mỗi giây; lần hỏi cũng tự làm mới phiên (`api`).
 */
export function useArenaMatch(matchId: string): ArenaMatchState {
  const [held, setHeld] = useState<{ snapshot: ArenaSnapshot | null; receivedAt: number }>({ snapshot: null, receivedAt: 0 });
  const [connection, setConnection] = useState<ArenaConnection>('connecting');
  const [missing, setMissing] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [generation, setGeneration] = useState(0);
  const lastSeq = useRef(-1);

  const reopen = useCallback(() => {
    setError(null);
    setConnection('connecting');
    setGeneration((value) => value + 1);
  }, []);

  useEffect(() => {
    let stopped = false;
    let source: EventSource | null = null;
    let poll: ReturnType<typeof setInterval> | null = null;
    let stall: ReturnType<typeof setTimeout> | null = null;
    const polling = new AbortController();

    const stopPolling = () => {
      if (poll) clearInterval(poll);
      poll = null;
    };
    const stopStall = () => {
      if (stall) clearTimeout(stall);
      stall = null;
    };
    const finish = () => {
      stopped = true;
      source?.close();
      stopPolling();
      stopStall();
      setConnection('ended');
    };

    const accept = (next: ArenaSnapshot) => {
      if (next.seq === undefined || next.seq <= lastSeq.current) return;
      lastSeq.current = next.seq;
      setHeld({ snapshot: next, receivedAt: performance.now() });
      setMissing(false);
      if (isFinished(next)) finish();
    };

    const startPolling = () => {
      if (poll || stopped) return;
      setConnection('reconnecting');
      const tick = () => {
        fetchArenaMatch(matchId, polling.signal).then(accept, (failure: unknown) => {
          if (stopped || polling.signal.aborted) return;
          if (isApiError(failure, 'ARENA_MATCH_NOT_FOUND')) {
            setMissing(true);
            finish();
          } else if (isApiError(failure) && failure.status >= 400 && failure.status < 500 && failure.status !== 429) {
            // Lỗi của chính yêu cầu (thiết bị, quyền học): thử lại không tự hết. Dừng và báo.
            setError(failure);
            finish();
          }
          // lỗi mạng hay 5xx: lần hỏi kế tiếp thử lại
        });
      };
      tick();
      poll = setInterval(tick, POLL_MS);
    };

    // Đặt đồng hồ MỘT lần: EventSource thử lại liên tục (mỗi lần lỗi một `onerror`), đặt lại đồng hồ mỗi lần thì hỏi định kỳ không bao giờ bắt đầu.
    const armStall = () => {
      if (stall || poll) return;
      stall = setTimeout(() => {
        stall = null;
        startPolling();
      }, STALL_MS);
    };

    source = new EventSource(`/api/student/arena/matches/${encodeURIComponent(matchId)}/events`);
    armStall();
    // Luồng chỉ tính là chạy khi ảnh chụp ĐẦU đến (api gửi ngay khi mở): proxy đệm luồng thì `onopen` vẫn bắn (có header) nhưng sự kiện không tới, nên không dừng đồng
    // hồ chờ ở `onopen`. Sau ảnh đầu, im lặng giữa hai lần đổi là bình thường (nhịp giữ kết nối chỉ là dòng chú thích, JS không thấy); đứt mạng thì `onerror`.
    source.addEventListener('state', (event) => {
      let parsed: unknown;
      try {
        parsed = JSON.parse((event as MessageEvent<string>).data);
      } catch {
        return;
      }
      if (!isSnapshot(parsed) || stopped) return;
      stopStall();
      stopPolling();
      setConnection('live');
      accept(parsed);
    });
    // Api đóng luồng có chủ đích (trận xong, hay tab khác mở trận này): đóng EventSource, KHÔNG để nó tự nối lại (đóng từ server bị trình duyệt coi là đứt mạng).
    source.addEventListener('end', (event) => {
      const reason = (event as MessageEvent<string>).data;
      stopped = true;
      source?.close();
      stopPolling();
      stopStall();
      setConnection(reason === 'replaced' ? 'replaced' : 'ended');
    });
    source.onerror = () => {
      if (stopped) return;
      if (source?.readyState === EventSource.CLOSED) {
        // Không nối lại được (401, 404, proxy không cho luồng): hỏi định kỳ.
        startPolling();
      } else {
        setConnection('reconnecting');
        armStall();
      }
    };

    return () => {
      stopped = true;
      source?.close();
      stopPolling();
      stopStall();
      polling.abort();
    };
  }, [matchId, generation]);

  return { snapshot: held.snapshot, receivedAt: held.receivedAt, connection, missing, error, reopen };
}

/** Thời gian còn lại (ms) của giai đoạn hiện tại, đếm tiếp từ lúc nhận ảnh chụp. Cập nhật 10 lần mỗi giây; chỉ dùng ở component lá (cứ 100ms vẽ lại một lần). */
export function useRemainingMs(phaseEndsInMs: number, receivedAt: number): number {
  const [now, setNow] = useState(() => performance.now());
  useEffect(() => {
    const id = setInterval(() => setNow(performance.now()), 100);
    return () => clearInterval(id);
  }, []);
  return Math.max(0, phaseEndsInMs - (now - receivedAt));
}
