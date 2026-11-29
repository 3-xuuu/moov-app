package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Job dọn {@code weekly_xp} (nợ kỹ thuật B5): chỉ xoá tuần cũ hơn setting {@code leaderboard.keep_weeks}, giữ tuần hiện tại. */
@SpringBootTest
class WeeklyXpPurgerIT {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    WeeklyXpPurger purger;

    @BeforeEach
    @AfterEach
    void reset() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void purgesOnlyWeeksOlderThanTheRetentionSetting() {
        UUID center = jdbc.queryForObject("INSERT INTO centers (slug, name) VALUES ('xp-purge', 'Center xp-purge') RETURNING id", UUID.class);
        UUID student = jdbc.queryForObject("INSERT INTO students (phone_enc, phone_idx) VALUES ('x', 'purge-idx') RETURNING id", UUID.class);
        UUID course = UUID.randomUUID();
        int keep = jdbc.queryForObject("SELECT (value #>> '{}')::int FROM platform_settings WHERE key = 'leaderboard.keep_weeks'", Integer.class);
        // Tuần hiện tại, tuần sát mốc giữ (còn trong hạn) và tuần ngay ngoài mốc (phải bị xoá).
        insert(center, student, course, "current_date");
        insert(center, student, course, "current_date - make_interval(weeks => " + (keep - 1) + ")");
        insert(center, student, course, "current_date - make_interval(weeks => " + (keep + 1) + ")");

        assertThat(purger.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_xp", Integer.class)).isEqualTo(2);
        assertThat(purger.runOnce()).isZero();
    }

    @Test
    void aHeldLockSkipsTheRun() {
        UUID center = jdbc.queryForObject("INSERT INTO centers (slug, name) VALUES ('xp-purge-lock', 'Center xp-purge-lock') RETURNING id", UUID.class);
        UUID student = jdbc.queryForObject("INSERT INTO students (phone_enc, phone_idx) VALUES ('x', 'purge-lock-idx') RETURNING id", UUID.class);
        int keep = jdbc.queryForObject("SELECT (value #>> '{}')::int FROM platform_settings WHERE key = 'leaderboard.keep_weeks'", Integer.class);
        insert(center, student, UUID.randomUUID(), "current_date - make_interval(weeks => " + (keep + 1) + ")");
        try (var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                // Instance khác giữ khoá advisory: bỏ qua, không xoá.
                statement.execute("SELECT pg_advisory_xact_lock(" + WeeklyXpPurger.LOCK_KEY + ")");
                assertThat(purger.runOnce()).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_xp", Integer.class)).isEqualTo(1);
            }
            connection.rollback();
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        assertThat(purger.runOnce()).isEqualTo(1);
    }

    private void insert(UUID center, UUID student, UUID course, String weekExpr) {
        jdbc.update("INSERT INTO weekly_xp (center_id, week_start, student_id, course_id, xp) VALUES (?, " + weekExpr + ", ?, ?, 10)",
                center, student, course);
    }
}
