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
        String email = r.email().trim().toLowerCase(Locale.ROOT);
        // saveAndFlush: email trùng thì lỗi ngay tại đây (ux_staff_users_email), không đợi tới lúc commit.
        StaffUser owner = users.saveAndFlush(new StaffUser(email, r.fullName().trim(), r.locale()));
        jdbc.sql("""
                        INSERT INTO center_members (center_id, staff_user_id, role, status, joined_at)
                        VALUES (:center, :staff, 'OWNER', 'ACTIVE', now())""")
                .param("center", r.centerId())
                .param("staff", owner.getId())
                .update();

        String token = tokens.issue(owner.getId(), StaffTokenService.Purpose.SET_PASSWORD);
        outbox.enqueue(email, "owner-welcome", r.locale(), Map.of(
                "fullName", owner.getFullName(),
                "centerName", r.centerName(),
                "centerUrl", urls.center(r.centerSlug(), "/admin"),
                "setPasswordUrl", urls.platform("/set-password?token=" + token)));
    }
}
