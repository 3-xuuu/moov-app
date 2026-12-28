/**
 * Phía app của cầu nối với trình soạn Sân khấu Khối (`tools/stage-build`, `moov-bridge.js`). Trình soạn chạy trong
 * `<iframe sandbox="allow-scripts">` (origin mờ, không cookie, không chạm được trang này) và chỉ nói chuyện qua postMessage.
 *
 * Mọi tin nhận về phải đến từ ĐÚNG cửa sổ của iframe này (`event.source`); origin của khung là `null` nên không so origin được.
 * Dự án đi lại bằng ArrayBuffer chuyển quyền sở hữu (không sao chép dự án vài MB).
 */

import { proxyErrorCode } from '@/features/workshop/aiProxy';
import { createAiBridge, type AiCalls } from './stageAiBridge';

export type StageMode = 'edit' | 'run';

export type StageHost = {
  /** Nạp dự án .sb3 vào bộ soạn; `null` là dự án trống. */
  load: (buffer: ArrayBuffer | null) => Promise<void>;
  /** Đóng gói dự án hiện tại thành .sb3. */
  save: () => Promise<ArrayBuffer>;
  /** Cờ xanh. */
  flag: () => void;
  /** Gỡ bộ lắng nghe; mọi lời gọi đang chờ bị từ chối. */
  destroy: () => void;
};

export type StageHandlers = {
  /** Em vừa sửa dự án (đã gom lại ở trong khung, tối đa nửa giây một lần). */
  onChanged: () => void;
  /**
   * Cầu nối AI cho extension `text2speech` và `translate` (K9, xem `stageAiBridge.ts`): chỉ nơi có phiên đăng nhập của em truyền `proxyCalls`. Không truyền thì yêu cầu của khung bị trả
   * `STAGE_AI_UNAVAILABLE` (trưng bày, link chạy thử).
   */
  ai?: AiCalls;
};

type FromFrame =
  | { type: 'moov:ready' }
  | { type: 'moov:loaded' }
  | { type: 'moov:changed' }
  | { type: 'moov:saved'; id: string; buffer: ArrayBuffer }
  | { type: 'moov:error'; id?: string; message: string };

function parse(data: unknown): FromFrame | null {
  if (typeof data !== 'object' || data === null) return null;
  const message = data as Record<string, unknown>;
  switch (message.type) {
    case 'moov:ready':
    case 'moov:loaded':
    case 'moov:changed':
      return { type: message.type };
    case 'moov:saved':
      return typeof message.id === 'string' && message.buffer instanceof ArrayBuffer ? { type: 'moov:saved', id: message.id, buffer: message.buffer } : null;
    case 'moov:error':
      return { type: 'moov:error', id: typeof message.id === 'string' ? message.id : undefined, message: typeof message.message === 'string' ? message.message : '' };
    default:
      return null;
  }
}

/** Mã ngôn ngữ của Scratch khi khác mã của app. Trình soạn có sẵn cả sáu ngôn ngữ; `zh` trần thì nó không nhận. */
const STAGE_LANGUAGES: Record<string, string> = { zh: 'zh-cn' };

/** Địa chỉ trình soạn. `NEXT_PUBLIC_STAGE_VERSION` do `next.config.mjs` đọc từ `stage.lock.json`: đổi phiên bản là đổi URL nên không bao giờ gặp bản cũ trong cache. */
export function stageUrl(mode: StageMode, lang: string): string {
  const version = process.env.NEXT_PUBLIC_STAGE_VERSION ?? 'dev';
  return `/stage/${version}/moov.html?mode=${mode}&lang=${encodeURIComponent(STAGE_LANGUAGES[lang] ?? lang)}`;
}

const LOAD_TIMEOUT_MS = 60_000;
const SAVE_TIMEOUT_MS = 30_000;

/**
 * Nối với iframe. `ready` xong khi bộ soạn dựng xong (lần đầu tải bundle vài MB nên đợi tới 60 giây); sau đó mới gọi `host.load`.
 */
