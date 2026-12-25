package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/** Token dùng một lần gửi qua email (đặt mật khẩu, quên mật khẩu, mời giáo viên). Plan mục 4.5. */
@Service
class StaffTokenService {

    enum Purpose { SET_PASSWORD, RESET_PASSWORD, INVITE }

    /** Trung tâm mà lời mời dẫn vào. */
    record Invite(UUID staffUserId, UUID centerId) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;

    StaffTokenService(JdbcClient jdbc, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    /** Số giờ link đặt hay quên mật khẩu còn dùng được: cũng là con số ghi trong email. */
    int linkHours() {
        return settings.getInt("auth.reset_link_hours");
    }

    /** Số ngày lời mời giáo viên còn dùng được. Giáo viên có thể mở email muộn hơn người vừa đăng ký nên mặc định dài hơn link đặt mật khẩu. */
    int inviteDays() {
        return settings.getInt("auth.invite_link_days");
    }

    /** Token đặt mật khẩu hoặc quên mật khẩu; token cũ cùng loại của người này hết hiệu lực. Gọi trong transaction của việc gửi. @return token gốc, chỉ để đưa vào email. Trong DB chỉ có hash. */
    String issue(UUID staffUserId, Purpose purpose) {
        if (purpose == Purpose.INVITE) {
            throw new IllegalArgumentException("Token mời phải gắn với trung tâm: dùng issueInvite.");
        }
        // Link cũ chưa dùng hết hiệu lực: người đã đặt lại mật khẩu không bị link cũ bị lộ đặt lại lần nữa.
        jdbc.sql("""
                        UPDATE staff_tokens SET used_at = now()
                         WHERE staff_user_id = :staff AND purpose IN ('SET_PASSWORD', 'RESET_PASSWORD') AND used_at IS NULL""")
                .param("staff", staffUserId)
                .update();
        return insert(staffUserId, purpose, null, Duration.ofHours(linkHours()));
    }

    /**
     * Token mời vào một trung tâm. Lời mời cũ chưa dùng của cùng người, cùng trung tâm hết hiệu lực: gửi lại thì chỉ
     * link mới dùng được. Gọi trong transaction của việc mời.
     */
    String issueInvite(UUID staffUserId, UUID centerId) {
        jdbc.sql("""
                        UPDATE staff_tokens SET used_at = now()
                         WHERE staff_user_id = :staff AND center_id = :center AND purpose = 'INVITE' AND used_at IS NULL""")
                .param("staff", staffUserId)
                .param("center", centerId)
                .update();
        return insert(staffUserId, Purpose.INVITE, centerId, Duration.ofDays(inviteDays()));
    }

    private String insert(UUID staffUserId, Purpose purpose, UUID centerId, Duration ttl) {
        String raw = TokenCodec.newRawToken();
        jdbc.sql("""
                        INSERT INTO staff_tokens (staff_user_id, purpose, center_id, token_hash, expires_at)
                        VALUES (:staff, :purpose, :center, :hash, now() + make_interval(secs => CAST(:ttl AS double precision)))""")
                .param("staff", staffUserId)
                .param("purpose", purpose.name())
                .param("center", centerId)
                .param("hash", TokenCodec.hash(raw))
                .param("ttl", ttl.toSeconds())
                .update();
        return raw;
    }

    /**
     * Dùng token đặt mật khẩu hoặc quên mật khẩu: một câu UPDATE, hai người dùng cùng token cùng lúc thì chỉ một người
     * thành công. Token của tài khoản đã bị khoá không dùng được. Token mời không dùng được ở đây: nó phải đi qua
     * {@link #consumeInvite}, nơi kích hoạt tư cách thành viên.
     *
     * @return id nhân sự, rỗng nếu token sai, đã dùng hoặc hết hạn
     */
    Optional<UUID> consume(String rawToken) {
        return jdbc.sql("""
                        UPDATE staff_tokens t SET used_at = now()
                         WHERE t.token_hash = :hash AND t.purpose IN ('SET_PASSWORD', 'RESET_PASSWORD')
                           AND t.used_at IS NULL AND t.expires_at > now()
                           AND EXISTS (SELECT 1 FROM staff_users u WHERE u.id = t.staff_user_id AND u.disabled_at IS NULL)
                        RETURNING t.staff_user_id""")
                .param("hash", TokenCodec.hash(rawToken))
                .query(UUID.class)
                .optional();
    }

    /** Như {@link #consume} nhưng cho token mời. @return người được mời và trung tâm, rỗng nếu token không dùng được */
    Optional<Invite> consumeInvite(String rawToken) {
        return jdbc.sql("""
                        UPDATE staff_tokens t SET used_at = now()
                         WHERE t.token_hash = :hash AND t.purpose = 'INVITE'
                           AND t.used_at IS NULL AND t.expires_at > now()
                           AND EXISTS (SELECT 1 FROM staff_users u WHERE u.id = t.staff_user_id AND u.disabled_at IS NULL)
                        RETURNING t.staff_user_id, t.center_id""")
                .param("hash", TokenCodec.hash(rawToken))
                .query((rs, i) -> new Invite(rs.getObject("staff_user_id", UUID.class), rs.getObject("center_id", UUID.class)))
                .optional();
    }
}
