package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.staff.StaffOnboarding;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;

@Service
class StaffOnboardingService implements StaffOnboarding {

    private final StaffUserRepository users;
    private final StaffTokenService tokens;
    private final JdbcClient jdbc;
    private final EmailOutbox outbox;
    private final AppUrls urls;

    StaffOnboardingService(StaffUserRepository users, StaffTokenService tokens, JdbcClient jdbc, EmailOutbox outbox, AppUrls urls) {
        this.users = users;
        this.tokens = tokens;
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.urls = urls;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void registerOwner(OwnerRegistration r) {
        String email = normalize(r.email());
        // saveAndFlush: email trùng thì lỗi ngay tại đây (ux_staff_users_email), không đợi tới lúc commit.
        StaffUser owner = users.saveAndFlush(new StaffUser(email, r.fullName().trim(), r.locale()));
        String setPasswordUrl = addOwnerAndIssueSetPasswordLink(r.centerId(), owner);
        outbox.enqueue(email, "owner-welcome", r.locale(), Map.of(
                "fullName", owner.getFullName(),
                "centerName", r.centerName(),
                "centerUrl", urls.center(r.centerSlug(), "/admin"),
                "hours", tokens.linkHours(),
                "setPasswordUrl", setPasswordUrl));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean moovAdminExists() {
        return Boolean.TRUE.equals(jdbc.sql("SELECT EXISTS (SELECT 1 FROM staff_users WHERE platform_role = 'MOOV_ADMIN')")
                .query(Boolean.class).single());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean accountExists(String email) {
        return users.findByEmail(normalize(email)).isPresent();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void registerMoovAdmin(MoovAdminRegistration r) {
        String email = normalize(r.email());
        StaffUser admin = users.saveAndFlush(StaffUser.moovAdmin(email, r.fullName().trim(), r.locale()));
        String setPasswordUrl = addOwnerAndIssueSetPasswordLink(r.moovCenterId(), admin);
        outbox.enqueue(email, "admin-welcome", r.locale(), Map.of(
                "fullName", admin.getFullName(),
                "hours", tokens.linkHours(),
                "setPasswordUrl", setPasswordUrl));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void notifyAlreadyRegistered(String email, String locale) {
        outbox.enqueue(normalize(email), "register-existing", locale, Map.of(
                "loginUrl", urls.platform("/login"),
                "forgotUrl", urls.platform("/forgot-password")));
    }

    /** Gắn người này làm OWNER của trung tâm và cấp token đặt mật khẩu. @return link đặt mật khẩu cho email. */
    private String addOwnerAndIssueSetPasswordLink(java.util.UUID centerId, StaffUser owner) {
        jdbc.sql("""
                        INSERT INTO center_members (center_id, staff_user_id, role, status, joined_at)
                        VALUES (:center, :staff, 'OWNER', 'ACTIVE', now())""")
                .param("center", centerId)
                .param("staff", owner.getId())
                .update();
        String token = tokens.issue(owner.getId(), StaffTokenService.Purpose.SET_PASSWORD);
        return urls.platform("/set-password?token=" + token);
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
