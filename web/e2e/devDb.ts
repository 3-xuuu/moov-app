import { execFileSync, spawn } from 'node:child_process';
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

// Khoá dev của api (application-dev.yml). Api mã hoá các trường bí mật của email trong hàng đợi (OTP, mã kích hoạt, link có
// token) bằng AES-GCM với khoá con HMAC(master, "moov-pii-aes"); AAD là `email_outbox.payload.<tên trường>`.
const DEV_PII_KEY = process.env.E2E_PII_KEY ?? 'ZGV2LW9ubHktcGlpLWtleS1kZXYtb25seS1waWkta2V5LTAx';

function decryptParam(stored: string, param: string): string {
  if (!stored.startsWith('enc:')) throw new Error(`${param} trong hàng đợi không được mã hoá`);
  const data = Buffer.from(stored.slice(4), 'base64');
  const key = createHmac('sha256', Buffer.from(DEV_PII_KEY, 'base64')).update('moov-pii-aes').digest();
  const decipher = createDecipheriv('aes-256-gcm', key, data.subarray(0, 12));
  decipher.setAAD(Buffer.from(`email_outbox.payload.${param}`));
  decipher.setAuthTag(data.subarray(data.length - 16));
  return Buffer.concat([decipher.update(data.subarray(12, data.length - 16)), decipher.final()]).toString('utf8');
}

/** Link mới nhất trong email gửi tới `email` (khoá trong payload, ví dụ setPasswordUrl, acceptUrl). */
export function latestEmailLink(email: string, key: string): string {
  // Giá trị ghép vào câu SQL: chỉ nhận ký tự của email và tên khoá do chính test đặt.
  if (!/^[a-z0-9@.+-]+$/.test(email) || !/^[a-zA-Z]+$/.test(key)) throw new Error('email hoặc key lạ');
  const link = sql(
    `SELECT payload->>'${key}' FROM email_outbox WHERE to_email = '${email}' AND payload ? '${key}' ORDER BY created_at DESC LIMIT 1`,
  );
  if (!link) throw new Error(`Không có email ${key} cho ${email}`);
  // Link có token của nhân sự nằm mã hoá trong hàng đợi (EmailOutboxIT bảo đảm điều đó). Api dev chạy bản build cũ hơn vẫn lưu
  // link rõ: nhận cả hai để e2e không phụ thuộc việc vừa khởi động lại api.
  return link.startsWith('enc:') ? decryptParam(link, key) : link;
}

/** Dọn bộ đếm giới hạn tần suất: mỗi lượt e2e đăng ký, đăng nhập nhiều lần từ cùng một IP. */
export function resetRateLimits(): void {
  sql('DELETE FROM rate_limits');
}

/** Cộng code cho trung tâm như một lần nạp (có dòng sổ), để e2e tạo lô mà không đi qua cổng thanh toán (chưa làm). */
export function grantCredits(slug: string, credits: number): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !Number.isInteger(credits) || credits <= 0) throw new Error('slug hoặc credits lạ');
  sql(`WITH c AS (UPDATE centers SET credit_balance = credit_balance + ${credits} WHERE slug = '${slug}' RETURNING id, credit_balance)
       INSERT INTO credit_ledger (center_id, entry_type, delta, balance_after, idempotency_key)
       SELECT id, 'TOPUP', ${credits}, credit_balance, 'e2e:' || gen_random_uuid() FROM c`);
}

/** Cấp lượt AI chấm viết cho trung tâm mới (chưa có dòng số dư), để e2e chấm nháp mà không đi qua mua gói. */
export function grantWritingRuns(slug: string, runs: number): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !Number.isInteger(runs) || runs <= 0) throw new Error('slug hoặc runs lạ');
  sql(`INSERT INTO quota_ai_balances (center_id, writing_runs) SELECT id, ${runs} FROM centers WHERE slug = '${slug}'`);
}

