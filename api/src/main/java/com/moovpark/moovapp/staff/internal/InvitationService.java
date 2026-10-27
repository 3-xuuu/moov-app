package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;

/** Nhận lời mời vào trung tâm bằng link trong email. */
@Service
class InvitationService {

    private final StaffTokenService tokens;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    InvitationService(StaffTokenService tokens, RefreshTokenRepository refreshTokens, PasswordEncoder encoder, AuditLog audit,
                      JdbcClient jdbc, TransactionTemplate tx) {
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.audit = audit;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /**
     * Nhận lời mời: tư cách thành viên của đúng trung tâm ghi trong token chuyển INVITED thành ACTIVE.
     *
     * <p>Tài khoản chưa có mật khẩu (giáo viên mới) phải đặt mật khẩu ở bước này; việc đó đồng thời xác minh email, vì
     * người nhận được link là chủ hộp thư. Tài khoản đã có mật khẩu thì {@code password} bị bỏ qua: lời mời không đổi
     * được mật khẩu của người ta.</p>
     *
     * <p>Mọi lỗi sau khi đốt token đều rollback cả khối, nên thiếu mật khẩu thì token vẫn dùng lại được.</p>
     */
    void accept(String rawToken, String password) {
        // BCrypt mất ~100ms: làm trước, ngoài transaction.
        String hash = password == null ? null : encoder.encode(password);
        tx.executeWithoutResult(status -> {
            StaffTokenService.Invite invite = tokens.consumeInvite(rawToken).orElseThrow(InvitationService::invalid);
            // Chủ trung tâm đã gỡ lời mời (DISABLED) thì token chưa hết hạn vẫn vô hiệu.
            int activated = jdbc.sql("""
                            UPDATE center_members SET status = 'ACTIVE', joined_at = now()
                             WHERE center_id = :center AND staff_user_id = :staff AND role = 'TEACHER' AND status = 'INVITED'""")
                    .param("center", invite.centerId())
                    .param("staff", invite.staffUserId())
                    .update();
            if (activated == 0) {
                throw invalid();
            }
            boolean hasPassword = jdbc.sql("SELECT password_hash IS NOT NULL FROM staff_users WHERE id = :id")
                    .param("id", invite.staffUserId()).query(Boolean.class).single();
            if (!hasPassword) {
                if (hash == null) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_REQUIRED", "Cần đặt mật khẩu để nhận lời mời.");
                }
                jdbc.sql("""
                                UPDATE staff_users
                                   SET password_hash = :hash, email_verified_at = COALESCE(email_verified_at, now()), updated_at = now()
                                 WHERE id = :id""")
                        .param("hash", hash)
                        .param("id", invite.staffUserId())
                        .update();
                refreshTokens.revokeAllOf(invite.staffUserId(), Instant.now());
            }
            audit.record(AuditLog.ACTOR_STAFF, invite.staffUserId(), invite.centerId(), "member.accept", "staff_user",
                    invite.staffUserId().toString(), Map.of());
        });
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVITE_INVALID", "Lời mời không hợp lệ hoặc đã hết hạn.");
    }
}