export function connectStage(frame: HTMLIFrameElement, handlers: StageHandlers): { ready: Promise<StageHost>; destroy: () => void } {
  const waiting = new Set<(message: FromFrame) => boolean>();
  let counter = 0;
  let destroyed = false;
  const failers = new Set<(error: Error) => void>();

  // Cầu nối AI: trả lời bằng `postMessage` về đúng khung đã hỏi (`post` định nghĩa bên dưới; chỉ gọi lúc nhận tin nên đã có).
  const aiBridge = createAiBridge({ calls: handlers.ai, reply: (message, transfer) => post(message, transfer), errorCode: proxyErrorCode });

  const onMessage = (event: MessageEvent) => {
    if (event.source !== frame.contentWindow) return;
    if (aiBridge.handle(event.data)) return;
    const message = parse(event.data);
    if (!message) return;
    if (message.type === 'moov:changed') {
      handlers.onChanged();
      return;
    }
    for (const waiter of Array.from(waiting)) {
      if (waiter(message)) waiting.delete(waiter);
    }
  };
  window.addEventListener('message', onMessage);

  const destroy = () => {
    destroyed = true;
    aiBridge.destroy();
    window.removeEventListener('message', onMessage);
    for (const fail of Array.from(failers)) fail(new Error('STAGE_CLOSED'));
    waiting.clear();
    failers.clear();
  };

  const post = (message: Record<string, unknown>, transfer: Transferable[] = []) => {
    frame.contentWindow?.postMessage(message, '*', transfer);
  };

  /** Chờ một tin khớp `match`; trả `value` hay ném lỗi khi khung báo lỗi, hết giờ, hoặc app đóng. */
  const wait = <T,>(match: (message: FromFrame) => { value: T } | { error: string } | null, timeoutMs: number): Promise<T> =>
    new Promise<T>((resolve, reject) => {
      if (destroyed) {
        reject(new Error('STAGE_CLOSED'));
        return;
      }
      const timer = window.setTimeout(() => {
        waiting.delete(waiter);
        failers.delete(fail);
        reject(new Error('STAGE_TIMEOUT'));
      }, timeoutMs);
      const fail = (error: Error) => {
        window.clearTimeout(timer);
        reject(error);
      };
      const waiter = (message: FromFrame) => {
        const outcome = match(message);
        if (!outcome) return false;
        window.clearTimeout(timer);
        failers.delete(fail);
        if ('error' in outcome) reject(new Error(outcome.error));
        else resolve(outcome.value);
        return true;
      };
      waiting.add(waiter);
      failers.add(fail);
    });

  const host: StageHost = {
    load: (buffer) => {
      const done = wait<void>((m) => (m.type === 'moov:loaded' ? { value: undefined } : m.type === 'moov:error' && m.id === undefined ? { error: m.message || 'STAGE_LOAD_FAILED' } : null), LOAD_TIMEOUT_MS);
      post({ type: 'moov:load', buffer }, buffer ? [buffer] : []);
      return done;
    },
    save: () => {
      counter += 1;
      const id = String(counter);
      const done = wait<ArrayBuffer>((m) => (m.type === 'moov:saved' && m.id === id ? { value: m.buffer } : m.type === 'moov:error' && m.id === id ? { error: m.message || 'STAGE_SAVE_FAILED' } : null), SAVE_TIMEOUT_MS);
      post({ type: 'moov:save', id });
      return done;
    },
    flag: () => post({ type: 'moov:flag' }),
    destroy,
  };

  const ready = wait<StageHost>((m) => (m.type === 'moov:ready' ? { value: host } : null), LOAD_TIMEOUT_MS);
  // Tin `moov:ready` đầu có thể tới trước khi app kịp lắng nghe (bản build trong cache): hỏi lại mỗi giây tới khi khung trả lời.
  const hello = window.setInterval(() => post({ type: 'moov:hello' }), 1000);
  const stopHello = () => window.clearInterval(hello);
  ready.then(stopHello, stopHello);
  return { ready, destroy: () => {
    stopHello();
    destroy();
  } };
}
