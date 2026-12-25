package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.staff.StaffMembers;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Thành viên của trung tâm: ai được vào {@code /admin} của trung tâm nào, và mời giáo viên.
 *
 * <p>Mọi bước ghi là MỘT câu SQL có điều kiện ({@code ON CONFLICT}, {@code UPDATE ... WHERE}), không đọc rồi mới ghi:
 * hai lần bấm "Mời" cùng lúc không tạo hai tài khoản và không trả 500.</p>
 */
@Service
class StaffMembersService implements StaffMembers {

    private record Account(UUID id, String fullName, String locale, boolean hasPassword, boolean disabled) {
    }

    private final JdbcClient jdbc;
    private final StaffTokenService tokens;
    private final EmailOutbox outbox;
    private final AuditLog audit;
    private final AppUrls urls;

    StaffMembersService(JdbcClient jdbc, StaffTokenService tokens, EmailOutbox outbox, AuditLog audit, AppUrls urls) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.outbox = outbox;
        this.audit = audit;
        this.urls = urls;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CenterRole> activeRole(UUID centerId, UUID staffUserId) {
        return jdbc.sql("SELECT role FROM center_members WHERE center_id = :center AND staff_user_id = :staff AND status = 'ACTIVE'")
                .param("center", centerId)
                .param("staff", staffUserId)
                .query(String.class)
                .optional()
                .map(CenterRole::valueOf);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Membership> activeMemberships(UUID staffUserId) {
        return jdbc.sql("""
                        SELECT center_id, role FROM center_members
                         WHERE staff_user_id = :staff AND status = 'ACTIVE'
                         LIMIT :limit""")
                .param("staff", staffUserId)
                .param("limit", MAX_MEMBERSHIPS)
                .query((rs, i) -> new Membership(rs.getObject("center_id", UUID.class), CenterRole.valueOf(rs.getString("role"))))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, OwnerContact> ownerContacts(Collection<UUID> centerIds) {
        if (centerIds.isEmpty()) {
            return Map.of();
        }
        // Một câu SELECT cho cả danh sách: job chạy hằng ngày trên mọi trung tâm, không gọi từng trung tâm một lần.
        Map<UUID, OwnerContact> owners = new HashMap<>();
        jdbc.sql("""
                        SELECT m.center_id, u.email, u.locale
                          FROM center_members m JOIN staff_users u ON u.id = m.staff_user_id
                         WHERE m.center_id IN (:ids) AND m.role = 'OWNER' AND m.status = 'ACTIVE' AND u.disabled_at IS NULL""")
                .param("ids", centerIds)
                .query((rs, i) -> Map.entry(rs.getObject("center_id", UUID.class),
                        new OwnerContact(rs.getString("email"), rs.getString("locale"))))
                .list()
                .forEach(entry -> owners.put(entry.getKey(), entry.getValue()));
        return owners;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, List<ReviewerContact>> reviewerContacts(Collection<UUID> centerIds) {
        if (centerIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<ReviewerContact>> reviewers = new HashMap<>();
        jdbc.sql("""
                        SELECT m.center_id, u.email, u.locale, m.role
                          FROM center_members m JOIN staff_users u ON u.id = m.staff_user_id
                         WHERE m.center_id IN (:ids) AND m.role IN ('OWNER', 'TEACHER') AND m.status = 'ACTIVE' AND u.disabled_at IS NULL""")
                .param("ids", centerIds)
                .query((rs, i) -> reviewers.computeIfAbsent(rs.getObject("center_id", UUID.class), id -> new ArrayList<>())
                        .add(new ReviewerContact(rs.getString("email"), rs.getString("locale"), CenterRole.valueOf(rs.getString("role")))))
                .list();
        return reviewers;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<Member> list(UUID centerId, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM center_members WHERE center_id = :center")
                .param("center", centerId)
                .query(Long.class).single();
        // Một câu JOIN cho cả trang: số câu truy vấn không tăng theo số dòng.
        // Tên chỉ hiện sau khi người đó nhận lời mời (joined_at): email đã có tài khoản ở Moov thì tên thật của họ
        // không được lộ cho người chỉ mới gõ email vào ô mời.
        List<Member> items = jdbc.sql("""
                        SELECT m.staff_user_id, u.email, CASE WHEN m.joined_at IS NOT NULL THEN u.full_name END AS full_name,
                               m.role, m.status, m.invited_at, m.joined_at,
                               -- Hạn của link mời MỚI NHẤT (còn dùng được hoặc đã hết hạn): mời lại thì link cũ bị thu hồi (used_at).
                               CASE WHEN m.status = 'INVITED' THEN
                                   (SELECT t.expires_at FROM staff_tokens t
                                     WHERE t.staff_user_id = m.staff_user_id AND t.center_id = m.center_id AND t.purpose = 'INVITE'
                                     ORDER BY t.created_at DESC LIMIT 1) END AS invite_expires_at
                          FROM center_members m JOIN staff_users u ON u.id = m.staff_user_id
                         WHERE m.center_id = :center
                         ORDER BY (m.role = 'OWNER') DESC, m.invited_at, m.staff_user_id
                         LIMIT :limit OFFSET :offset""")
                .param("center", centerId)
                .param("limit", paging.size())
                .param("offset", paging.offset())
                .query((rs, i) -> member(rs))
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    @Override
    public Map<UUID, String> names(UUID centerId, Collection<UUID> staffUserIds) {
        Map<UUID, String> names = new HashMap<>();
        if (staffUserIds.isEmpty()) {
            return names;
        }
        // joined_at: như danh sách giáo viên, tên chỉ lộ sau khi người đó nhận lời mời.
        jdbc.sql("""
                        SELECT u.id, u.full_name
                          FROM center_members m JOIN staff_users u ON u.id = m.staff_user_id
                         WHERE m.center_id = :center AND m.joined_at IS NOT NULL AND u.id IN (:ids)""")
                .param("center", centerId).param("ids", staffUserIds)
                .query((rs, i) -> names.put(rs.getObject("id", UUID.class), rs.getString("full_name")))
                .list();
        return names;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> namesForMoovAdmin(Collection<UUID> staffUserIds) {
        Map<UUID, String> names = new HashMap<>();
        if (staffUserIds.isEmpty()) {
            return names;
        }
        jdbc.sql("SELECT id, full_name FROM staff_users WHERE id IN (:ids)")
                .param("ids", staffUserIds)
                .query((rs, i) -> names.put(rs.getObject("id", UUID.class), rs.getString("full_name")))
                .list();
        return names;
    }

    @Override
    @Transactional
    public Member invite(UUID centerId, String centerSlug, String centerName, UUID inviterId, Invitation invitation) {
        String email = invitation.email().trim().toLowerCase(Locale.ROOT);

        // Tài khoản mới thì tạo; đã có thì giữ nguyên (không đổi tên, ngôn ngữ của người ta).
        jdbc.sql("INSERT INTO staff_users (email, full_name, locale) VALUES (:email, :name, :locale) ON CONFLICT (email) DO NOTHING")
                .param("email", email)
                .param("name", invitation.fullName().trim())
                .param("locale", invitation.locale())
                .update();
        Account account = jdbc.sql("""
                        SELECT id, full_name, locale, password_hash IS NOT NULL AS has_password, disabled_at IS NOT NULL AS disabled
                          FROM staff_users WHERE email = :email""")
                .param("email", email)
                .query((rs, i) -> new Account(rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("locale"),
                        rs.getBoolean("has_password"), rs.getBoolean("disabled")))
                .single();

        // Chưa có dòng: thêm INVITED. Đang INVITED hoặc DISABLED: về INVITED, mốc mời mới. Đã ACTIVE (và mọi dòng OWNER):
        // WHERE không khớp, không dòng nào bị đổi, nghĩa là đã là thành viên.
        Instant invitedAt = jdbc.sql("""
                        INSERT INTO center_members (center_id, staff_user_id, role, status)
                        VALUES (:center, :staff, 'TEACHER', 'INVITED')
                        ON CONFLICT (center_id, staff_user_id) DO UPDATE SET status = 'INVITED', invited_at = now(), joined_at = NULL
                         WHERE center_members.role = 'TEACHER' AND center_members.status <> 'ACTIVE'
                        RETURNING invited_at""")
                .param("center", centerId)
                .param("staff", account.id())
                .query((rs, i) -> rs.getObject("invited_at", OffsetDateTime.class).toInstant())
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "ALREADY_MEMBER", "Người này đã là thành viên của trung tâm."));

        // Tài khoản bị khoá không nhận được email (không nhận lời mời được), nhưng người mời thấy kết quả y hệt.
        if (!account.disabled()) {
            String token = tokens.issueInvite(account.id(), centerId);
            String inviterName = jdbc.sql("SELECT full_name FROM staff_users WHERE id = :id")
                    .param("id", inviterId).query(String.class).single();
            // needsPassword: gợi ý cho trang web có hiện ô mật khẩu hay không. API mới là nơi quyết định (accept-invite).
            String acceptUrl = urls.platform("/accept-invite?token=" + token + (account.hasPassword() ? "" : "&needsPassword=1"));
            outbox.enqueue(email, "teacher-invite", account.locale(), Map.of(
                    "fullName", account.fullName(),
                    "inviterName", inviterName,
                    "centerName", centerName,
                    "centerUrl", urls.center(centerSlug, "/admin"),
                    "days", tokens.inviteDays(),
                    "acceptUrl", acceptUrl));
        }

        audit.record(AuditLog.ACTOR_STAFF, inviterId, centerId, "member.invite", "staff_user", account.id().toString(),
                Map.of("role", CenterRole.TEACHER.name()));
        // Trả lại đúng tên người mời đã gõ, không phải tên của tài khoản: hai trường hợp tài khoản mới và đã có phải giống nhau.
        return new Member(account.id(), email, invitation.fullName().trim(), CenterRole.TEACHER, "INVITED", invitedAt, null, null);
    }

    @Override
    @Transactional
    public void remove(UUID centerId, UUID staffUserId, UUID actorId) {
        int changed = jdbc.sql("""
                        UPDATE center_members SET status = 'DISABLED'
                         WHERE center_id = :center AND staff_user_id = :staff AND role = 'TEACHER' AND status <> 'DISABLED'""")
                .param("center", centerId)
                .param("staff", staffUserId)
                .update();
        if (changed == 1) {
            audit.record(AuditLog.ACTOR_STAFF, actorId, centerId, "member.remove", "staff_user", staffUserId.toString(), Map.of());
            return;
        }
        // Không đổi dòng nào: phân biệt không có, là chủ, hoặc đã bị gỡ từ trước.
        String role = jdbc.sql("SELECT role FROM center_members WHERE center_id = :center AND staff_user_id = :staff")
                .param("center", centerId)
                .param("staff", staffUserId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND", "Không tìm thấy thành viên."));
        if (CenterRole.OWNER.name().equals(role)) {
            throw new ApiException(HttpStatus.CONFLICT, "CANNOT_REMOVE_OWNER", "Không gỡ được chủ trung tâm.");
        }
    }

    private static Member member(ResultSet rs) throws SQLException {
        OffsetDateTime joined = rs.getObject("joined_at", OffsetDateTime.class);
        OffsetDateTime expires = rs.getObject("invite_expires_at", OffsetDateTime.class);
        return new Member(rs.getObject("staff_user_id", UUID.class), rs.getString("email"), rs.getString("full_name"),
                CenterRole.valueOf(rs.getString("role")), rs.getString("status"),
                rs.getObject("invited_at", OffsetDateTime.class).toInstant(), joined == null ? null : joined.toInstant(),
                expires == null ? null : expires.toInstant());
    }
}
