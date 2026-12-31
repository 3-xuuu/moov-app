package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.StudentLogins;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Tên đăng nhập và mật khẩu của bé (Nhóm 19): bảng {@code student_logins}, cột {@code students.username_*}, và cổng chống dò mật khẩu.
 *
 * <p>Mật khẩu chỉ 6 số nên mọi lượt thử được ĐẾM trước khi so (một câu UPSERT nguyên tử của {@link RateLimiter}, ngoài transaction), đúng thì trả lượt. Bộ đếm theo TÊN, áp dụng y hệt cho tên không
 * có thật: không nơi nào phân biệt được tên nào có tài khoản. Khoá đếm kèm mốc đặt mật khẩu, nên đặt mật khẩu mới là vào lại được ngay. Trần theo IP thì chỉ hỏi trước, sai mới đếm (như kích hoạt
 * mã): cả lớp chung một router cùng đăng nhập đúng không khoá nhau.</p>
 */
@Service
class ChildLogins implements StudentLogins {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration DAY = Duration.ofDays(1);
    private static final Duration QUARTER_HOUR = Duration.ofMinutes(15);

    private record Stored(UUID studentId, boolean disabled, String hash, String version) {
    }

    /** @param version mốc đặt mật khẩu vừa so: nơi cấp phiên hay ghi mật khẩu phải kiểm lại bằng {@link #lockUnchanged} */
    record Verified(UUID studentId, boolean disabled, String version) {
    }

    private final JdbcClient jdbc;
    private final PiiCipher pii;
    private final PlatformSettings settings;
    private final RateLimiter limiter;

    ChildLogins(JdbcClient jdbc, PiiCipher pii, PlatformSettings settings, RateLimiter limiter) {
        this.jdbc = jdbc;
        this.pii = pii;
        this.settings = settings;
        this.limiter = limiter;
    }

    /** Blind index của tên đã chuẩn hoá. */
    String index(String username) {
        return pii.blindIndex(StudentAccounts.USERNAME_CONTEXT, ChildLoginPolicy.normalize(username));
    }

    // ── Kiểm mật khẩu ─────────────────────────────────────────────────────────

