import type { QueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useRef } from 'react';
import { api, isApiError } from '@/shared/api/http';
import { STUDENT_ME_KEY, type StudentSession } from '../useStudentMe';

/** Phần dùng chung của đăng nhập bằng tên (Nhóm 19, `docs/MOOV_APP_NHOM_19_DANG_NHAP_CHO_BE.md`). */

/**
 * Huỷ yêu cầu `me` đang bay trước khi ghi phiên: nó được gửi bằng phiên cũ, về muộn thì ghi đè lên phiên mới (đăng xuất rồi mà em trước hiện lại). Huỷ rồi thì câu trả lời đó
 * bị bỏ qua.
 */
export function stopSessionReads(queryClient: QueryClient) {
  return queryClient.cancelQueries({ queryKey: STUDENT_ME_KEY, exact: true });
}

/**
 * Đổi phiên học sinh (vào hay ra; `null` là đã đăng xuất). Máy dùng chung: bỏ mọi cache của em trước (key không chứa id học sinh), kể cả khi phiên em đó hết hạn mà không
 * ai bấm đăng xuất. Riêng `me` thì ghi đè chứ không xoá: xoá rồi tạo lại thì những chỗ đang theo dõi nó mà không dựng lại (PasswordGate ở layout) không được báo.
 */
export async function enterSession(queryClient: QueryClient, session: StudentSession | null) {
  await stopSessionReads(queryClient);
  queryClient.removeQueries({ queryKey: ['student'], predicate: (query) => query.queryKey[1] !== STUDENT_ME_KEY[1] });
  queryClient.setQueryData(STUDENT_ME_KEY, session);
}

/** Không biết server đã làm hay chưa: mất mạng, đứt giữa chừng hay lỗi 5xx. Lỗi 4xx là câu trả lời rõ ràng. */
export function isAnswerLost(error: unknown): boolean {
  return !isApiError(error) || error.status === 0 || error.status >= 500;
}

/** Một bộ tên và mật khẩu đã gửi đi. Chỉ nằm trong bộ nhớ của form. */
export type Credentials = { username: string; password: string };

/** Số lần gửi mất câu trả lời được nhớ: đủ cho bé bấm lại, mà không đốt nhiều lượt đăng nhập sai. */
const REMEMBERED_ATTEMPTS = 3;

/** Nhớ thêm một lần gửi mất câu trả lời: giữ các bộ KHÁC NHAU gần nhất, bấm lại y nguyên không chiếm thêm chỗ. */
export function withAttempt<T>(attempts: T[], sent: T): T[] {
  const key = JSON.stringify(sent);
  return [...attempts.filter((attempt) => JSON.stringify(attempt) !== key), sent].slice(-REMEMBERED_ATTEMPTS);
}

/**
 * Server đã làm xong (tạo tài khoản, đặt lại mật khẩu) mà câu trả lời mất, nên bấm lại bị báo mã đã dùng: thử đăng nhập bằng đúng tên và mật khẩu đã gửi lúc đó. Chỉ
 * `LOGIN_INVALID` nghĩa là "không phải bộ này"; lỗi khác (khoá tạm vì cả lớp chung IP, phải đặt lại mật khẩu, mất mạng) ném ra nguyên để bé thấy đúng lỗi và bấm lại sau.
 *
 * @returns phiên và mật khẩu của bộ vào được; null nếu không bộ nào đúng
 */
export async function signInAfterLostAnswer(attempts: Credentials[], signal: AbortSignal): Promise<{ session: StudentSession; password: string } | null> {
  for (const { username, password } of attempts) {
    try {
      return { session: await api.post<StudentSession>('/api/student/auth/login', { username, password }, signal), password };
    } catch (error) {
      if (!isApiError(error, 'LOGIN_INVALID')) throw error;
    }
  }
  return null;
}

/**
 * Request cấp cookie phiên không được sống lâu hơn form đã gửi nó: câu trả lời về muộn trên máy dùng chung sẽ đặt cookie của em trước đè lên. `start()` trước mỗi lần gửi;
 * rời form là tự bỏ, `abort()` để bỏ sớm hơn (trước khi đăng xuất).
 */
export function useRequestAbort() {
  const current = useRef<AbortController | null>(null);
  const start = useCallback(() => (current.current = new AbortController()).signal, []);
  const abort = useCallback(() => current.current?.abort(), []);
  useEffect(() => abort, [abort]);
  return { start, abort };
}

/**
 * Đổi đăng nhập của CHÍNH hồ sơ đang mở (khu phụ huynh): api đã thu hồi phiên cũ và phiên mới nằm trong câu trả lời, nên rời màn KHÔNG được bỏ request (máy sẽ bị đăng xuất).
 * Chỉ bỏ khi phiên này không còn dùng nữa: đăng xuất hay đổi hồ sơ.
 */
let lasting: AbortController | null = null;

export function startLastingRequest(): AbortSignal {
  lasting ??= new AbortController();
  return lasting.signal;
}

export function dropLastingRequests() {
  lasting?.abort();
  lasting = null;
}

/** Chạy một việc gắn với `signal`; đã bị bỏ thì trả null (không phải lỗi, không ghi gì). */
export async function unlessAborted<T>(signal: AbortSignal, work: () => Promise<T>): Promise<T | null> {
  try {
    const result = await work();
    return signal.aborted ? null : result;
  } catch (error) {
    if (signal.aborted) return null;
    throw error;
  }
}

/**
 * Mật khẩu tạm vừa gõ lúc đăng nhập, để màn đặt mật khẩu mới khỏi hỏi lại. CHỈ nằm trong bộ nhớ của trang (không localStorage, không cache, không URL): tải lại trang là mất,
 * và em phải gõ lại.
 */
let held: { studentId: string; password: string } | null = null;

export function holdTempPassword(studentId: string | undefined, password: string) {
  held = studentId ? { studentId, password } : null;
}

export function tempPasswordOf(studentId: string): string | null {
  return held?.studentId === studentId ? held.password : null;
}

export function forgetTempPassword() {
  held = null;
}

/** Từ không dấu, ngắn, dễ đọc cho bé: tên gợi ý là một từ cộng 4 số (ví dụ `cao4827`). */
const WORDS = ['cao', 'meo', 'gau', 'tho', 'cun', 'voi', 'rua', 'ong', 'nai', 'heo', 'sao', 'may', 'mua', 'bong', 'la', 'su', 'ho', 'chim', 'ca', 'nang'] as const;

function randomBelow(limit: number): number {
  return crypto.getRandomValues(new Uint32Array(1))[0]! % limit;
}

const fourDigits = () => String(randomBelow(10_000)).padStart(4, '0');

export function suggestUsername(): string {
  return `${WORDS[randomBelow(WORDS.length)]}${fourDigits()}`;
}

/** Tên đã có người dùng: giữ phần chữ em đã chọn, đổi 4 số cuối. Phần chữ không dùng được thì gợi ý tên mới hẳn. */
export function anotherUsername(taken: string): string {
  const stem = taken.trim().toLowerCase().replace(/[^a-z0-9]/g, '').replace(/\d+$/, '').slice(0, 16);
  return /^[a-z]/.test(stem) ? `${stem}${fourDigits()}` : suggestUsername();
}
