package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.tenant.Tenant;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * OTP đăng nhập của học sinh (plan mục 4.5): 6 số, lưu hash, hết hạn sau 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây, giới
 * hạn số lần gửi theo email và theo IP mỗi ngày. Chỉ gửi qua email (email_outbox): từ 19/11 không còn đăng nhập bằng SĐT
 * (plan GĐ2, Lát 0).
 *
 * <p>Ai gõ email nào cũng được gửi OTP (tài khoản tạo khi OTP đúng), nên không có chỗ nào phân biệt "email này đã có tài
 * khoản".</p>
 */
@Service
class OtpService {

    private static final SecureRandom RANDOM = new SecureRandom();

    record Sent(int resendAfterSeconds, int expiresInSeconds) {
    }

    /**
     * Mục đích của OTP (B16). Mỗi mục đích có hạn mức riêng (khoá {@code keyPrefix}) và chỉ dùng được cho đúng mục đích: OTP đăng nhập
     * không đặt được PIN và ngược lại. {@code LOGIN} giữ nguyên tiền tố cũ nên hạn mức đăng nhập không đổi.
     */
    enum Purpose {
        LOGIN("student-otp", "student-otp"), PARENT_PIN("parent-pin-otp", "parent-pin-otp"), FAMILY_ATTACH("family-attach-otp", "family-attach-otp"),
        CHILD_PASSWORD("child-password-otp", "child-password-otp"), PARENT_EMAIL("parent-email-otp", "parent-email-otp");

        final String template;
        final String keyPrefix;

        Purpose(String template, String keyPrefix) {
            this.template = template;
            this.keyPrefix = keyPrefix;
        }
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RateLimiter limiter;
    private final PiiCipher pii;
    private final StudentAccounts accounts;
    private final EmailOutbox emailOutbox;
    private final PlatformSettings settings;

    private final CenterLookup centers;
    private final CurrentTenant tenant;

    OtpService(JdbcClient jdbc, TransactionTemplate tx, RateLimiter limiter, PiiCipher pii, StudentAccounts accounts,
               EmailOutbox emailOutbox, PlatformSettings settings, CenterLookup centers, CurrentTenant tenant) {
        this.centers = centers;
        this.tenant = tenant;
        this.jdbc = jdbc;
        this.tx = tx;
        this.limiter = limiter;
        this.pii = pii;
        this.accounts = accounts;
        this.emailOutbox = emailOutbox;
        this.settings = settings;
    }

    /** @param locale ngôn ngữ của email: vi hoặc en */
    Sent request(Identifier identifier, String locale, String clientIp) {
        return request(Purpose.LOGIN, identifier, locale, clientIp);
    }

    Sent request(Purpose purpose, Identifier identifier, String locale, String clientIp) {
        String idx = accounts.index(identifier);
        Sent sent = allow(purpose, idx, clientIp);
        issue(purpose, idx, Optional.of(identifier), locale, Map.of());
        return sent;
    }

    /**
     * Hạn mức gửi: theo IP, rồi theo {@code limitKey} (blind index của email, hay của tên đăng nhập ở CHILD_PASSWORD để tên nào cũng như nhau). Đạt thì trả thời hạn để báo cho client.
     */
    Sent allow(Purpose purpose, String limitKey, String clientIp) {
        // Các bộ đếm chạy NGOÀI transaction (RateLimiter): lượt bị từ chối vẫn được tính, nên không né được bằng cách lặp.
        limiter.check(RateLimiter.key(purpose.keyPrefix + ":ip", clientIp), settings.getInt("student.otp_per_ip_per_day"), Duration.ofDays(1));
        int minutes = settings.getInt("student.otp_minutes");
        // Hai setting đặt riêng: mã đã hết hạn thì luôn xin được mã mới, không bắt em đợi thêm.
        int resendSeconds = Math.min(settings.getInt("student.otp_resend_seconds"), minutes * 60);
        if (!limiter.tryAcquire(purpose.keyPrefix + ":resend:" + limitKey, 1, Duration.ofSeconds(resendSeconds))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_RESEND_TOO_SOON", "Hãy đợi một lát rồi gửi lại mã.");
        }
        limiter.check(purpose.keyPrefix + ":target:" + limitKey, settings.getInt("student.otp_per_email_per_day"), Duration.ofDays(1));
        return new Sent(resendSeconds, minutes * 60);
    }

