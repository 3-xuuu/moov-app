package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Quên mật khẩu và đặt mật khẩu bằng link trong email. */
@Service
class PasswordService {

    private final StaffUserRepository users;
    private final StaffTokenService tokens;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final EmailOutbox outbox;
    private final AppUrls urls;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    PasswordService(StaffUserRepository users, StaffTokenService tokens, RefreshTokenRepository refreshTokens,
                    PasswordEncoder encoder, EmailOutbox outbox, AppUrls urls, JdbcClient jdbc, TransactionTemplate tx) {
        this.users = users;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.outbox = outbox;
        this.urls = urls;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /**
     * Email có tài khoản (chưa bị khoá) thì gửi link đặt lại mật khẩu; không có thì không làm gì. Người gọi trả lời
     * giống hệt nhau trong cả hai trường hợp, để không dò được email nào đã đăng ký.
     */
    void requestReset(String email) {
        users.findByEmail(email.trim().toLowerCase(Locale.ROOT))
                .filter(user -> !user.isDisabled())
                .ifPresent(user -> tx.executeWithoutResult(status -> {
                    String token = tokens.issue(user.getId(), StaffTokenService.Purpose.RESET_PASSWORD);
                    outbox.enqueue(user.getEmail(), "password-reset", user.getLocale(), Map.of(
                            "fullName", user.getFullName(),
                            "hours", tokens.linkHours(),
                            "resetUrl", urls.platform("/set-password?token=" + token)));
                }));
    }

    /**
     * Đặt mật khẩu mới bằng token (cả link chào mừng lẫn link quên mật khẩu). Đồng thời xác minh email: người nhận được
     * link là người sở hữu hộp thư. Mọi phiên đăng nhập cũ bị thu hồi.
     */
    void setPassword(String rawToken, String newPassword) {
        // BCrypt mất ~100ms: làm trước, ngoài transaction, và trước khi đốt token.
        String hash = encoder.encode(newPassword);
        tx.executeWithoutResult(status -> {
            UUID staffId = tokens.consume(rawToken).orElseThrow(() ->
                    new ApiException(HttpStatus.BAD_REQUEST, "TOKEN_INVALID", "Link không hợp lệ hoặc đã hết hạn."));
            jdbc.sql("""
                            UPDATE staff_users
                               SET password_hash = :hash, email_verified_at = COALESCE(email_verified_at, now()), updated_at = now()
                             WHERE id = :id""")
                    .param("hash", hash)
                    .param("id", staffId)
                    .update();
            refreshTokens.revokeAllOf(staffId, Instant.now());
        });
    }
}
