package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Job dọn thông báo trong app (B15): chỉ xoá thông báo cũ hơn setting {@code notification.keep_days}, đã đọc hay chưa. */
@SpringBootTest
@AutoConfigureMockMvc
class InAppNotificationPurgerIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    InAppNotificationPurger purger;

    UUID student;
    UUID center;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        center = new StaffFixtures(mvc, jdbc, encoder).createCenter("center-a");
        student = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null).studentId();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    private void insert(String key, String age, boolean read) {
        jdbc.update("INSERT INTO student_notifications (student_id, center_id, kind, dedupe_key, created_at, read_at) VALUES (?, ?, 'RANK_UP', ?, now() - CAST(? AS interval), "
                + (read ? "now()" : "NULL") + ")", student, center, key, age);
    }

    @Test
    void deletesOnlyNotificationsOlderThanTheSetting() {
        insert("new", "1 day", false);
        insert("old", "61 days", false);
        insert("older", "200 days", true);
        assertThat(purger.runOnce()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT dedupe_key FROM student_notifications", String.class)).containsExactly("new");
    }

    @Test
    void staffNotificationsExpireByTheirLastChange() {
        for (String[] row : new String[][] {{"new", "1 day", "1 day"}, {"regrouped", "200 days", "2 days"}, {"old", "200 days", "61 days"}}) {
            jdbc.update("INSERT INTO staff_notifications (staff_user_id, area, center_id, kind, dedupe_key, created_at, updated_at) "
                    + "VALUES (gen_random_uuid(), 'CENTER', ?, 'ORDER_PAID', ?, now() - CAST(? AS interval), now() - CAST(? AS interval))", center, row[0], row[1], row[2]);
        }
        assertThat(purger.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT dedupe_key FROM staff_notifications ORDER BY dedupe_key", String.class)).containsExactly("new", "regrouped");
    }

    @Test
    void theRetentionIsASettingAndAHeldLockSkipsTheRun() {
        insert("a", "8 days", false);
        jdbc.update("UPDATE platform_settings SET value = '7' WHERE key = 'notification.keep_days'");
        try {
            // Instance khác giữ khoá advisory: bỏ qua, không xoá.
            try (var connection = jdbc.getDataSource().getConnection()) {
                connection.setAutoCommit(false);
                try (var statement = connection.createStatement()) {
                    statement.execute("SELECT pg_advisory_xact_lock(" + InAppNotificationPurger.LOCK_KEY + ")");
                    assertThat(purger.runOnce()).isZero();
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isEqualTo(1);
                }
                connection.rollback();
            }
            assertThat(purger.runOnce()).isEqualTo(1);
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '60' WHERE key = 'notification.keep_days'");
        }
    }

    @Test
    void manyOldRowsAreDeletedInBatches() {
        jdbc.update("INSERT INTO student_notifications (student_id, center_id, kind, dedupe_key, created_at) "
                + "SELECT ?, ?, 'RANK_UP', 'k' || g, now() - interval '90 days' FROM generate_series(1, ?) g", student, center, InAppNotificationPurger.BATCH + 17);
        assertThat(purger.runOnce()).isEqualTo(InAppNotificationPurger.BATCH + 17);
    }
}