    /**
     * Sinh một lượt mã cho {@code targetIdx} và gửi thư. Không có người nhận (tên đăng nhập lạ) thì vẫn sinh lượt mã nhưng không mã nào khớp được: bước kiểm mã trả lời y hệt tên có thật.
     *
     * @param extra tham số thêm của mẫu thư
     */
    void issue(Purpose purpose, String targetIdx, Optional<Identifier> to, String locale, Map<String, Object> extra) {
        int minutes = settings.getInt("student.otp_minutes");
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        UUID challengeId = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            jdbc.sql("""
                            INSERT INTO otp_challenges (id, channel, target_idx, code_hash, expires_at, purpose)
                            VALUES (:id, :channel, :idx, :hash, now() + make_interval(secs => CAST(:ttl AS double precision)), :purpose)""")
                    .param("id", challengeId).param("purpose", purpose.name())
                    .param("channel", to.map(Identifier::channel).orElse(Identifier.Channel.EMAIL).name())
                    .param("idx", targetIdx)
                    .param("hash", pii.otpHash(challengeId.toString(), to.isPresent() ? code : UUID.randomUUID().toString()))
                    .param("ttl", minutes * 60)
                    .update();
            // Email đi qua hàng đợi trong cùng transaction: worker gửi sau commit, lỗi SMTP thì thử lại (module notification).
            to.ifPresent(recipient -> {
                Map<String, Object> params = new HashMap<>(extra);
                params.put("code", code);
                params.put("minutes", minutes);
                emailOutbox.enqueue(recipient.value(), purpose.template, locale, EmailOutbox.branded(params, hidesMoovBadge()));
            });
        });
    }

    /**
     * Kiểm tra OTP và đánh dấu đã dùng. Đúng thì trả; sai thì ném lỗi, và lượt sai đã được đếm (đếm xong mới so, trong một
     * transaction riêng: lỗi ném ra sau đó không rollback bộ đếm).
     *
     * @throws ApiException 400 {@code OTP_EXPIRED} (không có mã còn hiệu lực), 400 {@code OTP_INVALID}, 429 {@code OTP_TOO_MANY_ATTEMPTS}
     */
    void verify(Identifier identifier, String code, String clientIp) {
        verify(Purpose.LOGIN, identifier, code, clientIp);
    }

    void verify(Purpose purpose, Identifier identifier, String code, String clientIp) {
        verify(purpose, accounts.index(identifier), code, clientIp);
    }

    /** Như trên, cho mã gắn với một đích riêng (một bé), không chỉ với email: xem {@link #issue}. */
    void verify(Purpose purpose, String idx, String code, String clientIp) {
        // Mỗi IP thử OTP tối đa N lần trong 15 phút, ngoài giới hạn số lần nhập sai của từng OTP (student.otp_max_attempts).
        limiter.check(RateLimiter.key(purpose.keyPrefix + "-verify:ip", clientIp), settings.getInt("student.otp_verify_per_ip_per_quarter_hour"), Duration.ofMinutes(15));

        Outcome outcome = tx.execute(status -> check(purpose, idx, code));
        switch (outcome) {
            case OK -> {
            }
            case NONE -> throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_EXPIRED", "Mã đã hết hạn hoặc chưa được gửi, hãy lấy mã mới.");
            case LOCKED -> throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_TOO_MANY_ATTEMPTS", "Nhập sai quá nhiều lần, hãy lấy mã mới.");
            case WRONG -> throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_INVALID", "Mã không đúng.");
        }
    }

    private enum Outcome {OK, NONE, LOCKED, WRONG}

    private Outcome check(Purpose purpose, String idx, String submitted) {
        record Challenge(UUID id, String hash) {
        }
        Optional<UUID> latest = jdbc.sql("""
                        SELECT id FROM otp_challenges
                         WHERE target_idx = :idx AND purpose = :purpose AND consumed_at IS NULL AND expires_at > now()
                         ORDER BY created_at DESC LIMIT 1""")
                .param("idx", idx).param("purpose", purpose.name()).query(UUID.class).optional();
        if (latest.isEmpty()) {
            return Outcome.NONE;
        }
        // Đếm lượt thử bằng một câu UPDATE có điều kiện: hai request song song không cùng lọt qua giới hạn.
        Optional<Challenge> attempt = jdbc.sql("""
                        UPDATE otp_challenges SET attempts = attempts + 1
                         WHERE id = :id AND consumed_at IS NULL AND expires_at > now() AND attempts < :max
                        RETURNING id, code_hash""")
                .param("id", latest.get()).param("max", settings.getInt("student.otp_max_attempts"))
                .query((rs, i) -> new Challenge(rs.getObject("id", UUID.class), rs.getString("code_hash")))
                .optional();
        if (attempt.isEmpty()) {
            // Không đếm được lượt: hoặc đã hết lượt thử, hoặc request song song vừa dùng/để hết hạn lượt này.
            boolean stillOpen = jdbc.sql("SELECT EXISTS (SELECT 1 FROM otp_challenges WHERE id = :id AND consumed_at IS NULL AND expires_at > now())")
                    .param("id", latest.get()).query(Boolean.class).single();
            return stillOpen ? Outcome.LOCKED : Outcome.NONE;
        }
        String expected = attempt.get().hash();
        String actual = pii.otpHash(attempt.get().id().toString(), submitted);
        // So sánh thời gian không đổi: không để lộ độ dài phần đúng của hash qua thời gian phản hồi.
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8))) {
            return Outcome.WRONG;
        }
        int consumed = jdbc.sql("UPDATE otp_challenges SET consumed_at = now() WHERE id = :id AND consumed_at IS NULL")
                .param("id", attempt.get().id()).update();
        // Hai request song song cùng mã đúng: một bên đánh dấu được, bên kia coi như mã đã hết.
        return consumed == 1 ? Outcome.OK : Outcome.NONE;
    }

    /** Trung tâm của host này ẩn dòng nhắc Moov không (C4): OTP đi tới học sinh hay phụ huynh nên theo thương hiệu của trung tâm họ đang mở. Host không phải trung tâm là false. */
    boolean hidesMoovBadge() {
        return tenant.get() instanceof Tenant.Center center && centers.hidesMoovBadge(center.slug());
    }
}
