package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.crypto.TokenCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Refresh token của học sinh, xoay vòng như của nhân sự (staff/internal/RefreshTokenService): mỗi lần dùng sinh token mới
 * cùng family; token đã dùng mà bị đưa lại sau thời gian ân hạn nghĩa là có bản sao bị lộ, thu hồi cả family.
 */
@Service
class StudentSessions {

    private static final Logger log = LoggerFactory.getLogger(StudentSessions.class);

    /** Hai tab cùng refresh một lúc là chuyện bình thường (cookie dùng chung): tab thua nhận 401 nhưng không bị coi là trộm. */
    private static final Duration REUSE_GRACE = Duration.ofSeconds(10);

    record Rotated(UUID studentId, String rawToken) {
    }

    private final JdbcClient jdbc;
    private final StudentProperties properties;

    StudentSessions(JdbcClient jdbc, StudentProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    /** Phiên mới (đăng nhập): family mới. @return refresh token dạng thô, chỉ đưa cho trình duyệt */
    @Transactional
    String issueNewFamily(UUID studentId) {
        return issue(studentId, UUID.randomUUID());
    }

    /** Đổi token cũ lấy token mới. Rỗng nếu token sai, hết hạn, đã thu hồi hoặc đã dùng. */
    @Transactional
    Optional<Rotated> rotate(String rawToken) {
        String hash = TokenCodec.hash(rawToken);
        record Used(UUID studentId, UUID familyId) {
        }
        // Khoá dòng students TRƯỚC dòng token (KEY SHARE: các lượt làm mới không chặn nhau, chỉ đợi nơi đang giữ FOR UPDATE). Nơi thu hồi phiên cũng khoá students rồi mới tới token: ngược thứ tự là
        // khoá chéo, và token mới chèn giữa chừng lọt khỏi câu thu hồi. Câu riêng, để câu UPDATE sau thấy được lượt thu hồi vừa commit.
        jdbc.sql("SELECT s.id FROM students s JOIN student_refresh_tokens t ON t.student_id = s.id WHERE t.token_hash = :hash FOR KEY SHARE OF s")
                .param("hash", hash).query(UUID.class).optional();
        Optional<Used> used = jdbc.sql("""
                        UPDATE student_refresh_tokens SET used_at = now()
                         WHERE token_hash = :hash AND used_at IS NULL AND revoked_at IS NULL AND expires_at > now()
                        RETURNING student_id, family_id""")
                .param("hash", hash)
                .query((rs, i) -> new Used(rs.getObject("student_id", UUID.class), rs.getObject("family_id", UUID.class)))
                .optional();
        if (used.isPresent()) {
            return Optional.of(new Rotated(used.get().studentId(), issue(used.get().studentId(), used.get().familyId())));
        }
        // Token đã dùng, quá thời gian ân hạn, chưa bị thu hồi: có bản sao bị lộ.
        Optional<UUID> reusedFamily = jdbc.sql("""
                        SELECT family_id FROM student_refresh_tokens
                         WHERE token_hash = :hash AND used_at IS NOT NULL AND revoked_at IS NULL
                           AND used_at < now() - make_interval(secs => CAST(:grace AS double precision))""")
                .param("hash", hash).param("grace", REUSE_GRACE.toSeconds())
                .query(UUID.class)
                .optional();
        reusedFamily.ifPresent(family -> {
            // Không ghi token hay thông tin học sinh vào log.
            log.warn("Refresh token học sinh đã dùng bị đưa lại, thu hồi family {}", family);
            revokeFamily(family);
        });
        return Optional.empty();
    }

    /**
     * Token vừa được đổi cách đây chưa tới thời gian ân hạn (còn chưa thu hồi): một yêu cầu làm mới SONG SONG (tab khác, PWA cùng
     * Safari) đã đổi nó và đã nhận cặp token mới trong cookie dùng chung. Yêu cầu thua không được xoá cookie, nếu không nó xoá luôn
     * cặp mới của bên thắng và đá học sinh ra, phải nhập lại OTP.
     *
     * <p>Cũng vậy khi tab khác vừa đổi mật khẩu: token bị thu hồi trong thời gian ân hạn mà bé đã có phiên mới cấp từ lúc đó (Nhóm 19). Thu hồi không kèm phiên mới (giáo viên đặt lại, khoá hồ sơ)
     * thì vẫn là hết phiên.</p>
     */
    @Transactional(readOnly = true)
    boolean justRotated(String rawToken) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM student_refresh_tokens t
                                        WHERE t.token_hash = :hash
                                          AND ((t.used_at IS NOT NULL AND t.revoked_at IS NULL
                                                AND t.used_at >= now() - make_interval(secs => CAST(:grace AS double precision)))
                                            OR (t.revoked_at >= now() - make_interval(secs => CAST(:grace AS double precision))
                                                AND EXISTS (SELECT 1 FROM student_refresh_tokens n
                                                             WHERE n.student_id = t.student_id AND n.revoked_at IS NULL AND n.created_at >= t.revoked_at))))""")
                .param("hash", TokenCodec.hash(rawToken)).param("grace", REUSE_GRACE.toSeconds())
                .query(Boolean.class).single();
    }

    /** Đăng xuất: thu hồi cả family của token này. Token lạ thì bỏ qua. */
    @Transactional
    void revokeFamilyOf(String rawToken) {
        jdbc.sql("SELECT family_id FROM student_refresh_tokens WHERE token_hash = :hash")
                .param("hash", TokenCodec.hash(rawToken))
                .query(UUID.class)
                .optional()
                .ifPresent(this::revokeFamily);
    }

    private void revokeFamily(UUID familyId) {
        jdbc.sql("UPDATE student_refresh_tokens SET revoked_at = now() WHERE family_id = :family AND revoked_at IS NULL")
                .param("family", familyId).update();
    }

    private String issue(UUID studentId, UUID familyId) {
        String raw = TokenCodec.newRawToken();
        jdbc.sql("""
                        INSERT INTO student_refresh_tokens (student_id, family_id, token_hash, expires_at)
                        VALUES (:student, :family, :hash, now() + make_interval(secs => CAST(:ttl AS double precision)))""")
                .param("student", studentId).param("family", familyId).param("hash", TokenCodec.hash(raw))
                .param("ttl", properties.refreshTtl().toSeconds())
                .update();
        return raw;
    }
}
