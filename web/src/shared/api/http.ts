/**
 * Client gọi API từ trình duyệt: cùng origin qua `/api/...`, token nằm trong cookie HttpOnly nên không có header
 * Authorization và không có token nào trong JS (AGENTS.md, mục Web).
 *
 * Phỏng theo `moovpark-center-web/src/libs/http/client.ts` (single-flight refresh, ApiError), bỏ phần lưu token ở
 * localStorage của bản đó.
 */

/** Lỗi theo `ProblemDetail` của api: web dịch theo `code`, không so chuỗi message. */
export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    /** Trường bị từ chối khi `code` là VALIDATION_FAILED. */
    public readonly fields: ReadonlyArray<{ field: string; message: string }> = [],
    /** Dữ liệu kèm theo của một số lỗi (ví dụ hạn học hiện tại và hạn mới ở COURSE_ALREADY_ACTIVE). */
    public readonly details: Readonly<Record<string, unknown>> = {},
    /** Mã hỗ trợ của lỗi hệ thống (500): trùng với mã trong dòng log của api. */
    public readonly ref?: string,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

type Query = Record<string, string | number | boolean | null | undefined>;

type Options = {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  query?: Query;
  /** Gửi dạng JSON. */
  json?: unknown;
  /** Gửi nguyên (multipart). */
  form?: FormData;
  /** Gửi nguyên dạng nhị phân (`application/octet-stream`, dự án .sb3 của Sân khấu Khối). */
  bytes?: ArrayBuffer;
  /** Header thêm (chỉ khi thật sự cần, ví dụ `X-Project-Version`). */
  headers?: Record<string, string>;
  signal?: AbortSignal;
  /** Lời gọi vẫn đi tiếp khi trang bị thay ngay sau đó (đánh dấu đã đọc rồi chuyển trang). Body tối đa 64 KB. */
  keepalive?: boolean;
};

/**
 * Refresh đang chạy: nhiều request cùng hết hạn chỉ dùng chung một lần gọi. Nhân sự và học sinh có phiên riêng (cookie
 * khác nhau), nên mỗi bên một lần refresh và một endpoint.
 */
const refreshing = new Map<string, Promise<boolean>>();

function refreshPathFor(path: string): string {
  return path.startsWith('/api/student/') ? '/api/student/auth/refresh' : '/api/auth/refresh';
}

function refreshSession(path: string): Promise<boolean> {
  const refreshPath = refreshPathFor(path);
  let pending = refreshing.get(refreshPath);
  if (!pending) {
    pending = fetch(refreshPath, { method: 'POST', credentials: 'same-origin' })
      .then((res) => res.ok)
      .catch(() => false)
      .finally(() => {
        refreshing.delete(refreshPath);
      });
    refreshing.set(refreshPath, pending);
  }
  return pending;
}

function withQuery(path: string, query?: Query): string {
  if (!query) return path;
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.append(key, String(value));
  }
  const qs = params.toString();
  return qs ? `${path}?${qs}` : path;
}

async function send(path: string, opts: Options): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  let body: BodyInit | undefined;
  if (opts.form) {
    body = opts.form;
  } else if (opts.bytes !== undefined) {
    headers['Content-Type'] = 'application/octet-stream';
    body = opts.bytes;
  } else if (opts.json !== undefined) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(opts.json);
  }
  Object.assign(headers, opts.headers);
  try {
    return await fetch(withQuery(path, opts.query), {
      method: opts.method ?? 'GET',
      headers,
      body,
      credentials: 'same-origin',
      signal: opts.signal,
      keepalive: opts.keepalive,
    });
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw e;
    throw new ApiError(0, 'NETWORK', 'Network error');
  }
}

async function toError(res: Response): Promise<ApiError> {
  try {
    const problem = (await res.json()) as { code?: string; detail?: string; fields?: Array<{ field: string; message: string }>; details?: Record<string, unknown>; ref?: string };
    return new ApiError(res.status, problem.code ?? `HTTP_${res.status}`, problem.detail ?? res.statusText, problem.fields ?? [], problem.details ?? {}, problem.ref);
  } catch {
    return new ApiError(res.status, `HTTP_${res.status}`, res.statusText);
  }
}

/** Gửi và trả nguyên `Response` (đã thử refresh phiên một lần khi access token hết hạn); `!ok` ném `ApiError`. */
async function sendChecked(path: string, opts: Options): Promise<Response> {
  let res = await send(path, opts);
  if (res.status === 401) {
    const error = await toError(res);
    // Chỉ access token hết hạn (UNAUTHENTICATED) mới đáng thử refresh; sai mật khẩu, token mời hỏng... thì không.
    if (error.code !== 'UNAUTHENTICATED' || !(await refreshSession(path))) throw error;
    res = await send(path, opts);
  }
  if (!res.ok) throw await toError(res);
  return res;
}

export async function apiRequest<T>(path: string, opts: Options = {}): Promise<T> {
  const res = await sendChecked(path, opts);
  // 204, và cả 202 của quên mật khẩu, không có body.
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

/**
 * Tải một file (Excel, PDF) bằng cookie đăng nhập. Dùng fetch thay vì thẻ <a href> để lỗi (hết hạn mức, không có mã để in)
 * hiện thành câu báo lỗi trong trang, không phải một trang JSON.
 */
export async function apiDownload(path: string): Promise<{ blob: Blob; filename: string }> {
  let res = await send(path, {});
  if (res.status === 401 && (await refreshSession(path))) res = await send(path, {});
  if (!res.ok) throw await toError(res);
  const disposition = res.headers.get('Content-Disposition') ?? '';
  const filename = /filename="?([^";]+)"?/.exec(disposition)?.[1] ?? 'download';
  return { blob: await res.blob(), filename };
}

/** Tải nhị phân kèm header của phản hồi (dự án .sb3 và `X-Project-Version`, audio đọc to của cầu nối Sân khấu); lỗi ném `ApiError` như mọi lời gọi khác. */
export async function apiBytes(path: string, opts: Pick<Options, 'method' | 'bytes' | 'json' | 'headers' | 'signal'> = {}): Promise<{ data: ArrayBuffer; headers: Headers }> {
  const res = await sendChecked(path, opts);
  return { data: await res.arrayBuffer(), headers: res.headers };
}

export const api = {
  get: <T>(path: string, query?: Query, signal?: AbortSignal) => apiRequest<T>(path, { query, signal }),
  post: <T>(path: string, json?: unknown, signal?: AbortSignal) => apiRequest<T>(path, { method: 'POST', json, signal }),
  put: <T>(path: string, json?: unknown, signal?: AbortSignal) => apiRequest<T>(path, { method: 'PUT', json, signal }),
  patch: <T>(path: string, json?: unknown) => apiRequest<T>(path, { method: 'PATCH', json }),
  del: <T>(path: string, json?: unknown, signal?: AbortSignal) => apiRequest<T>(path, { method: 'DELETE', json, signal }),
  postForm: <T>(path: string, form: FormData) => apiRequest<T>(path, { method: 'POST', form }),
  putForm: <T>(path: string, form: FormData) => apiRequest<T>(path, { method: 'PUT', form }),
};

export function isApiError(error: unknown, code?: string): error is ApiError {
  return error instanceof ApiError && (code === undefined || error.code === code);
}