/** Đặt hạn của mọi khoá học sinh đang có ở trung tâm này thành `days` ngày nữa (thử luật gia hạn: chỉ mở trong 7 ngày cuối). */
export function setAccessEndInDays(slug: string, days: number): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !Number.isInteger(days)) throw new Error('slug hoặc days lạ');
  sql(`UPDATE enrollments SET access_end = now() + interval '${days} days' WHERE center_id = (SELECT id FROM centers WHERE slug = '${slug}')`);
}

/**
 * OTP mới nhất gửi tới email của học sinh (dev: email không gửi đi, mã nằm mã hoá trong hàng đợi). Test gọi ngay sau khi
 * bấm "Gửi mã", lúc request có thể chưa ghi xong hàng đợi: thử lại tới 10 giây thay vì đọc một lần (lỗi chập chờn trước đây).
 */
export function latestOtp(email: string, template: 'student-otp' | 'parent-pin-otp' | 'parent-email-otp' | 'child-password-otp' = 'student-otp'): string {
  if (!/^[a-z0-9@.+-]+$/.test(email)) throw new Error('email lạ');
  const deadline = Date.now() + 10_000;
  for (;;) {
    const code = sql(`SELECT payload->>'code' FROM email_outbox WHERE to_email = '${email}' AND template = '${template}' ORDER BY created_at DESC LIMIT 1`);
    if (code) return decryptParam(code, 'code');
    if (Date.now() > deadline) throw new Error(`Không có OTP cho ${email}`);
    Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, 250);
  }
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
 * Đưa trung tâm vào cảnh job mức nạp tối thiểu đã khoá tạo mã (job chỉ chạy 02:15): tạo từ `daysAgo` ngày trước, chưa
 * nạp gì, cờ MIN_TOPUP. Mặc định 70 ngày: với mức 50 credit/tháng và 30 ngày chờ, kỳ đầu đã quá hạn và còn thiếu 50.
 */
export function blockForMinTopup(slug: string, daysAgo = 70): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !Number.isInteger(daysAgo) || daysAgo <= 0) throw new Error('slug hoặc số ngày lạ');
  sql(`UPDATE centers SET created_at = now() - make_interval(days => ${daysAgo}), code_issuing_blocked = true,
              code_issuing_blocked_reason = 'MIN_TOPUP' WHERE slug = '${slug}'`);
}

/** Miễn mức nạp tối thiểu (dọn sau test): trung tâm e2e cũ không chen vào danh sách "sắp quá hạn" của lượt sau. */
export function exemptFromMinTopup(slug: string): void {
  if (!/^[a-z0-9-]+$/.test(slug)) throw new Error('slug lạ');
  sql(`UPDATE centers SET min_topup_exempt = true WHERE slug = '${slug}'`);
}

/** Một đơn nạp đang chờ thanh toán của trung tâm (người tạo là chủ trung tâm), như khách bỏ dở trên trang VNPAY. */
export function pendingTopup(slug: string, credits: number): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !Number.isInteger(credits) || credits <= 0) throw new Error('slug hoặc credits lạ');
  sql(`INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, status, created_by, expires_at)
       SELECT gen_random_uuid(), c.id, gen_random_uuid(), ${credits}, ${credits * 1000}, 'PENDING', m.staff_user_id,
              now() + interval '15 minutes'
         FROM centers c JOIN center_members m ON m.center_id = c.id AND m.role = 'OWNER'
        WHERE c.slug = '${slug}'`);
}

/** Một khoá nháp của trung tâm (người tạo là chủ trung tâm), cho kịch bản Moov admin gỡ nội dung. */
export function draftCourse(slug: string, title: string): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !/^[\p{L}\d .-]+$/u.test(title)) throw new Error('slug hoặc tên lạ');
  sql(`INSERT INTO courses (center_id, title, created_by)
       SELECT c.id, '${title}', m.staff_user_id
         FROM centers c JOIN center_members m ON m.center_id = c.id AND m.role = 'OWNER'
        WHERE c.slug = '${slug}'`);
}

