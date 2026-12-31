package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.ParentMode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * PIN phụ huynh và phiên chế độ phụ huynh (plan GĐ2 B16).
 *
 * <ul>
 *   <li><b>PIN</b>: 4 số, chỉ lưu HMAC có khoá của server ({@link PiiCipher#otpHash}, tách miền bằng tiền tố {@code parent-pin:<học sinh>}). Từ chối
 *       PIN yếu ({@link PinPolicy}). Đặt và đặt lại đều cần OTP gửi tới email tài khoản.</li>
 *   <li><b>Chống dò</b>: mỗi lượt thử được ĐẾM trước khi so, bằng một câu UPDATE có điều kiện (như OTP): thử song song không lọt giới hạn. Sai
 *       {@code parent.pin_lock_failures} lần liên tiếp thì khoá {@code parent.pin_lock_minutes} phút; sai quá {@code parent.pin_max_failures}
 *       lần trong ngày thì chỉ OTP mới mở lại được.</li>
 *   <li><b>Phiên</b>: dòng {@code parent_mode_sessions} (DB lưu SHA-256 của token) gắn học sinh và máy ({@code moov_dv}); cookie {@code moov_pm}.
 *       Đổi PIN hay bấm Khoá thì thu hồi.</li>
 * </ul>
 */
@Service
class ParentPinService implements ParentMode {

    /** Ngày của bộ đếm sai trong ngày: giờ Việt Nam, như các job khác (không phụ thuộc múi giờ của DB). */
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    record ParentPinStatus(boolean hasPin, boolean unlocked, Instant lockedUntil, boolean resetRequired, String emailHint) {
    }

    record Unlocked(String token, Duration ttl, Instant expiresAt) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PiiCipher pii;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final OtpService otp;
    private final StudentAccounts accounts;
    private final CurrentStudent currentStudent;
    private final StudentCookies cookies;
    private final EmailOutbox outbox;

    ParentPinService(JdbcClient jdbc, TransactionTemplate tx, PiiCipher pii, PlatformSettings settings, RateLimiter limiter, OtpService otp,
                     StudentAccounts accounts, CurrentStudent currentStudent, StudentCookies cookies, EmailOutbox outbox) {
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.tx = tx;
        this.pii = pii;
        this.settings = settings;
        this.limiter = limiter;
        this.otp = otp;
        this.accounts = accounts;
        this.currentStudent = currentStudent;
        this.cookies = cookies;
    }

    // ── Trạng thái ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    ParentPinStatus status(UUID studentId, HttpServletRequest request) {
        record Row(Instant lockedUntil, boolean resetRequired) {
        }
        Optional<Row> row = jdbc.sql("SELECT locked_until, reset_required FROM student_parent_pins WHERE student_id = :id").param("id", pinOwner(studentId))
                .query((rs, i) -> new Row(instant(rs.getObject("locked_until", OffsetDateTime.class)), rs.getBoolean("reset_required"))).optional();
        Instant locked = row.map(Row::lockedUntil).filter(t -> t.isAfter(Instant.now())).orElse(null);
        String hint = accounts.emailOf(studentId).map(Identifier::masked).orElse(null);
        return new ParentPinStatus(row.isPresent(), isUnlocked(studentId, request), locked, row.map(Row::resetRequired).orElse(false), hint);
    }

    // ── Đặt và đặt lại PIN ────────────────────────────────────────────────────

    /**
     * Gửi OTP đặt PIN tới email tài khoản (cùng đường cho đặt lần đầu và đặt lại).
     *
     * @throws ApiException 409 {@code NO_EMAIL} tài khoản chỉ có SĐT (cũ), không có nơi gửi OTP
     */
    OtpService.Sent requestOtp(UUID studentId, String locale, String clientIp) {
        Identifier email = accounts.emailOf(studentId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_EMAIL", "Tài khoản chưa có email để gửi mã xác minh."));
        return otp.request(OtpService.Purpose.PARENT_PIN, email, locale, clientIp);
    }

    /**
     * Đặt (hoặc đặt lại) PIN sau khi xác minh OTP. Kiểm tra PIN TRƯỚC khi đụng OTP: PIN yếu không đốt mã. Thành công thì xoá khoá và bộ đếm sai, thu
     * hồi mọi phiên phụ huynh của em.
     *
     * @throws ApiException 400 {@code PIN_WEAK}, 400 {@code PIN_INVALID_FORMAT}, 400 {@code OTP_*}
     */
    void setPin(UUID studentId, String code, String pin, String clientIp) {
        if (!PinPolicy.isFormatValid(pin)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PIN_INVALID_FORMAT", "PIN gồm đúng 4 chữ số.");
        }
        if (PinPolicy.isWeak(pin)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PIN_WEAK", "PIN quá dễ đoán, hãy chọn số khác.");
        }
        Identifier email = accounts.emailOf(studentId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_EMAIL", "Tài khoản chưa có email để gửi mã xác minh."));
        otp.verify(OtpService.Purpose.PARENT_PIN, email, code, clientIp);
        String locale = accounts.require(studentId).locale();
        // PIN là của CẢ NHÀ: lưu ở hồ sơ chủ của gia đình (gia đình một con thì chính em), nên đặt từ hồ sơ nào cũng đổi PIN chung.
        UUID owner = pinOwner(studentId);
        tx.executeWithoutResult(status -> {
            jdbc.sql("""
                            INSERT INTO student_parent_pins (student_id, pin_hash) VALUES (:id, :hash)
                            ON CONFLICT (student_id) DO UPDATE SET pin_hash = EXCLUDED.pin_hash, failed_streak = 0, locked_until = NULL, day_fails = 0,
                                                                   day_fails_on = NULL, reset_required = false, updated_at = now()""")
                    .param("id", owner).param("hash", hash(owner, pin)).update();
            revokeAll(studentId);
            // Báo cho chủ email: PIN vừa đổi. Nếu không phải họ làm (ví dụ con đọc được hộp thư) thì ít nhất họ biết.
            outbox.enqueue(email.value(), EmailOutbox.PARENT_PIN_CHANGED_TEMPLATE, locale, EmailOutbox.branded(Map.of(), otp.hidesMoovBadge()));
        });
    }

    // ── Mở khoá và khoá ───────────────────────────────────────────────────────

    /**
     * Mở khoá bằng PIN. Lượt thử được đếm bằng một câu UPDATE có điều kiện TRƯỚC khi so, trong transaction riêng (lỗi ném ra sau không rollback bộ
     * đếm). Đúng thì xoá bộ đếm sai liên tiếp và tạo phiên.
     *
     * @throws ApiException 409 {@code PIN_NOT_SET}, 409 {@code PIN_RESET_REQUIRED}, 429 {@code PIN_LOCKED}, 400 {@code PIN_INVALID}
     */
    Unlocked unlock(UUID studentId, UUID deviceUid, String pin, String clientIp) {
        if (!PinPolicy.isFormatValid(pin)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PIN_INVALID_FORMAT", "PIN gồm đúng 4 chữ số.");
        }
        // Chặn quét nhiều tài khoản từ một IP, ngoài bộ đếm theo từng tài khoản.
        limiter.check(RateLimiter.key("parent-unlock:ip", clientIp), settings.getInt("student.otp_verify_per_ip_per_quarter_hour"), Duration.ofMinutes(15));
        if (!jdbc.sql("SELECT EXISTS (SELECT 1 FROM devices WHERE student_id = :id AND device_uid = :device AND removed_at IS NULL)")
                .param("id", studentId).param("device", deviceUid).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "DEVICE_NOT_REGISTERED", "Thiết bị này chưa được đăng ký.");
        }
        verifyPinOf(pinOwner(studentId), pin);
        Duration ttl = Duration.ofMinutes(settings.getInt("parent.session_minutes"));
        String token = TokenCodec.newRawToken();
        tx.executeWithoutResult(status -> {
            // Khoá dòng students TRƯỚC dòng phiên, cùng thứ tự với nơi thu hồi phiên của bé (đổi mật khẩu, khoá hồ sơ): câu INSERT dưới cần dòng students, để sau thì hai bên khoá chéo.
            jdbc.sql("SELECT id FROM students WHERE id = :id FOR KEY SHARE").param("id", studentId).query(UUID.class).single();
            jdbc.sql("UPDATE parent_mode_sessions SET revoked_at = now() WHERE student_id = :id AND device_uid = :device AND revoked_at IS NULL")
                    .param("id", studentId).param("device", deviceUid).update();
            jdbc.sql("""
                            INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at)
                            VALUES (:id, :device, :hash, now() + make_interval(secs => CAST(:ttl AS double precision)))""")
                    .param("id", studentId).param("device", deviceUid).param("hash", TokenCodec.hash(token)).param("ttl", ttl.toSeconds()).update();
        });
        return new Unlocked(token, ttl, Instant.now().plus(ttl));
    }

    /**
     * Kiểm PIN của cả nhà để ĐỔI HỒ SƠ CON (không tạo phiên phụ huynh): cùng bộ đếm sai, khoá và hạn mức IP với {@link #unlock}, vì con đoán PIN qua đường đổi hồ sơ cũng phải bị chặn như qua đường mở khoá.
     *
     * @throws ApiException 400 {@code PIN_INVALID_FORMAT}, {@code PIN_INVALID}; 409 {@code PIN_NOT_SET}, {@code PIN_RESET_REQUIRED}; 429 {@code PIN_LOCKED}
     */
    void verifyFamilyPin(UUID familyId, String pin, String clientIp) {
        if (!PinPolicy.isFormatValid(pin)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PIN_INVALID_FORMAT", "PIN gồm đúng 4 chữ số.");
        }
        limiter.check(RateLimiter.key("parent-unlock:ip", clientIp), settings.getInt("student.otp_verify_per_ip_per_quarter_hour"), Duration.ofMinutes(15));
        UUID owner = jdbc.sql("SELECT owner_student_id FROM family_accounts WHERE id = :id").param("id", familyId).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PIN_NOT_SET", "Chưa đặt PIN phụ huynh."));
        verifyPinOf(owner, pin);
    }

    /**
     * Đếm một lượt thử PIN của {@code studentId} (hồ sơ GIỮ PIN) rồi so. Lượt thử được đếm bằng một câu UPDATE có điều kiện TRƯỚC khi so, trong transaction riêng (lỗi ném ra sau không rollback bộ
     * đếm). Đúng thì xoá bộ đếm sai liên tiếp.
     */
    private void verifyPinOf(UUID studentId, String pin) {
        int lockAfter = settings.getInt("parent.pin_lock_failures");
        int lockMinutes = settings.getInt("parent.pin_lock_minutes");
        int maxPerDay = settings.getInt("parent.pin_max_failures");

        record Attempt(String hash, int dayFails) {
        }
        // Lượt thứ lockAfter đặt KHOÁ ngay trong câu đếm (không đợi kết quả so): các lượt song song tới sau thấy khoá và bị từ chối, nên tối đa lockAfter lượt
        // được so. Khoá có mốc thời gian ngay từ đầu nên không có trạng thái "hết lượt mà không khoá" (hạ setting hay tiến trình chết giữa chừng đều không kẹt).
        Optional<Attempt> attempt = tx.execute(status -> jdbc.sql("""
                        UPDATE student_parent_pins SET
                               locked_until = CASE WHEN failed_streak + 1 >= :lockAfter THEN now() + make_interval(mins => :lockMinutes) ELSE locked_until END,
                               failed_streak = CASE WHEN failed_streak + 1 >= :lockAfter THEN 0 ELSE failed_streak + 1 END,
                               day_fails = CASE WHEN day_fails_on = :today THEN day_fails + 1 ELSE 1 END, day_fails_on = :today, updated_at = now()
                         WHERE student_id = :id AND NOT reset_required AND (locked_until IS NULL OR locked_until <= now())
                        RETURNING pin_hash, day_fails""")
                .param("id", studentId).param("today", LocalDate.now(ZONE)).param("lockAfter", lockAfter).param("lockMinutes", lockMinutes)
                .query((rs, i) -> new Attempt(rs.getString("pin_hash"), rs.getInt("day_fails"))).optional());
        if (attempt.isEmpty()) {
            throw refused(studentId);
        }
        String expected = attempt.get().hash();
        // So sánh thời gian không đổi: không lộ độ dài phần đúng của hash qua thời gian phản hồi.
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), hash(studentId, pin).getBytes(StandardCharsets.UTF_8))) {
            tx.executeWithoutResult(status -> jdbc.sql("UPDATE student_parent_pins SET reset_required = reset_required OR day_fails >= :maxPerDay WHERE student_id = :id")
                    .param("id", studentId).param("maxPerDay", maxPerDay).update());
            throw new ApiException(HttpStatus.BAD_REQUEST, "PIN_INVALID", "PIN không đúng.");
        }
        // Đúng thì bỏ lượt đã đếm và gỡ khoá do chính lượt này đặt (lượt thứ lockAfter mà đúng): lúc đó không lượt nào khác được đếm.
        tx.executeWithoutResult(status ->
                jdbc.sql("UPDATE student_parent_pins SET failed_streak = 0, locked_until = NULL, day_fails = GREATEST(day_fails - 1, 0) WHERE student_id = :id").param("id", studentId).update());
    }

    /** Khoá lại: thu hồi phiên của cookie này (cookie không có hay không khớp thì không làm gì). */
    @Transactional
    void lock(UUID studentId, HttpServletRequest request) {
        cookies.read(request, StudentCookies.PARENT).ifPresent(token ->
                jdbc.sql("UPDATE parent_mode_sessions SET revoked_at = now() WHERE student_id = :id AND token_hash = :hash AND revoked_at IS NULL")
                        .param("id", studentId).param("hash", TokenCodec.hash(token)).update());
    }

    // ── Cổng ──────────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public UUID requireUnlocked(HttpServletRequest request) {
        UUID studentId = currentStudent.requireId();
        if (!isUnlocked(studentId, request)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PARENT_LOCKED", "Hãy nhập PIN phụ huynh để tiếp tục.");
        }
        return studentId;
    }

    private boolean isUnlocked(UUID studentId, HttpServletRequest request) {
        Optional<String> token = cookies.read(request, StudentCookies.PARENT);
        Optional<UUID> device = cookies.readDevice(request);
        if (token.isEmpty() || device.isEmpty()) {
            return false;
        }
        // Máy phải còn đăng ký của em: máy đã bị xoá (em xoá hay trung tâm reset) không mở được chế độ phụ huynh kể cả khi còn phiên.
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM parent_mode_sessions s
                                         JOIN devices d ON d.student_id = s.student_id AND d.device_uid = s.device_uid AND d.removed_at IS NULL
                                        WHERE s.token_hash = :hash AND s.student_id = :id AND s.device_uid = :device AND s.revoked_at IS NULL AND s.expires_at > now())""")
                .param("hash", TokenCodec.hash(token.get())).param("id", studentId).param("device", device.get()).query(Boolean.class).single();
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    /** Lý do không đếm được lượt thử: chưa có PIN, phải đặt lại bằng OTP, hay đang bị khoá (kể cả vừa hết lượt do thử song song). */
    private ApiException refused(UUID studentId) {
        record Row(boolean reset, Instant lockedUntil) {
        }
        Optional<Row> row = jdbc.sql("SELECT reset_required, locked_until FROM student_parent_pins WHERE student_id = :id").param("id", studentId)
                .query((rs, i) -> new Row(rs.getBoolean("reset_required"), instant(rs.getObject("locked_until", OffsetDateTime.class)))).optional();
        if (row.isEmpty()) {
            return new ApiException(HttpStatus.CONFLICT, "PIN_NOT_SET", "Chưa đặt PIN phụ huynh.");
        }
        if (row.get().reset()) {
            return new ApiException(HttpStatus.CONFLICT, "PIN_RESET_REQUIRED", "Nhập sai quá nhiều lần hôm nay, hãy đặt lại PIN bằng mã OTP.");
        }
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "PIN_LOCKED", "Nhập sai nhiều lần, hãy thử lại sau ít phút.");
    }

    /** Hồ sơ GIỮ PIN của cả nhà: chủ của gia đình, hoặc chính em nếu chưa có gia đình. */
    private UUID pinOwner(UUID studentId) {
        return jdbc.sql("SELECT COALESCE(f.owner_student_id, s.id) FROM students s LEFT JOIN family_accounts f ON f.id = s.family_id WHERE s.id = :id")
                .param("id", studentId).query(UUID.class).optional().orElse(studentId);
    }

    /** Đổi PIN thu hồi phiên phụ huynh của MỌI hồ sơ trong nhà (PIN chung). */
    private void revokeAll(UUID studentId) {
        jdbc.sql("""
                        UPDATE parent_mode_sessions SET revoked_at = now()
                         WHERE revoked_at IS NULL
                           AND student_id IN (SELECT s2.id FROM students s1 JOIN students s2 ON s2.family_id = s1.family_id AND s1.family_id IS NOT NULL WHERE s1.id = :id
                                              UNION SELECT :id)""")
                .param("id", studentId).update();
    }

    private String hash(UUID studentId, String pin) {
        return pii.otpHash("parent-pin:" + studentId, pin);
    }

    private static Instant instant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }
}
