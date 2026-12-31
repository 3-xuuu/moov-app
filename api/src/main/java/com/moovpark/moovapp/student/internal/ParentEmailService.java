package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bé đăng nhập bằng tên thêm email bố mẹ (Nhóm 19). Sau đó bé thuộc gia đình của email đó: quên mật khẩu gửi về bố mẹ, và trung tâm không đặt lại mật khẩu được nữa. */
@Service
class ParentEmailService {

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PiiCipher pii;
    private final PlatformSettings settings;
    private final ChildLogins logins;
    private final ChildPasswordService passwords;
    private final OtpService otp;
    private final StudentAccounts accounts;
    private final FamilyService families;

    ParentEmailService(JdbcClient jdbc, TransactionTemplate tx, PiiCipher pii, PlatformSettings settings, ChildLogins logins, ChildPasswordService passwords,
                       OtpService otp, StudentAccounts accounts, FamilyService families) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.pii = pii;
        this.settings = settings;
        this.logins = logins;
        this.passwords = passwords;
        this.otp = otp;
        this.accounts = accounts;
        this.families = families;
    }

    /** Gửi mã tới email bố mẹ. Không nói email đó đã có tài khoản hay chưa. */
    OtpService.Sent requestOtp(UUID studentId, String rawEmail, String locale, String clientIp) {
        Identifier email = parse(rawEmail);
        requireNone(studentId);
        String username = logins.usernameOf(studentId).orElseThrow(ChildLogins::invalid);
        String emailIdx = accounts.index(email);
        OtpService.Sent sent = otp.allow(OtpService.Purpose.PARENT_EMAIL, emailIdx, clientIp);
        otp.issue(OtpService.Purpose.PARENT_EMAIL, challengeTarget(emailIdx, studentId), Optional.of(email), locale, Map.of("username", username));
        return sent;
    }

    /**
     * Cần CẢ mật khẩu của bé (máy đang mở sẵn không đủ để chiếm tài khoản) và mã ở hộp thư đó.
     *
     * @throws ApiException 400 {@code LOGIN_INVALID}, {@code OTP_*}; 409 {@code FAMILY_FULL}, {@code PARENT_EMAIL_EXISTS}
     */
    void link(UUID studentId, String rawEmail, String code, String password, String clientIp) {
        Identifier email = parse(rawEmail);
        requireNone(studentId);
        ChildLogins.Verified verified = passwords.verifyOwn(studentId, password, clientIp);
        String emailIdx = accounts.index(email);
        otp.verify(OtpService.Purpose.PARENT_EMAIL, challengeTarget(emailIdx, studentId), code, clientIp);
        for (int attempt = 1; ; attempt++) {
            try {
                tx.executeWithoutResult(status -> join(studentId, verified.version(), email, emailIdx));
                return;
            } catch (DuplicateKeyException | EmptyResultDataAccessException e) {
                // Cùng lúc đó email này vừa thành tài khoản (bé khác thêm, hay phụ huynh đăng nhập lần đầu), hoặc gia đình vừa bị gộp: làm lại để vào gia đình đã có.
                if (attempt >= 3) {
                    throw e;
                }
            }
        }
    }

    private void join(UUID studentId, String passwordVersion, Identifier email, String emailIdx) {
        // Khoá dòng bé, và mật khẩu vừa so phải còn nguyên: giáo viên đặt lại đúng lúc này thì người cầm mật khẩu cũ không gắn được email vào.
        logins.lockUnchanged(studentId, passwordVersion);
        requireNone(studentId);
        // students trước, family_accounts sau: sau khi gắn tài khoản anh chị em, email của em đó chỉ còn ở students.
        record Holder(UUID id, boolean disabled) {
        }
        Optional<Holder> holder = jdbc.sql("SELECT id, disabled_at IS NOT NULL AS disabled FROM students WHERE email_idx = :idx").param("idx", emailIdx)
                .query((rs, i) -> new Holder(rs.getObject("id", UUID.class), rs.getBoolean("disabled"))).optional();
        Optional<UUID> family;
        if (holder.isPresent()) {
            // Email của hồ sơ đã khoá không đăng nhập được, nên cũng không nhận thêm con.
            if (holder.get().disabled()) {
                throw ChildSignIn.disabled();
            }
            family = Optional.of(families.ensureFamily(holder.get().id()));
        } else {
            family = jdbc.sql("SELECT id FROM family_accounts WHERE email_idx = :idx").param("idx", emailIdx).query(UUID.class).optional();
        }
        if (family.isPresent()) {
            // Khoá dòng gia đình TRƯỚC khi đếm, như thêm con ở chế độ phụ huynh.
            jdbc.sql("SELECT 1 FROM family_accounts WHERE id = :id FOR UPDATE").param("id", family.get()).query(Integer.class).single();
            int max = settings.getInt("family.max_children");
            int count = jdbc.sql("SELECT count(*) FROM students WHERE family_id = :family AND disabled_at IS NULL").param("family", family.get()).query(Integer.class).single();
            if (count >= max) {
                throw new ApiException(HttpStatus.CONFLICT, "FAMILY_FULL", "Mỗi gia đình tối đa " + max + " hồ sơ con.");
            }
            jdbc.sql("UPDATE students SET family_id = :family, updated_at = now() WHERE id = :id").param("family", family.get()).param("id", studentId).update();
        } else {
            // Ghi email cho chính bé: thiếu bước này thì lần sau phụ huynh vào bằng email, findOrCreate sẽ tạo thêm một hồ sơ trống.
            jdbc.sql("UPDATE students SET email_enc = :enc, email_idx = :idx, updated_at = now() WHERE id = :id")
                    .param("enc", pii.encrypt(StudentAccounts.EMAIL_CONTEXT, email.value())).param("idx", emailIdx).param("id", studentId).update();
            families.ensureFamily(studentId);
        }
    }

    private void requireNone(UUID studentId) {
        if (logins.hasParentEmail(studentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "PARENT_EMAIL_EXISTS", "Tài khoản đã có email bố mẹ.");
        }
    }

    /** Gắn cả với bé: hai bé cùng xin mã tới một email thì mã của ai nấy dùng. */
    private String challengeTarget(String emailIdx, UUID studentId) {
        return pii.blindIndex("otp.parent-email", emailIdx + ":" + studentId);
    }

    private static Identifier parse(String raw) {
        return Identifier.parseEmail(raw).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDENTIFIER", "Email không hợp lệ."));
    }
}