/**
 * Chèn một thông báo trong app cho học sinh có email này ở trung tâm `slug` (các job tạo thông báo chạy theo lịch 15 phút đến hằng
 * ngày, test không đợi được). `params` là JSON thật của loại đó (xem `NewContentNotifier`, `RankUpNotifier`, `EnrollmentExpiryReminder`).
 * Email học sinh mã hoá trong DB nên tìm theo học sinh có hồ sơ ở trung tâm (e2e chỉ có một học sinh mỗi trung tâm).
 */
export function addNotification(slug: string, kind: 'CONTENT_NEW' | 'RANK_UP' | 'COURSE_EXPIRING', params: string): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !/^[A-Z_]+$/.test(kind) || !/^[\w\s{}[\]":,.-]+$/.test(params)) throw new Error('slug, loại hoặc params lạ');
  sql(`INSERT INTO student_notifications (student_id, center_id, kind, params, dedupe_key)
       SELECT p.student_id, c.id, '${kind}', '${params}'::jsonb, 'e2e:' || gen_random_uuid()
         FROM student_center_profiles p JOIN centers c ON c.id = p.center_id WHERE c.slug = '${slug}'`);
}

/**
 * Cấp Kim cương cho học sinh có hồ sơ ở trung tâm `slug` (e2e chỉ có một học sinh mỗi trung tâm): một dòng sổ ADJUST có `balance_after`
 * cùng ví, như đường chỉnh tay của Moov (không đi qua cổng thanh toán).
 */
export function grantAiCredit(slug: string, credits: number): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !Number.isInteger(credits) || credits <= 0) throw new Error('slug hoặc credits lạ');
  // Ví Kim cương là MỘT ví cho mỗi học sinh (V114): cộng vào student_ai_balances, dòng sổ có center_id là trung tâm `slug` (nơi phát sinh).
  sql(`WITH p AS (SELECT p.student_id, c.id AS center_id FROM student_center_profiles p JOIN centers c ON c.id = p.center_id WHERE c.slug = '${slug}'),
            w AS (INSERT INTO student_ai_balances (student_id, balance) SELECT student_id, ${credits} FROM p
                  ON CONFLICT (student_id) DO UPDATE SET balance = student_ai_balances.balance + ${credits} RETURNING student_id, balance)
       INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, idempotency_key)
       SELECT w.student_id, p.center_id, 'ADJUST', ${credits}, w.balance, 'e2e:' || gen_random_uuid() FROM w JOIN p ON p.student_id = w.student_id`);
}

/** Mô phỏng quyền học cũ từng kèm AI Buddy ở trung tâm `slug`, trần ngày cũ `cap`. e2e chỉ có một học sinh mỗi trung tâm. */
export function includeBuddy(slug: string, cap: number | null): void {
  if (!/^[a-z0-9-]+$/.test(slug) || (cap !== null && (!Number.isInteger(cap) || cap < 1 || cap > 500))) throw new Error('slug hoặc cap lạ');
  sql(`UPDATE enrollments SET ai_buddy_included = true, ai_buddy_daily_cap = ${cap ?? 'NULL'} WHERE center_id = (SELECT id FROM centers WHERE slug = '${slug}')`);
}

/** Đặt tổng XP của học sinh ở trung tâm `slug` (cấp là hàm của XP; cửa hàng khoá món theo cấp, V79). Học sinh phải đã có dòng thống kê (đã làm một bài). */
export function setStudentXp(slug: string, xp: number): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !Number.isInteger(xp) || xp < 0) throw new Error('slug hoặc xp lạ');
  sql(`UPDATE student_stats s SET xp_total = ${xp} FROM centers c WHERE c.id = s.center_id AND c.slug = '${slug}'`);
}

