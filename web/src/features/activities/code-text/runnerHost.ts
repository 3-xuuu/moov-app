/**
 * Phía app của bộ chạy mã (B27, U19): dựng iframe `sandbox="allow-scripts"` trỏ tới `/runner/frame.html` (origin mờ, CSP riêng, xem `public/runner/runner.js`), gửi mã
 * và đầu vào, nhận đầu ra từng test qua postMessage. Mã của em KHÔNG bao giờ chạy trong trang chính.
 *
 * Quá giờ: JavaScript do QuickJS tự ngắt đúng hạn. Python không ngắt được vòng lặp vô hạn, nên khung không trả lời trong hạn thì APP huỷ cả iframe (dừng hẳn mã đang
 * chạy) rồi dựng lại cho các test còn lại; sau {@link MAX_KILLS} lần huỷ thì coi các test còn lại là quá giờ (mã chắc chắn treo), để không bắt em chờ vô tận.
 */
export type Language = 'PYTHON' | 'JAVASCRIPT';

/** Kết quả một test: {@code output} là chữ in ra (null khi mã không chạy được), {@code error} là lỗi của mã em, {@code timedOut} là quá giờ. */
export type TestRun = { output: string | null; error: string | null; timedOut: boolean };

export type RunRequest = { language: Language; code: string; inputs: string[]; limitSeconds: number; onTest?: (index: number, run: TestRun) => void; signal?: AbortSignal };

/** Bộ chạy tải lần đầu (Pyodide ~10 MB, QuickJS ~2 MB) được cộng vào hạn của test đầu tiên. */
const LOAD_ALLOWANCE_MS = 90_000;
const SLACK_MS = 2_000;
const MAX_KILLS = 2;
const READY_MS = 15_000;

type FrameMessage =
  | { type: 'ready' }
  | { type: 'test'; id: string; index: number; output: string | null; error: string | null; timedOut: boolean }
  | { type: 'done'; id: string }
  | { type: 'failed'; id: string; message: string };

function parse(data: unknown): FrameMessage | null {
  if (typeof data !== 'object' || data === null) return null;
  const message = data as Record<string, unknown>;
  if (message.type === 'ready') return { type: 'ready' };
  if (message.type === 'done' && typeof message.id === 'string') return { type: 'done', id: message.id };
  if (message.type === 'failed' && typeof message.id === 'string') return { type: 'failed', id: message.id, message: String(message.message ?? '') };
  if (message.type === 'test' && typeof message.id === 'string' && typeof message.index === 'number') {
    return {
      type: 'test',
      id: message.id,
      index: message.index,
      output: typeof message.output === 'string' ? message.output : null,
      error: typeof message.error === 'string' ? message.error : null,
      timedOut: message.timedOut === true,
    };
  }
  return null;
}

let frame: HTMLIFrameElement | null = null;
let ready: Promise<HTMLIFrameElement> | null = null;
/** Ngôn ngữ đã nạp xong bộ chạy trong khung hiện tại: chỉ khung "nguội" mới được cộng hạn tải vào test đầu. Mất khi khung bị huỷ. */
const warm = new Set<Language>();

function destroyFrame() {
  frame?.remove();
  frame = null;
  ready = null;
  warm.clear();
}

function ensureFrame(): Promise<HTMLIFrameElement> {
  ready ??= new Promise<HTMLIFrameElement>((resolve, reject) => {
    const element = document.createElement('iframe');
    element.setAttribute('sandbox', 'allow-scripts');
    element.setAttribute('aria-hidden', 'true');
    element.tabIndex = -1;
    element.title = 'runner';
    element.style.cssText = 'position:fixed;width:0;height:0;border:0;visibility:hidden;pointer-events:none';
    const timer = window.setTimeout(() => {
      window.removeEventListener('message', onMessage);
      if (frame === element) destroyFrame();
      reject(new Error('RUNNER_UNAVAILABLE'));
    }, READY_MS);
    function onMessage(event: MessageEvent) {
      if (event.source !== element.contentWindow || parse(event.data)?.type !== 'ready') return;
      window.clearTimeout(timer);
      window.removeEventListener('message', onMessage);
      resolve(element);
    }
    window.addEventListener('message', onMessage);
    element.src = '/runner/frame.html';
    frame = element;
    document.body.appendChild(element);
  });
  return ready;
}

