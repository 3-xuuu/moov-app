package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Đăng nhập bằng tên, quên và đổi mật khẩu, và phụ huynh quản lý đăng nhập của con (Nhóm 19). Không method nào bọc transaction quanh bộ đếm: lượt sai phải còn lại sau khi ném lỗi.
 */
@Service
class ChildPasswordService {

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PiiCipher pii;
    private final ChildLogins logins;
    private final ChildSignIn signIn;
    private final OtpService otp;
    private final FamilyService families;
    private final StudentCookies cookies;

    ChildPasswordService(JdbcClient jdbc, TransactionTemplate tx, PiiCipher pii, ChildLogins logins, ChildSignIn signIn, OtpService otp, FamilyService families,
                         StudentCookies cookies) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.pii = pii;
        this.logins = logins;
        this.signIn = signIn;
        this.otp = otp;
        this.families = families;
        this.cookies = cookies;
    }

    private record ResetTarget(UUID studentId, Identifier email) {
    }

    /** @return bé, sau khi mật khẩu đúng và hồ sơ không bị khoá; cấp phiên bằng {@link ChildSignIn#signIn(ChildLogins.Verified, HttpServletRequest, HttpServletResponse)} */
    ChildLogins.Verified login(String username, String password, String clientIp) {
        ChildLogins.Verified verified = logins.verifyPassword(username, password, clientIp);
        if (verified.disabled()) {
            throw ChildSignIn.disabled();
        }
        return verified;
    }

    /**
     * Gửi mã đặt lại mật khẩu tới email bố mẹ. Luôn trả như nhau: hạn mức tính theo TÊN trước khi tra, và tên lạ (hay bé chưa có email, hay đã khoá) vẫn sinh một lượt mã không ai biết, nên bước
     * {@link #reset} cũng trả lời như tên có thật.
     */
    OtpService.Sent forgot(String username, String locale, String clientIp) {
        String name = ChildLoginPolicy.normalize(username);
        String idx = logins.index(name);
        OtpService.Sent sent = otp.allow(OtpService.Purpose.CHILD_PASSWORD, idx, clientIp);
        Optional<ResetTarget> target = resetTarget(idx);
        otp.issue(OtpService.Purpose.CHILD_PASSWORD, challengeTarget(idx, target), target.map(ResetTarget::email), locale, Map.of("username", name));
        return sent;
    }

    /** @return bé vừa đặt lại mật khẩu, kèm mốc mật khẩu mới; người gọi mở phiên cho bé */
    ChildLogins.Verified reset(String username, String code, String password, String clientIp) {
        // Kiểm mật khẩu TRƯỚC khi đụng OTP: mật khẩu yếu không đốt mã.
        ChildSignIn.requirePassword(password);
        String idx = logins.index(username);
        Optional<ResetTarget> target = resetTarget(idx);
        otp.verify(OtpService.Purpose.CHILD_PASSWORD, challengeTarget(idx, target), code, clientIp);
        UUID studentId = target.orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "OTP_INVALID", "Mã không đúng.")).studentId();
        String version = tx.execute(status -> {
            // Khoá dòng rồi kiểm lại tên: phụ huynh có thể vừa đổi tên hay tắt đăng nhập.
            jdbc.sql("SELECT id FROM students WHERE id = :id AND username_idx = :idx AND disabled_at IS NULL FOR UPDATE").param("id", studentId).param("idx", idx)
                    .query(UUID.class).optional().orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "OTP_EXPIRED", "Mã đã hết hạn hoặc chưa được gửi, hãy lấy mã mới."));
            logins.savePassword(studentId, password, false);
            logins.revokeSessions(studentId, Optional.empty());
            return logins.version(studentId).orElseThrow();
        });
        return new ChildLogins.Verified(studentId, false, version);
    }

    /** Bé đang đăng nhập tự đổi mật khẩu; cùng bộ đếm với đăng nhập. */
    void change(UUID studentId, String currentPassword, String password, String clientIp, HttpServletResponse response) {
        ChildSignIn.requirePassword(password);
        ChildLogins.Verified verified = verifyOwn(studentId, currentPassword, clientIp);
        // Chỉ nói "trùng" SAU khi mật khẩu hiện tại đúng. Cho đặt lại y nguyên thì mật khẩu tạm giáo viên biết vẫn sống mà cờ must_change đã mất.
        if (password.equals(currentPassword)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_UNCHANGED", "Mật khẩu mới phải khác mật khẩu hiện tại.");
        }
        String refreshToken = tx.execute(status -> {
            logins.lockUnchanged(studentId, verified.version());
            logins.savePassword(studentId, password, false);
            logins.revokeSessions(studentId, Optional.empty());
            return signIn.issue(studentId);
        });
        signIn.writeSession(studentId, refreshToken, response);
    }

    /** So mật khẩu của chính bé đang đăng nhập (đổi mật khẩu, thêm email bố mẹ): máy đang mở sẵn chưa đủ. */
    ChildLogins.Verified verifyOwn(UUID studentId, String password, String clientIp) {
        String username = logins.usernameOf(studentId).orElseThrow(ChildLogins::invalid);
        ChildLogins.Verified verified = login(username, password, clientIp);
        // Tên vừa bị đổi và sang tay hồ sơ khác giữa hai câu đọc thì mật khẩu đúng đó không phải của bé này.
        if (!verified.studentId().equals(studentId)) {
            throw ChildLogins.invalid();
        }
        return verified;
    }

    // ── Phụ huynh ─────────────────────────────────────────────────────────────

    /**
     * Bật hay sửa đăng nhập bằng tên cho một hồ sơ trong nhà. {@code password} trống là chỉ đổi tên. Đặt mật khẩu mới thu hồi mọi phiên của bé, trừ phiên đang dùng (phụ huynh đổi cho hồ sơ đang mở
     * không bị đá ra).
     */
    void setByParent(UUID parentProfile, UUID childId, String username, String password, String clientIp, HttpServletRequest request, HttpServletResponse response) {
        requireInFamily(parentProfile, childId);
        ChildSignIn.requireUsername(username);
        boolean newPassword = password != null && !password.isBlank();
        if (newPassword) {
            ChildSignIn.requirePassword(password);
        }
        String refreshToken = logins.limitTaken(clientIp, () -> {
            try {
                return tx.execute(status -> {
                    lockChild(childId);
                    if (!newPassword && logins.usernameOf(childId).isEmpty()) {
                        throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_WEAK", "Hãy đặt mật khẩu 6 số cho bé.");
                    }
                    logins.rename(childId, username);
                    if (!newPassword) {
                        return null;
                    }
                    logins.savePassword(childId, password, false);
                    logins.revokeSessions(childId, parentToken(request, parentProfile, childId));
                    return childId.equals(parentProfile) ? signIn.issue(childId) : null;
                });
            } catch (DuplicateKeyException e) {
                throw ChildLogins.usernameTaken();
            }
        });
        if (refreshToken != null) {
            signIn.writeSession(childId, refreshToken, response);
        }
    }

    /** Tắt đăng nhập bằng tên của một hồ sơ trong nhà và thu hồi phiên của bé. Chưa bật thì không làm gì. */
    void disableByParent(UUID parentProfile, UUID childId, HttpServletRequest request, HttpServletResponse response) {
        requireInFamily(parentProfile, childId);
        String refreshToken = tx.execute(status -> {
            lockChild(childId);
            if (logins.usernameOf(childId).isEmpty()) {
                return null;
            }
            logins.remove(childId);
            logins.revokeSessions(childId, parentToken(request, parentProfile, childId));
            return childId.equals(parentProfile) ? signIn.issue(childId) : null;
        });
        if (refreshToken != null) {
            signIn.writeSession(childId, refreshToken, response);
        }
    }

    /** Gia đình lấy từ hồ sơ đang đăng nhập, không từ đường dẫn: id của nhà khác hay đã khoá là 404. */
    private void requireInFamily(UUID parentProfile, UUID childId) {
        boolean belongs = families.familyOf(parentProfile).map(family -> jdbc
                        .sql("SELECT EXISTS (SELECT 1 FROM students WHERE id = :id AND family_id = :family AND disabled_at IS NULL)")
                        .param("id", childId).param("family", family).query(Boolean.class).single())
                .orElse(false);
        if (!belongs) {
            throw profileNotFound();
        }
    }

    /** Kiểm lại dưới khoá: hồ sơ vừa bị khoá mà vẫn đặt được tên thì tên đó bị giữ mãi. */
    private void lockChild(UUID childId) {
        if (!logins.lock(childId)) {
            throw profileNotFound();
        }
    }

    private static ApiException profileNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Không tìm thấy hồ sơ này.");
    }

    private Optional<String> parentToken(HttpServletRequest request, UUID parentProfile, UUID childId) {
        return childId.equals(parentProfile) ? cookies.read(request, StudentCookies.PARENT).map(TokenCodec::hash) : Optional.empty();
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private Optional<ResetTarget> resetTarget(String usernameIdx) {
        return jdbc.sql("""
                        SELECT s.id, COALESCE(s.email_enc, f.email_enc) AS email_enc FROM students s LEFT JOIN family_accounts f ON f.id = s.family_id
                         WHERE s.username_idx = :idx AND s.disabled_at IS NULL AND COALESCE(s.email_enc, f.email_enc) IS NOT NULL""")
                .param("idx", usernameIdx)
                .query((rs, i) -> new ResetTarget(rs.getObject("id", UUID.class),
                        new Identifier(Identifier.Channel.EMAIL, pii.decrypt(StudentAccounts.EMAIL_CONTEXT, rs.getBytes("email_enc")))))
                .optional();
    }

    /** OTP gắn với ĐÚNG MỘT bé (và đúng tên), không chỉ với email: hai con chung email bố mẹ, mã của bé A không đặt được mật khẩu bé B. */
    private String challengeTarget(String usernameIdx, Optional<ResetTarget> target) {
        return pii.blindIndex("otp.child-password", usernameIdx + ":" + target.map(t -> t.studentId().toString()).orElse("-"));
    }
}