/** Đáp án đúng của từng câu một trận Đấu trường (chỉ số lựa chọn 0 đến 3 trong danh sách đã xáo, đúng với `optionId` mà màn trận gửi lên). */
export function arenaCorrectOptions(matchId: string): number[] {
  if (!/^[0-9a-f-]{36}$/.test(matchId)) throw new Error('id trận lạ');
  return sql(`SELECT q.correct FROM arena_matches m, jsonb_to_recordset(m.questions) AS q(correct int) WHERE m.id = '${matchId}'`)
    .split('\n')
    .filter(Boolean)
    .map(Number);
}

/**
 * Thế giới riêng ĐÃ xuất bản của trung tâm `slug`, gắn vào khoá `courseId` (W2: chưa có endpoint soạn, nên e2e dựng thẳng bằng SQL; từ W3 dùng api). Cảnh phải là JSON đã đúng luật
 * `WorldScenes`; khoá phải xuất bản lại để snapshot ghi `customWorldId`. Trả id thế giới.
 */
export function attachPublishedWorld(slug: string, courseId: string, baseWorld: string, name: string, scene: unknown): string {
  const json = JSON.stringify(scene);
  if (!/^[a-z0-9-]+$/.test(slug) || !/^[0-9a-f-]{36}$/.test(courseId) || !/^[a-z]+$/.test(baseWorld) || !/^[\p{L}\d .-]+$/u.test(name) || json.includes("'")) throw new Error('đầu vào lạ');
  const id = sql(`INSERT INTO center_worlds (center_id, base_world, name, draft_scene, published_scene, published_version, published_at)
                  SELECT c.id, '${baseWorld}', '${name}', '${json}'::jsonb, '${json}'::jsonb, 1, now() FROM centers c WHERE c.slug = '${slug}' RETURNING id`).split('\n')[0];
  sql(`UPDATE courses SET custom_world_id = '${id}', world = '${baseWorld}' WHERE id = '${courseId}'`);
  return id;
}

/** Mã giảm giá của Moov (nạp code hay Kim cương), giảm `percent`%, mỗi người mua một lượt. Màn tạo mã của Moov đã có e2e riêng. */
export function moovPromo(scope: 'CENTER_CREDIT' | 'STUDENT_AI', code: string, percent: number): void {
  if (!/^[A-Z0-9-]{4,24}$/.test(code) || !Number.isInteger(percent) || percent < 1 || percent > 90) throw new Error('mã hoặc phần trăm lạ');
  sql(`INSERT INTO promo_codes (scope, code, discount_type, percent, created_by)
       SELECT '${scope}', '${code}', 'PERCENT', ${percent}, id FROM staff_users ORDER BY created_at LIMIT 1`);
}

/** Cho lượt giữ mã của đơn hết hạn ngay (chuyển khoản giữ một giờ, test không đợi được). */
export function lapsePromoHold(orderId: string): void {
  if (!/^[0-9a-f-]{36}$/.test(orderId)) throw new Error('id đơn lạ');
  sql(`UPDATE promo_redemptions SET held_until = now() - interval '1 minute' WHERE order_id = '${orderId}'`);
}

/** Đổi giá VND của một gói ngay trong DB (người bán sửa giá lúc người mua đang mở trang). */
export function setShopPrice(slug: string, sku: string, priceVnd: number): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !/^[A-Za-z0-9-]+$/.test(sku) || !Number.isInteger(priceVnd) || priceVnd <= 0) throw new Error('slug, sku hoặc giá lạ');
  sql(`UPDATE course_products SET price_vnd = ${priceVnd} WHERE sku = '${sku}' AND center_id = (SELECT id FROM centers WHERE slug = '${slug}')`);
}