type Batch = { runs: (TestRun | undefined)[]; died: boolean };

/** Chạy các test từ `from` trở đi trong khung hiện có. Khung treo (không có kết quả trong hạn) thì huỷ nó và trả `died: true`. */
async function runBatch(request: RunRequest, from: number): Promise<Batch> {
  const element = await ensureFrame();
  if (request.signal?.aborted) throw new DOMException('aborted', 'AbortError');
  const id = crypto.randomUUID();
  const inputs = request.inputs.slice(from);
  const limitMs = request.limitSeconds * 1000;
  const runs: (TestRun | undefined)[] = new Array(request.inputs.length).fill(undefined);
  return new Promise<Batch>((resolve, reject) => {
    let timer = 0;
    const finish = (result: Batch | Error) => {
      window.clearTimeout(timer);
      window.removeEventListener('message', onMessage);
      request.signal?.removeEventListener('abort', onAbort);
      if (result instanceof Error) reject(result);
      else resolve(result);
    };
    const arm = (ms: number) => {
      window.clearTimeout(timer);
      timer = window.setTimeout(() => {
        destroyFrame();
        finish({ runs, died: true });
      }, ms);
    };
    const onAbort = () => {
      // Chỉ huỷ khung của chính lượt này: lượt mới hơn có thể đang dùng khung khác (hay cùng khung vừa dựng lại).
      if (frame === element) destroyFrame();
      finish(new DOMException('aborted', 'AbortError'));
    };
    function onMessage(event: MessageEvent) {
      if (event.source !== element.contentWindow) return;
      const message = parse(event.data);
      if (!message || message.type === 'ready' || message.id !== id) return;
      if (message.type === 'failed') {
        destroyFrame();
        finish(new Error('RUNNER_FAILED'));
      } else if (message.type === 'test') {
        const run = { output: message.output, error: message.error, timedOut: message.timedOut };
        runs[from + message.index] = run;
        warm.add(request.language);
        request.onTest?.(from + message.index, run);
        arm(limitMs + SLACK_MS);
      } else {
        finish({ runs, died: false });
      }
    }
    request.signal?.addEventListener('abort', onAbort);
    window.addEventListener('message', onMessage);
    arm((warm.has(request.language) ? 0 : LOAD_ALLOWANCE_MS) + limitMs + SLACK_MS);
    element.contentWindow?.postMessage({ type: 'run', id, language: request.language, code: request.code, inputs, limitMs }, '*');
  });
}

/**
 * Chạy `code` với từng đầu vào, trả đầu ra từng test theo thứ tự. Lỗi `RUNNER_UNAVAILABLE` hay `RUNNER_FAILED`: không tải được bộ chạy (mất mạng lúc mở bài lần đầu,
 * trình duyệt quá cũ); `AbortError`: huỷ bằng `signal`.
 */
export async function runCode(request: RunRequest): Promise<TestRun[]> {
  const total = request.inputs.length;
  const runs: (TestRun | undefined)[] = new Array(total).fill(undefined);
  let from = 0;
  let kills = 0;
  while (from < total) {
    const batch = await runBatch(request, from);
    batch.runs.forEach((run, index) => {
      if (run) runs[index] = run;
    });
    if (!batch.died) break;
    // Test đang chạy lúc khung bị huỷ là test treo.
    const stuck = runs.findIndex((run, index) => index >= from && run === undefined);
    const hung: TestRun = { output: null, error: null, timedOut: true };
    if (stuck >= 0) {
      runs[stuck] = hung;
      request.onTest?.(stuck, hung);
    }
    kills++;
    from = stuck >= 0 ? stuck + 1 : total;
    if (kills >= MAX_KILLS) {
      for (let index = from; index < total; index++) {
        runs[index] = hung;
        request.onTest?.(index, hung);
      }
      break;
    }
  }
  return runs.map((run) => run ?? { output: null, error: null, timedOut: true });
}

/** Dừng mã đang chạy và bỏ khung (đóng bài, rời trang). */
export function stopRunner() {
  destroyFrame();
}
