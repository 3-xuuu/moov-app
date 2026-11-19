package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.OtpSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * OTP đăng nhập của học sinh (plan mục 4.5): 6 số, lưu hash, hết hạn sau 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây, giới
 * hạn số lần gửi theo SĐT/email và theo IP mỗi ngày.
 *
 * <p>Ai gõ SĐT nào cũng được gửi OTP (tài khoản tạo khi OTP đúng), nên không có chỗ nào phân biệt "số này đã có tài khoản".</p>
 */
@Service
class OtpService {

    private static final Logger log = LoggerFactory.getLogger(OtpService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    record Sent(int resendAfterSeconds, int expiresInSeconds) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RateLimiter limiter;
    private final PiiCipher pii;
    private final StudentAccounts accounts;
    private final OtpSender sender;
    private final EmailOutbox emailOutbox;
    private final StudentProperties properties;

    OtpService(JdbcClient jdbc, TransactionTemplate tx, RateLimiter limiter, PiiCipher pii, StudentAccounts accounts,
               OtpSender sender, EmailOutbox emailOutbox, StudentProperties properties) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.limiter = limiter;
        this.pii = pii;
        this.accounts = accounts;
        this.sender = sender;
        this.emailOutbox = emailOutbox;
        this.properties = properties;
    }

    /** @param locale ngôn ngữ của email hoặc tin nhắn: vi hoặc en */
    Sent request(Identifier identifier, String locale, String clientIp) {
        if (identifier.channel() == Identifier.Channel.PHONE && !sender.phoneEnabled()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PHONE_LOGIN_DISABLED",
                    "Tạm thời chưa đăng nhập được bằng số điện thoại, hãy dùng email.");
        }
        String idx = accounts.index(identifier);
        // Các bộ đếm chạy NGOÀI transaction (RateLimiter): lượt bị từ chối vẫn được tính, nên không né được bằng cách lặp.
        limiter.check(RateLimiter.key("student-otp:ip", clientIp), properties.otpPerIpPerDay(), Duration.ofDays(1));
        if (!limiter.tryAcquire("student-otp:resend:" + idx, 1, properties.otpResend())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_RESEND_TOO_SOON", "Hãy đợi một lát rồi gửi lại mã.");
        }
        limiter.check("student-otp:target:" + idx, properties.otpPerTargetPerDay(), Duration.ofDays(1));

        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        UUID challengeId = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            jdbc.sql("""
                            INSERT INTO otp_challenges (id, channel, target_idx, code_hash, expires_at)
                            VALUES (:id, :channel, :idx, :hash, now() + make_interval(secs => CAST(:ttl AS double precision)))""")
                    .param("id", challengeId)
                    .param("channel", identifier.channel().name())
                    .param("idx", idx)
                    .param("hash", pii.otpHash(challengeId.toString(), code))
                    .param("ttl", properties.otpTtl().toSeconds())
                    .update();
            if (identifier.channel() == Identifier.Channel.EMAIL) {
                emailOutbox.enqueue(identifier.value(), "student-otp", locale, Map.of("code", code, "minutes", properties.otpTtl().toMinutes()));
            }
        });
        if (identifier.channel() == Identifier.Channel.PHONE) {
            try {
                sender.sendToPhone(identifier.value(), code, locale);
            } catch (Exception e) {
                // Không ghi SĐT hay OTP vào log (AGENTS.md, quy tắc 7): chỉ DeliveryException có thông báo an toàn để ghi.
                log.error("Gửi OTP tới số điện thoại thất bại: {}",
                        e instanceof OtpSender.DeliveryException ? e.getMessage() : e.getClass().getSimpleName());
                // Lỗi ở phía Moov hay nhà cung cấp, không phải lượt của học sinh: trả lại lượt chờ gửi lại và hạn mức ngày của
                // số này, để khi ZNS chạy lại em không bị khoá tới hết ngày. Bộ đếm theo IP vẫn tính (chống gọi dồn).
                limiter.release("student-otp:resend:" + idx);
                limiter.release("student-otp:target:" + idx);
                throw new ApiException(HttpStatus.BAD_GATEWAY, "OTP_DELIVERY_FAILED", "Không gửi được mã, hãy thử lại sau.");
            }
        }
        return new Sent((int) properties.otpResend().toSeconds(), (int) properties.otpTtl().toSeconds());
    }

    /**
     * Kiểm tra OTP và đánh dấu đã dùng. Đúng thì trả; sai thì ném lỗi, và lượt sai đã được đếm (đếm xong mới so, trong một
     * transaction riêng: lỗi ném ra sau đó không rollback bộ đếm).
     *
     * @throws ApiException 400 {@code OTP_EXPIRED} (không có mã còn hiệu lực), 400 {@code OTP_INVALID}, 429 {@code OTP_TOO_MANY_ATTEMPTS}
     */
    void verify(Identifier identifier, String code, String clientIp) {
        // Mỗi IP thử OTP tối đa N lần trong 15 phút (mặc định 30), ngoài giới hạn 5 lần của từng OTP.
        limiter.check(RateLimiter.key("student-otp-verify:ip", clientIp), properties.otpVerifyPerIpPerQuarterHour(), Duration.ofMinutes(15));
        String idx = accounts.index(identifier);

        Outcome outcome = tx.execute(status -> check(idx, code));
        switch (outcome) {
            case OK -> {
            }
            case NONE -> throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_EXPIRED", "Mã đã hết hạn hoặc chưa được gửi, hãy lấy mã mới.");
            case LOCKED -> throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_TOO_MANY_ATTEMPTS", "Nhập sai quá nhiều lần, hãy lấy mã mới.");
            case WRONG -> throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_INVALID", "Mã không đúng.");
        }
    }

    private enum Outcome {OK, NONE, LOCKED, WRONG}

    private Outcome check(String idx, String submitted) {
        record Challenge(UUID id, String hash) {
        }
        Optional<UUID> latest = jdbc.sql("""
                        SELECT id FROM otp_challenges
                         WHERE target_idx = :idx AND consumed_at IS NULL AND expires_at > now()
                         ORDER BY created_at DESC LIMIT 1""")
                .param("idx", idx).query(UUID.class).optional();
        if (latest.isEmpty()) {
            return Outcome.NONE;
        }
        // Đếm lượt thử bằng một câu UPDATE có điều kiện: hai request song song không cùng lọt qua giới hạn.
        Optional<Challenge> attempt = jdbc.sql("""
                        UPDATE otp_challenges SET attempts = attempts + 1
                         WHERE id = :id AND consumed_at IS NULL AND expires_at > now() AND attempts < :max
                        RETURNING id, code_hash""")
                .param("id", latest.get()).param("max", properties.otpMaxAttempts())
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
}
