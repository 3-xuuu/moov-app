/**
 * Phía app của cầu nối với trình soạn Sân khấu Bé (`tools/jr-build`, `moov-jr-loader.js`; Nhóm 10, J2). Trình soạn chạy trong `<iframe sandbox="allow-scripts">` (origin mờ, không cookie,
 * không chạm được trang này) và chỉ nói chuyện qua postMessage. Giao thức (mọi tin của khung kèm `sid`, mã khung tự sinh mỗi lần nạp trang):
 *   khung → app `jr-ready {sid}` (lặp mỗi giây tới khi app trả lời), app → khung `jr-init {sid, state, opts: {mode, home}}`;
 *   khung → app `jr-loaded {sid}` khi trình soạn đã nạp xong dự án (bundle ~7 MB chỉ bắt đầu tải SAU `jr-init`);
 *   khung → app `jr-save {sid, state}` sau mỗi lần ghi; app → khung `jr-flush {sid, id}` rồi khung trả `jr-flushed {sid, id}` SAU KHI đã gửi mọi `jr-save`;
 *   khung → app `jr-exit {sid}` (em bấm nút nhà).
 * Mọi tin nhận về phải đến từ ĐÚNG cửa sổ của iframe này (`event.source`); origin của khung là `null` nên không so origin được. App chỉ nhận `jr-save` của sid mà nó đã khởi tạo
 * (trang cũ đã đi không ghi đè được). App coi `jr-init` là xong phần bắt tay (màn nạp nằm trong chính trình soạn); `jr-loaded` chỉ để biết khi nào thôi coi các lần ghi là "trình soạn tự ghi lúc mở".
 */
import { projectSignature, type JrState } from './jrProject';

export type JrMode = 'edit' | 'look';

export type JrHost = {
  /** Trả lời `jr-ready` bằng dự án (`null` là dự án trống). Gọi đúng một lần. */
  init: (state: JrState | null) => void;
  /** Bảo khung lưu NGAY rồi trả kho dữ liệu mới nhất (đã nhận đủ `jr-save`). Hết giờ thì ném `JR_TIMEOUT`. */
  flush: () => Promise<JrState | null>;
  /** Kho dữ liệu mới nhất (lần `init`, hay `jr-save` gần nhất). */
  latest: () => JrState | null;
  /** Đặt mốc "đã lưu" là `state` (sau khi PUT thành công): chỉ sửa thêm so với mốc này mới báo `onChanged`. */
  rebase: (state: JrState | null) => void;
  /** Gỡ bộ lắng nghe; mọi lời gọi đang chờ bị từ chối. */
  destroy: () => void;
};

export type JrHandlers = {
  /** Em vừa sửa dự án (chữ ký dự án khác mốc đã nạp hay đã lưu). Không bao giờ gọi ở chế độ `look`. */
  onChanged?: () => void;
  /** Em bấm nút nhà. */
  onExit?: () => void;
};

type FromFrame =
  | { type: 'jr-ready'; sid: string }
  | { type: 'jr-loaded'; sid: string }
  | { type: 'jr-save'; sid: string; state: JrState }
  | { type: 'jr-flushed'; sid: string; id: string }
  | { type: 'jr-exit'; sid: string };

const isRecord = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null;

function parse(data: unknown): FromFrame | null {
  if (!isRecord(data) || typeof data.sid !== 'string' || data.sid === '') return null;
  switch (data.type) {
    case 'jr-ready':
    case 'jr-loaded':
    case 'jr-exit':
      return { type: data.type, sid: data.sid };
    case 'jr-save':
      return isRecord(data.state) && isRecord(data.state.tables) ? { type: 'jr-save', sid: data.sid, state: data.state as unknown as JrState } : null;
    case 'jr-flushed':
      return typeof data.id === 'string' ? { type: 'jr-flushed', sid: data.sid, id: data.id } : null;
    default:
      return null;
  }
}

/** Địa chỉ trình soạn. `NEXT_PUBLIC_JR_VERSION` do `next.config.mjs` đọc từ `jr.lock.json`: đổi phiên bản là đổi URL nên không bao giờ gặp bản cũ trong cache. */
export function jrUrl(): string {
  return `${jrBase()}editor.html`;
}

/** Thư mục của gói đang chạy (`/jr/<phiên bản>/`, có `/` cuối): trình soạn, giấy phép và NOTICE nằm ở đây. */
export function jrBase(): string {
  return `/jr/${process.env.NEXT_PUBLIC_JR_VERSION ?? 'dev'}/`;
}

/** Đợi `jr-ready`: chỉ là trang `editor.html` và hai script nhỏ (bundle tải sau `jr-init`, không tính vào hạn này). */
const READY_TIMEOUT_MS = 60_000;
const FLUSH_TIMEOUT_MS = 15_000;
/**
 * Trình soạn tự ghi vài lần lúc mở (dự án trống thêm nhân vật mặc định, dự án đã lưu được chuẩn hoá, cờ "quà tặng" bị xoá): mọi lần ghi từ `jr-init` tới `jr-loaded` cộng
 * khoảng này chỉ cập nhật mốc, không tính là em sửa. Tính từ `jr-loaded` chứ không từ `jr-init`, vì bundle còn phải tải (máy chậm, cache nguội: nhiều giây).
 * Đánh đổi: em sửa trong 3 giây đầu sau khi trình soạn hiện lên thì lần sửa đó thành mốc; lần sửa kế tiếp vẫn được báo và bản lưu mang cả hai.
 */
