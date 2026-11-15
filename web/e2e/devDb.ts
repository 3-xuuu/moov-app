import { execFileSync } from 'node:child_process';
import { createDecipheriv, createHmac } from 'node:crypto';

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

/** Cộng credit cho trung tâm như một lần nạp (có dòng sổ), để e2e tạo lô mà không đi qua cổng thanh toán (chưa làm). */
export function grantCredits(slug: string, credits: number): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !Number.isInteger(credits) || credits <= 0) throw new Error('slug hoặc credits lạ');
  sql(`WITH c AS (UPDATE centers SET credit_balance = credit_balance + ${credits} WHERE slug = '${slug}' RETURNING id, credit_balance)
       INSERT INTO credit_ledger (center_id, entry_type, delta, balance_after, idempotency_key)
       SELECT id, 'TOPUP', ${credits}, credit_balance, 'e2e:' || gen_random_uuid() FROM c`);
}

// Khoá dev của api (application-dev.yml). Api mã hoá OTP trong hàng đợi bằng AES-GCM với khoá con HMAC(master, "moov-pii-aes").
const DEV_PII_KEY = process.env.E2E_PII_KEY ?? 'ZGV2LW9ubHktcGlpLWtleS1kZXYtb25seS1waWkta2V5LTAx';
const OTP_AAD = 'email_outbox.payload.code';

function decryptOtp(stored: string): string {
  if (!stored.startsWith('enc:')) throw new Error('OTP trong hàng đợi không được mã hoá');
  const data = Buffer.from(stored.slice(4), 'base64');
  const key = createHmac('sha256', Buffer.from(DEV_PII_KEY, 'base64')).update('moov-pii-aes').digest();
  const decipher = createDecipheriv('aes-256-gcm', key, data.subarray(0, 12));
  decipher.setAAD(Buffer.from(OTP_AAD));
  decipher.setAuthTag(data.subarray(data.length - 16));
  return Buffer.concat([decipher.update(data.subarray(12, data.length - 16)), decipher.final()]).toString('utf8');
}

/** OTP mới nhất gửi tới email của học sinh (dev: email không gửi đi, mã nằm mã hoá trong hàng đợi). */
export function latestOtp(email: string): string {
  if (!/^[a-z0-9@.+-]+$/.test(email)) throw new Error('email lạ');
  const code = sql(`SELECT payload->>'code' FROM email_outbox WHERE to_email = '${email}' AND template = 'student-otp' ORDER BY created_at DESC LIMIT 1`);
  if (!code) throw new Error(`Không có OTP cho ${email}`);
  return decryptOtp(code);
}

/** Mã còn dùng được của trung tâm, theo thứ tự in, dạng liền 16 ký tự. */
export function availableCodes(slug: string): string[] {
  if (!/^[a-z0-9-]+$/.test(slug)) throw new Error('slug lạ');
  return sql(
    `SELECT ac.code FROM activation_codes ac JOIN centers c ON c.id = ac.center_id
      WHERE c.slug = '${slug}' AND ac.status = 'AVAILABLE' ORDER BY ac.batch_id, ac.seq`,
  )
    .split('\n')
    .filter(Boolean);
}

/** Giá trị JSON hiện tại của một platform setting (để test đổi rồi trả lại). */
export function settingValue(key: string): string {
  if (!/^[a-z0-9_.]+$/.test(key)) throw new Error('key lạ');
  return sql(`SELECT value::text FROM platform_settings WHERE key = '${key}'`);
}

export function setSetting(key: string, json: string): void {
  if (!/^[a-z0-9_.]+$/.test(key) || !/^[\w\s{}[\]":,.-]+$/.test(json)) throw new Error('key hoặc giá trị lạ');
  sql(`UPDATE platform_settings SET value = '${json}'::jsonb, updated_at = now() WHERE key = '${key}'`);
}

/**
 * Đưa trung tâm vào cảnh job mức nạp tối thiểu đã khoá tạo mã (job chỉ chạy 02:15): tạo từ 70 ngày trước, chưa nạp gì,
 * cờ MIN_TOPUP. Với mức 50 credit/tháng và 30 ngày chờ, kỳ đầu đã quá hạn và còn thiếu 50.
 */
export function blockForMinTopup(slug: string): void {
  if (!/^[a-z0-9-]+$/.test(slug)) throw new Error('slug lạ');
  sql(`UPDATE centers SET created_at = now() - interval '70 days', code_issuing_blocked = true,
              code_issuing_blocked_reason = 'MIN_TOPUP' WHERE slug = '${slug}'`);
}
