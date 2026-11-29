package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Job dọn {@code study_days} (G0f): chỉ xoá ngày cũ hơn setting {@code learning.study_days_keep_days}, giữ ngày trong hạn; instance khác giữ khoá thì bỏ qua. */
@SpringBootTest
class StudyDaysPurgerIT {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    StudyDaysPurger purger;

    private UUID center;
    private UUID student;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        center = jdbc.queryForObject("INSERT INTO centers (slug, name) VALUES ('study-purge', 'Center study-purge') RETURNING id", UUID.class);
        student = jdbc.queryForObject("INSERT INTO students (phone_enc, phone_idx) VALUES ('x', 'study-purge-idx') RETURNING id", UUID.class);
    }

    @AfterEach
    void tearDown() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void purgesOnlyDaysOlderThanTheRetentionSetting() {
        int keep = keepDays();
        insert("current_date");
        insert("current_date - " + (keep - 1));
        insert("current_date - " + (keep + 2));

        assertThat(purger.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM study_days", Integer.class)).isEqualTo(2);
        assertThat(purger.runOnce()).isZero();
    }

    @Test
    void theDefaultIsTwoYearsSoItOutlastsAnEnrollmentPlusOneExtensionAndTheLongestHistoryRange() {
        // 366 là trần của learning.history_max_days (SettingValidator): lịch sử học không bao giờ hỏi khoảng đã bị xoá.
        assertThat(keepDays()).isEqualTo(730).isGreaterThan(366);
    }

    @Test
    void manyOldRowsAreDeletedInBatches() {
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done) "
                + "SELECT ?, ?, current_date - ?, gen_random_uuid(), gen_random_uuid(), 1 FROM generate_series(1, ?)", student, center, keepDays() + 30, StudyDaysPurger.BATCH + 17);
        insert("current_date");

        assertThat(purger.runOnce()).isEqualTo(StudyDaysPurger.BATCH + 17);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM study_days", Integer.class)).isEqualTo(1);
    }

    @Test
    void aHeldLockSkipsTheRun() {
        insert("current_date - " + (keepDays() + 5));
        try (var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                // Instance khác giữ khoá advisory: bỏ qua, không xoá.
                statement.execute("SELECT pg_advisory_xact_lock(" + StudyDaysPurger.LOCK_KEY + ")");
                assertThat(purger.runOnce()).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM study_days", Integer.class)).isEqualTo(1);
            }
            connection.rollback();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        assertThat(purger.runOnce()).isEqualTo(1);
    }

    private int keepDays() {
        return jdbc.queryForObject("SELECT (value #>> '{}')::int FROM platform_settings WHERE key = 'learning.study_days_keep_days'", Integer.class);
    }

    private void insert(String dayExpr) {
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done) VALUES (?, ?, " + dayExpr + ", gen_random_uuid(), gen_random_uuid(), 1)", student, center);
    }
}
