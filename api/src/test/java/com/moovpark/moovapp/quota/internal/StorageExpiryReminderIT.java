package com.moovpark.moovapp.quota.internal;

import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Email nhắc gói dung lượng sắp hết hạn (V150). */
@SpringBootTest
@AutoConfigureMockMvc
class StorageExpiryReminderIT {

    private static final long GB = 1L << 30;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    StorageExpiryReminder reminder;

    UUID centerA;
    UUID centerB;
    UUID ownerA;
    UUID ownerB;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = fixtures.createStaff("owner-a@example.com", "NONE");
        ownerB = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerA, ownerA, "OWNER", "ACTIVE");
        fixtures.addMember(centerA, fixtures.createStaff("teacher-a@example.com", "NONE"), "TEACHER", "ACTIVE");
        fixtures.addMember(centerB, ownerB, "OWNER", "ACTIVE");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
    }

    @Test
    void theOwnerIsRemindedOnceAtEachMilestone() {
        UUID pack = pack(centerA, ownerA, GB, 365, 31);
        assertThat(reminder.runOnce()).as("chưa tới mốc 30 ngày").isZero();

        expireIn(pack, 29);
        assertThat(reminder.runOnce()).isEqualTo(1);
        assertThat(reminder.runOnce()).as("chạy lại không gửi lần hai").isZero();
        expireIn(pack, 8);
        assertThat(reminder.runOnce()).isZero();
        expireIn(pack, 6);
        assertThat(reminder.runOnce()).isEqualTo(1);
        assertThat(reminder.runOnce()).isZero();
        expireIn(pack, -1);
        assertThat(reminder.runOnce()).isZero();

        assertThat(StaffNoticeRows.of(jdbc, "STORAGE_EXPIRING")).as("mỗi mốc một thông báo, chỉ chủ trung tâm").hasSize(2).allSatisfy(row -> {
            assertThat(row).containsEntry("email", "owner-a@example.com").containsEntry("owner_only", true);
            assertThat(row.get("params").toString()).contains("\"bytes\"", "\"expiresAt\"", "\"packs\": 1");
        });
        List<Map<String, Object>> mails = mails();
        assertThat(mails).hasSize(2).allSatisfy(mail -> {
            assertThat(mail.get("to_email")).as("chỉ chủ trung tâm").isEqualTo("owner-a@example.com");
            assertThat(mail.get("url").toString()).contains("center-a.").endsWith("/admin/wallet");
            assertThat(mail.get("after_limit")).isEqualTo("500 MB");
        });
    }

    @Test
    void packsReachingAMilestoneTogetherShareOneEmailAndOtherPacksStillCount() {
        pack(centerA, ownerA, GB, 365, 20);
        pack(centerA, ownerA, 2 * GB, 365, 5);
        pack(centerA, ownerA, GB, 365, 200);
        pack(centerB, ownerB, GB, 365, 300);
        assertThat(reminder.runOnce()).isEqualTo(1);
        Map<String, Object> mail = mails().getFirst();
        assertThat(mail.get("packs").toString()).matches("2 GB \\(.+\\), 1 GB \\(.+\\)");
        assertThat(mail.get("before_limit").toString()).matches("4[.,]5 GB");
        assertThat(mail.get("after_limit").toString()).matches("1[.,]5 GB");
        assertThat(jdbc.queryForList("SELECT expiry_reminded_days FROM quota_purchases ORDER BY expires_at", Integer.class)).containsExactly(7, 30, null, null);
    }

    @Test
    void shortPacksSkipTheFarMilestoneAndASuspendedCenterIsRemindedAfterItReopens() {
        UUID monthly = pack(centerA, ownerA, GB, 30, 29);
        assertThat(reminder.runOnce()).as("gói một tháng vừa mua").isZero();
        jdbc.update("UPDATE quota_purchases SET created_at = now() - interval '24 days', expires_at = now() + interval '6 days' WHERE id = ?", monthly);
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        assertThat(reminder.runOnce()).isZero();
        jdbc.update("UPDATE centers SET status = 'ACTIVE' WHERE id = ?", centerA);
        assertThat(reminder.runOnce()).isEqualTo(1);
    }

    @Test
    void sizesReadLikeTheWalletScreen() {
        assertThat(StorageExpiryReminder.size(GB * 5 / 2, Locale.forLanguageTag("vi"))).isEqualTo("2,5 GB");
        assertThat(StorageExpiryReminder.size(524_288_000, Locale.ENGLISH)).isEqualTo("500 MB");
    }

    private UUID pack(UUID center, UUID staff, long bytes, int lifetimeDays, int daysLeft) {
        return jdbc.queryForObject("""
                INSERT INTO quota_purchases (center_id, request_id, kind, quantity, credits, storage_bytes, created_at, expires_at, purchased_by)
                VALUES (?, gen_random_uuid(), 'STORAGE', 1, 12, ?, now() + make_interval(days => ?), now() + make_interval(days => ?), ?) RETURNING id""", UUID.class,
                center, bytes, daysLeft - lifetimeDays, daysLeft, staff);
    }

    private void expireIn(UUID pack, int days) {
        jdbc.update("UPDATE quota_purchases SET expires_at = now() + make_interval(days => ?) WHERE id = ?", days, pack);
    }

    private List<Map<String, Object>> mails() {
        return jdbc.queryForList("""
                SELECT to_email, payload ->> 'packs' AS packs, payload ->> 'limitNow' AS before_limit, payload ->> 'limitAfter' AS after_limit, payload ->> 'walletUrl' AS url
                  FROM email_outbox WHERE template = 'storage-pack-expiring' ORDER BY created_at""");
    }
}