const SETTLE_MS = 3_000;

/**
 * Nối với iframe. `ready` xong khi khung gửi `jr-ready` (bundle ~7 MB nên đợi tới 60 giây). Sau đó gọi `host.init(state)` một lần.
 */
export function connectJr(frame: HTMLIFrameElement, mode: JrMode, lang: string, handlers: JrHandlers): { ready: Promise<JrHost>; destroy: () => void } {
  let destroyed = false;
  let sid: string | null = null;
  let initialised = false;
  let latest: JrState | null = null;
  let baseline: string | null = null;
  let settleUntil = 0;
  let counter = 0;
  const flushing = new Map<string, { resolve: (state: JrState | null) => void; reject: (error: Error) => void; timer: number }>();
  let onReady: ((host: JrHost) => void) | null = null;
  let onReadyFail: ((error: Error) => void) | null = null;
  let readyTimer: number | null = null;

  const post = (message: Record<string, unknown>) => frame.contentWindow?.postMessage(message, '*');
  // `lang`: ngôn ngữ giao diện; gói cũ trên máy chủ bỏ qua và vẫn hiện tiếng Việt.
  const opts = { mode, home: mode === 'edit', lang };

  const onMessage = (event: MessageEvent) => {
    if (event.source !== frame.contentWindow) return;
    const message = parse(event.data);
    if (!message) return;
    if (message.type === 'jr-ready') {
      if (!initialised) {
        sid = message.sid;
        if (readyTimer !== null) window.clearTimeout(readyTimer);
        readyTimer = null;
        onReady?.(host);
        onReady = null;
      } else if (message.sid !== sid) {
        // Khung nạp lại chính nó (hiếm): trả lời bằng kho mới nhất rồi theo sid mới, sid cũ không còn được nhận. Trình soạn mới lại tự ghi lúc mở (chờ `jr-loaded` như lần đầu),
        // và các `jr-flush` đang chờ đã gửi cho sid cũ (không ai trả lời nữa): gửi lại cho sid mới.
        sid = message.sid;
        settleUntil = Number.POSITIVE_INFINITY;
        post({ type: 'jr-init', sid, state: latest, opts });
        for (const id of Array.from(flushing.keys())) post({ type: 'jr-flush', sid, id });
      }
      return;
    }
    if (!initialised || message.sid !== sid) return;
    if (message.type === 'jr-loaded') {
      settleUntil = Date.now() + SETTLE_MS;
    } else if (message.type === 'jr-save') {
      latest = message.state;
      if (mode !== 'edit') return;
      const signature = projectSignature(latest);
      if (Date.now() < settleUntil) {
        baseline = signature;
        return;
      }
      if (signature !== baseline) handlers.onChanged?.();
    } else if (message.type === 'jr-flushed') {
      const waiter = flushing.get(message.id);
      if (!waiter) return;
      window.clearTimeout(waiter.timer);
      flushing.delete(message.id);
      waiter.resolve(latest);
    } else if (message.type === 'jr-exit') {
      handlers.onExit?.();
    }
  };
  window.addEventListener('message', onMessage);

  const destroy = () => {
    destroyed = true;
    window.removeEventListener('message', onMessage);
    if (readyTimer !== null) window.clearTimeout(readyTimer);
    readyTimer = null;
    onReadyFail?.(new Error('JR_CLOSED'));
    onReady = null;
    onReadyFail = null;
    for (const waiter of Array.from(flushing.values())) {
      window.clearTimeout(waiter.timer);
      waiter.reject(new Error('JR_CLOSED'));
    }
    flushing.clear();
  };

  const host: JrHost = {
    init: (state) => {
      if (initialised || destroyed || sid === null) return;
      initialised = true;
      latest = state;
      baseline = projectSignature(state);
      // Đang mở: mọi lần ghi tới `jr-loaded` (cộng SETTLE_MS) là trình soạn tự ghi.
      settleUntil = Number.POSITIVE_INFINITY;
      post({ type: 'jr-init', sid, state, opts });
    },
    flush: () =>
      new Promise<JrState | null>((resolve, reject) => {
        if (destroyed) return reject(new Error('JR_CLOSED'));
        if (!initialised || sid === null) return resolve(latest);
        counter += 1;
        const id = String(counter);
        const timer = window.setTimeout(() => {
          flushing.delete(id);
          reject(new Error('JR_TIMEOUT'));
        }, FLUSH_TIMEOUT_MS);
        flushing.set(id, { resolve, reject, timer });
        post({ type: 'jr-flush', sid, id });
      }),
    latest: () => latest,
    rebase: (state) => {
      baseline = projectSignature(state);
    },
    destroy,
  };

  const ready = new Promise<JrHost>((resolve, reject) => {
    onReady = resolve;
    onReadyFail = reject;
    readyTimer = window.setTimeout(() => {
      onReady = null;
      onReadyFail = null;
      reject(new Error('JR_TIMEOUT'));
    }, READY_TIMEOUT_MS);
  });
  // Tránh cảnh báo "unhandled rejection" khi destroy trước khi ai đó `await`.
  ready.catch(() => undefined);
  return { ready, destroy };
}