    /**
     * So mật khẩu, có đếm. Trả cả cờ khoá hồ sơ: người gọi chỉ nói "tài khoản bị khoá" SAU khi mật khẩu đúng.
     *
     * @throws ApiException 400 {@code LOGIN_INVALID} (sai tên hay sai mật khẩu), 429 {@code LOGIN_LOCKED}, 409 {@code LOGIN_RESET_REQUIRED}
     */
    Verified verifyPassword(String username, String password, String clientIp) {
        String idx = index(username);
        Optional<Stored> stored = jdbc.sql("""
                        SELECT s.id, s.disabled_at IS NOT NULL AS disabled, l.password_hash, l.password_set_at
                          FROM students s JOIN student_logins l ON l.student_id = s.id
                         WHERE s.username_idx = :idx""")
                .param("idx", idx)
                .query((rs, i) -> new Stored(rs.getObject("id", UUID.class), rs.getBoolean("disabled"), rs.getString("password_hash"), version(rs)))
                .optional();
        String counter = idx + ":" + stored.map(Stored::version).orElse("0");
        String failKey = "child-login-fail:" + counter;
        String lockKey = "child-login-lock:" + counter;
        String dayKey = "child-login-day:" + counter;
        String ipKey = RateLimiter.key("child-login-fail:ip", clientIp);
        int maxFailures = settings.getInt("child_login.max_failures");
        int maxPerDay = settings.getInt("child_login.max_failures_per_day");
        Duration lock = Duration.ofMinutes(settings.getInt("child_login.lock_minutes"));

        if (limiter.isExceeded(dayKey, maxPerDay, DAY)) {
            throw resetRequired();
        }
        if (limiter.isExceeded(lockKey, 1, lock)) {
            throw locked();
        }
        // Theo IP chỉ hỏi trước, đếm sau khi sai: giữ chỗ ở đây thì cả lớp đăng nhập đúng cùng lúc qua một router có em bị khoá.
        int maxPerIp = settings.getInt("child_login.ip_failures_per_quarter_hour");
        if (limiter.isExceeded(ipKey, maxPerIp, QUARTER_HOUR)) {
            throw locked();
        }
        // Theo tên thì giữ chỗ TRƯỚC khi so: 200 request song song không cùng lọt.
        if (!limiter.tryAcquire(failKey, maxFailures, lock)) {
            throw locked();
        }
        if (!limiter.tryAcquire(dayKey, maxPerDay, DAY)) {
            limiter.release(failKey);
            throw resetRequired();
        }
        // Tên không có thật vẫn băm và so (với một chuỗi không thể khớp) để thời gian trả lời không khác.
        UUID subject = stored.map(Stored::studentId).orElseGet(() -> new UUID(0, 0));
        String expected = stored.map(Stored::hash).orElse("");
        boolean matches = MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), hash(subject, password).getBytes(StandardCharsets.UTF_8));
        if (matches) {
            limiter.release(failKey);
            limiter.release(dayKey);
            Stored account = stored.orElseThrow();
            return new Verified(subject, account.disabled(), account.version());
        }
        limiter.tryAcquire(ipKey, maxPerIp, QUARTER_HOUR);
        // Đủ số lần sai: khoá trọn lock_minutes tính từ lần sai này, không phải từ lần sai đầu của cửa sổ.
        if (limiter.used(failKey, lock) >= maxFailures) {
            limiter.tryAcquire(lockKey, 1, lock);
        }
        throw invalid();
    }

    private static String version(ResultSet rs) throws SQLException {
        return rs.getObject("password_set_at", OffsetDateTime.class).toInstant().toString();
    }

    /** Mốc đặt mật khẩu hiện tại; rỗng nếu chưa bật (hay vừa bị tắt) đăng nhập bằng tên. */
    Optional<String> version(UUID studentId) {
        return jdbc.sql("SELECT password_set_at FROM student_logins WHERE student_id = :id").param("id", studentId)
                .query((rs, i) -> version(rs)).optional();
    }

    /**
     * Khoá dòng học sinh tới hết transaction. Mọi nơi thu hồi phiên hay đổi mật khẩu khoá dòng này TRƯỚC khi đụng dòng token, cùng thứ tự với {@code StudentSessions#rotate}: không khoá chéo, không
     * phiên nào lọt khỏi lượt thu hồi.
     *
     * @return false nếu hồ sơ đã khoá
     */
    @Transactional(propagation = Propagation.MANDATORY)
    boolean lock(UUID studentId) {
        return jdbc.sql("SELECT disabled_at IS NULL FROM students WHERE id = :id FOR UPDATE").param("id", studentId).query(Boolean.class).single();
    }

    /**
     * Mật khẩu được so ngoài transaction: trước khi ghi hay cấp phiên, khoá dòng rồi kiểm nó chưa bị giáo viên hay phụ huynh đặt lại, nếu không người biết mật khẩu cũ chen vào đúng lúc vẫn ghi đè
     * được hay nhận được phiên.
     *
     * @throws ApiException 400 {@code LOGIN_INVALID}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void lockUnchanged(UUID studentId, String version) {
        lock(studentId);
        // Câu riêng SAU câu khoá: ở READ COMMITTED mới thấy được thay đổi vừa commit của bên giữ khoá trước.
        if (!version(studentId).map(version::equals).orElse(false)) {
            throw invalid();
        }
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "LOGIN_INVALID", "Tên đăng nhập hoặc mật khẩu không đúng.");
    }

    private static ApiException locked() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_LOCKED", "Nhập sai quá nhiều lần, hãy thử lại sau ít phút.");
    }

    private static ApiException resetRequired() {
        return new ApiException(HttpStatus.CONFLICT, "LOGIN_RESET_REQUIRED", "Nhập sai quá nhiều lần hôm nay, hãy đặt lại mật khẩu.");
    }

    static ApiException usernameTaken() {
        return new ApiException(HttpStatus.CONFLICT, "USERNAME_TAKEN", "Tên đăng nhập này đã có người dùng.");
    }

    /** Trần số lần trùng tên theo IP, xem {@code StudentSignIn#limitTakenUsernames}. */
    <T> T limitTaken(String clientIp, Supplier<T> action) {
        String key = RateLimiter.key("child-username-taken:ip", clientIp);
        int max = settings.getInt("child_login.signup_taken_per_ip_per_hour");
        Duration window = Duration.ofHours(1);
        if (limiter.isExceeded(key, max, window)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Thao tác quá nhiều lần, hãy thử lại sau.");
        }
        try {
            return action.get();
        } catch (ApiException e) {
            if ("USERNAME_TAKEN".equals(e.code())) {
                limiter.tryAcquire(key, max, window);
            }
            throw e;
        }
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    Optional<String> usernameOf(UUID studentId) {
        return Optional.ofNullable(usernames(Set.of(studentId)).get(studentId));
    }

    Map<UUID, String> usernames(Collection<UUID> studentIds) {
        Map<UUID, String> usernames = new HashMap<>();
        if (studentIds.isEmpty()) {
            return usernames;
        }
        jdbc.sql("SELECT id, username_enc FROM students WHERE id IN (:ids) AND username_enc IS NOT NULL").param("ids", studentIds)
                .query((rs, i) -> usernames.put(rs.getObject("id", UUID.class), pii.decrypt(StudentAccounts.USERNAME_CONTEXT, rs.getBytes("username_enc"))))
                .list();
        return usernames;
    }

    /** Có email bố mẹ: của chính hồ sơ hay của gia đình (hồ sơ con thêm sau). */
    boolean hasParentEmail(UUID studentId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM students s LEFT JOIN family_accounts f ON f.id = s.family_id WHERE s.id = :id AND COALESCE(s.email_enc, f.email_enc) IS NOT NULL)")
                .param("id", studentId).query(Boolean.class).single();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> resettableBy(UUID centerId, Collection<UUID> studentIds) {
        if (studentIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT s.id FROM students s JOIN student_logins l ON l.student_id = s.id LEFT JOIN family_accounts f ON f.id = s.family_id
                         WHERE s.id IN (:ids) AND l.created_center_id = :center AND COALESCE(s.email_enc, f.email_enc) IS NULL""")
                .param("ids", studentIds).param("center", centerId).query(UUID.class).list());
    }

    // ── Ghi ───────────────────────────────────────────────────────────────────

    /** Tài khoản mới chỉ có tên đăng nhập. Hai request cùng tên: bên sau đợi bên trước commit rồi nhận {@code USERNAME_TAKEN}. */
    @Transactional(propagation = Propagation.MANDATORY)
    UUID create(String username, String password, String locale, UUID centerId) {
        String name = ChildLoginPolicy.normalize(username);
        UUID id = jdbc.sql("""
                        INSERT INTO students (username_enc, username_idx, locale) VALUES (:enc, :idx, :locale)
                        ON CONFLICT (username_idx) DO NOTHING RETURNING id""")
                .param("enc", pii.encrypt(StudentAccounts.USERNAME_CONTEXT, name)).param("idx", index(name)).param("locale", locale)
                .query(UUID.class).optional().orElseThrow(ChildLogins::usernameTaken);
        jdbc.sql("INSERT INTO student_logins (student_id, password_hash, created_center_id) VALUES (:id, :hash, :center)")
                .param("id", id).param("hash", hash(id, password)).param("center", centerId).update();
        return id;
    }

    /** Đặt tên cho hồ sơ có sẵn. Trùng tên thì DB ném {@code DuplicateKeyException}: người gọi đổi thành {@code USERNAME_TAKEN}. */
    @Transactional(propagation = Propagation.MANDATORY)
    void rename(UUID studentId, String username) {
        String name = ChildLoginPolicy.normalize(username);
        jdbc.sql("UPDATE students SET username_enc = :enc, username_idx = :idx, updated_at = now() WHERE id = :id")
                .param("enc", pii.encrypt(StudentAccounts.USERNAME_CONTEXT, name)).param("idx", index(name)).param("id", studentId).update();
    }

    /** {@code created_center_id} giữ nguyên khi đổi mật khẩu; dòng mới (phụ huynh tạo) để trống. */
    @Transactional(propagation = Propagation.MANDATORY)
    void savePassword(UUID studentId, String password, boolean mustChange) {
        jdbc.sql("""
                        INSERT INTO student_logins (student_id, password_hash, must_change) VALUES (:id, :hash, :must)
                        ON CONFLICT (student_id) DO UPDATE SET password_hash = EXCLUDED.password_hash, must_change = EXCLUDED.must_change, password_set_at = now()""")
                .param("id", studentId).param("hash", hash(studentId, password)).param("must", mustChange).update();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void remove(UUID studentId) {
        jdbc.sql("DELETE FROM student_logins WHERE student_id = :id").param("id", studentId).update();
        jdbc.sql("UPDATE students SET username_enc = NULL, username_idx = NULL, updated_at = now() WHERE id = :id").param("id", studentId).update();
    }

    /**
     * Thu hồi mọi phiên của bé; người gọi đã {@link #lock} dòng học sinh. Phiên đang thực hiện việc đổi được giữ bằng cách người gọi cấp phiên học mới trong CÙNG transaction (cookie refresh chỉ đi kèm
     * /api/student/auth nên không biết được family hiện tại), còn phiên phụ huynh đang dùng thì chừa theo hash của nó.
     *
     * @param keepParentTokenHash hash của phiên phụ huynh đang thực hiện việc đổi; rỗng thì thu hồi hết
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void revokeSessions(UUID studentId, Optional<String> keepParentTokenHash) {
        jdbc.sql("UPDATE student_refresh_tokens SET revoked_at = now() WHERE student_id = :id AND revoked_at IS NULL").param("id", studentId).update();
        jdbc.sql("UPDATE parent_mode_sessions SET revoked_at = now() WHERE student_id = :id AND revoked_at IS NULL AND token_hash <> :keep")
                .param("id", studentId).param("keep", keepParentTokenHash.orElse("")).update();
    }

    /** Mật khẩu tạm cho giáo viên đọc cho bé. */
    String randomPassword() {
        String password;
        do {
            password = "%06d".formatted(RANDOM.nextInt(1_000_000));
        } while (!ChildLoginPolicy.isStrongPassword(password));
        return password;
    }

    private String hash(UUID studentId, String password) {
        return pii.otpHash("child-password:" + studentId, password);
    }
}
