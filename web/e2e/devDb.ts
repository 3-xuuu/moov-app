import { execFileSync } from 'node:child_process';

/**
 * Đọc DB dev qua `docker exec psql`: email ở dev không gửi đi (LogEmailSender), nên link đặt mật khẩu và link mời lấy
 * từ hàng đợi `email_outbox`, đúng nội dung email sẽ có.
 */
const CONTAINER = process.env.E2E_DB_CONTAINER ?? 'moov-app-dev-db-1';

function sql(query: string): string {
  return execFileSync('docker', ['exec', CONTAINER, 'psql', '-U', 'moovapp', '-d', 'moovapp', '-At', '-c', query], {
    encoding: 'utf8',
  }).trim();
}

/** Link mới nhất trong email gửi tới `email` (khoá trong payload, ví dụ setPasswordUrl, acceptUrl). */
export function latestEmailLink(email: string, key: string): string {
  // Giá trị ghép vào câu SQL: chỉ nhận ký tự của email và tên khoá do chính test đặt.
  if (!/^[a-z0-9@.+-]+$/.test(email) || !/^[a-zA-Z]+$/.test(key)) throw new Error('email hoặc key lạ');
  const link = sql(
    `SELECT payload->>'${key}' FROM email_outbox WHERE to_email = '${email}' AND payload ? '${key}' ORDER BY created_at DESC LIMIT 1`,
  );
  if (!link) throw new Error(`Không có email ${key} cho ${email}`);
  return link;
}

/** Dọn bộ đếm giới hạn tần suất: mỗi lượt e2e đăng ký, đăng nhập nhiều lần từ cùng một IP. */
export function resetRateLimits(): void {
  sql('DELETE FROM rate_limits');
}
