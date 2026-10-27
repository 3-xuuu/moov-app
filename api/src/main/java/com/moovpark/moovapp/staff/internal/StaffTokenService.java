package com.moovpark.moovapp.staff.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/** Token dùng một lần gửi qua email (đặt mật khẩu, quên mật khẩu). Plan mục 4.5. */
@Service
class StaffTokenService {

    enum Purpose { SET_PASSWORD, RESET_PASSWORD }

    static final Duration TTL = Duration.ofHours(24);

    private final JdbcClient jdbc;

    StaffTokenService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return token gốc, chỉ để đưa vào email. Trong DB chỉ có hash. */
    String issue(UUID staffUserId, Purpose purpose) {
        String raw = TokenCodec.newRawToken();
        jdbc.sql("""
                        INSERT INTO staff_tokens (staff_user_id, purpose, token_hash, expires_at)
                        VALUES (:staff, :purpose, :hash, now() + make_interval(secs => CAST(:ttl AS double precision)))""")
                .param("staff", staffUserId)
                .param("purpose", purpose.name())
                .param("hash", TokenCodec.hash(raw))
                .param("ttl", TTL.toSeconds())
                .update();
        return raw;
    }

    /**
     * Dùng token: một câu UPDATE, hai người dùng cùng token cùng lúc thì chỉ một người thành công. Token của tài khoản
     * đã bị khoá không dùng được.
     *
     * @return id nhân sự, rỗng nếu token sai, đã dùng hoặc hết hạn
     */
    Optional<UUID> consume(String rawToken) {
        return jdbc.sql("""
                        UPDATE staff_tokens t SET used_at = now()
                         WHERE t.token_hash = :hash AND t.used_at IS NULL AND t.expires_at > now()
                           AND EXISTS (SELECT 1 FROM staff_users u WHERE u.id = t.staff_user_id AND u.disabled_at IS NULL)
                        RETURNING t.staff_user_id""")
                .param("hash", TokenCodec.hash(rawToken))
                .query(UUID.class)
                .optional();
    }
}