/** Nước thanh toán của trung tâm (ngoài `VN` là trả USD). */
export function setBillingCountry(slug: string, country: string): void {
  if (!/^[a-z0-9-]+$/.test(slug) || !/^[A-Z]{2}$/.test(country)) throw new Error('slug hoặc nước lạ');
  sql(`UPDATE centers SET billing_country = '${country}' WHERE slug = '${slug}'`);
}

/**
 * Ghi thẳng một dòng vào hộp thư của nhân sự (V184), cho các loại thông báo mà e2e không dựng được bằng sự kiện thật. `slug` null là hộp thư
 * khu Moov admin. `minutesAgo` xếp thứ tự dòng (trang xếp theo `updated_at`).
 */
export function addStaffNotice(
  slug: string | null,
  email: string,
  kind: string,
  params: Record<string, unknown> = {},
  { count = 1, ownerOnly = false, minutesAgo = 0 }: { count?: number; ownerOnly?: boolean; minutesAgo?: number } = {},
): void {
  if ((slug !== null && !/^[a-z0-9-]+$/.test(slug)) || !/^[a-z0-9@.+-]+$/.test(email) || !/^[A-Z_]+$/.test(kind)) throw new Error('slug, email hoặc kind lạ');
  if (!Number.isInteger(count) || !Number.isInteger(minutesAgo)) throw new Error('count hoặc minutesAgo lạ');
  const center = slug === null ? 'NULL' : `(SELECT id FROM centers WHERE slug = '${slug}')`;
  const json = JSON.stringify(params).replaceAll("'", "''");
  const inserted = sql(`INSERT INTO staff_notifications (staff_user_id, area, center_id, kind, params, dedupe_key, count, owner_only, created_at, updated_at)
       SELECT id, '${slug === null ? 'MOOV' : 'CENTER'}', ${center}, '${kind}', '${json}'::jsonb, 'e2e:' || gen_random_uuid(), ${count}, ${ownerOnly},
              now() - interval '${minutesAgo} minutes', now() - interval '${minutesAgo} minutes'
       FROM staff_users WHERE email = '${email}' RETURNING id`);
  if (!inserted) throw new Error(`Không có tài khoản nhân sự ${email}`);
}

/**
 * Giữ khoá dòng học sinh trong một transaction riêng, để một request ghi vào em đó (đổi mật khẩu) đứng đợi ở server: câu trả lời của nó về muộn thật, qua đúng đường của trình
 * duyệt (kể cả cookie), không phải giả bằng `page.route`. Gọi hàm trả về để nhả khoá.
 */
export async function lockStudent(studentId: string): Promise<() => Promise<void>> {
  if (!/^[0-9a-f-]{36}$/.test(studentId)) throw new Error('id lạ');
  const psql = spawn('docker', ['exec', '-i', CONTAINER, 'psql', '-U', 'moovapp', '-d', 'moovapp', '-At'], { stdio: ['pipe', 'pipe', 'inherit'] });
  const ended = new Promise<void>((resolve) => psql.on('exit', () => resolve()));
  const locked = new Promise<void>((resolve, reject) => {
    psql.stdout.on('data', (chunk: Buffer) => {
      if (chunk.toString().includes('locked')) resolve();
    });
    void ended.then(() => reject(new Error('psql thoát trước khi khoá được')));
  });
  psql.stdin.write(`BEGIN;\nSELECT id FROM students WHERE id = '${studentId}' FOR UPDATE;\nSELECT 'locked';\n`);
  await locked;
  return async () => {
    psql.stdin.end('COMMIT;\n');
    await ended;
  };
}

/** Số câu đang đứng đợi khoá trong DB. */
export function waitingOnLock(): number {
  return Number(sql(`SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'`));
}

/** Em còn phải đổi mật khẩu tạm không. */
export function mustChangePassword(studentId: string): boolean {
  if (!/^[0-9a-f-]{36}$/.test(studentId)) throw new Error('id lạ');
  return sql(`SELECT must_change FROM student_logins WHERE student_id = '${studentId}'`) === 't';
}
