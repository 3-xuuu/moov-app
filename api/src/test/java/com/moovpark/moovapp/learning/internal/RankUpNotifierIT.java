package com.moovpark.moovapp.learning.internal;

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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Job báo lên hạng (plan GĐ2 B15): chụp hạng tuần mỗi ngày, báo em tăng từ {@code leaderboard.rank_up_min} bậc so với lần chụp trước. Lần chụp
 * đầu của tuần không báo, em không biệt danh không có hạng, chỉ tuần đang diễn ra, trung tâm tắt bảng xếp hạng thì bỏ qua, không báo hai lần.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RankUpNotifierIT {

    private static final String THIS_WEEK = "date_trunc('week', now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    RankUpNotifier notifier;

    UUID center;
    /** Năm em có biệt danh S1 đến S5, XP 500, 400, 300, 200, 100: hạng 1 đến 5. */
    final List<UUID> students = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        center = new StaffFixtures(mvc, jdbc, encoder).createCenter("center-a");
        StudentFixtures fixtures = new StudentFixtures(mvc, jdbc, outbox);
        int[] xp = {500, 400, 300, 200, 100};
        for (int i = 0; i < 5; i++) {
            UUID id = fixtures.login("student" + (i + 1) + "@example.com", null).studentId();
            students.add(id);
            jdbc.update("INSERT INTO student_stats (student_id, center_id, nickname) VALUES (?, ?, ?)", id, center, "S" + (i + 1));
            xp(i, xp[i], THIS_WEEK);
        }
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void theFirstSnapshotOfTheWeekRecordsRanksAndNotifiesNobody() {
        assertThat(notifier.runOnce()).isZero();
        assertThat(jdbc.queryForList("SELECT rank FROM weekly_rank_snapshots ORDER BY rank", Integer.class)).containsExactly(1, 2, 3, 4, 5);
        assertThat(rankOf(0)).isEqualTo(1);
        assertThat(rankOf(4)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isZero();
    }

    @Test
    void aStudentWhoClimbsEnoughPlacesBetweenSnapshotsIsToldOnce() {
        notifier.runOnce();
        xp(4, 500, THIS_WEEK); // S5: 100 + 500 = 600, từ hạng 5 lên hạng 1 (4 bậc)
        assertThat(notifier.runOnce()).isEqualTo(1);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT student_id, center_id, kind, params::text AS params, dedupe_key FROM student_notifications");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("student_id", students.get(4)).containsEntry("center_id", center).containsEntry("kind", "RANK_UP");
        assertThat((String) rows.get(0).get("params")).contains("\"from\": 5").contains("\"to\": 1");
        assertThat(rankOf(4)).isEqualTo(1);
        assertThat(rankOf(0)).isEqualTo(2);
        // Chạy lại trong ngày: hạng đã bằng lần chụp, không còn gì để báo.
        assertThat(notifier.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isEqualTo(1);
    }

    @Test
    void aSmallerClimbIsNotNewsAndTheMinimumIsASetting() {
        notifier.runOnce();
        xp(3, 250, THIS_WEEK); // S4: 200 + 250 = 450, từ hạng 4 lên hạng 2 (2 bậc)
        assertThat(notifier.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isZero();
        assertThat(rankOf(3)).isEqualTo(2); // hạng vẫn được chụp mới

        // Cùng cảnh nhưng ngưỡng 2: lần chụp trước là bản đầu tiên, S4 lên 2 bậc thì được báo.
        jdbc.update("DELETE FROM weekly_rank_snapshots");
        jdbc.update("DELETE FROM weekly_xp");
        int[] xp = {500, 400, 300, 200, 100};
        for (int i = 0; i < 5; i++) {
            xp(i, xp[i], THIS_WEEK);
        }
        notifier.runOnce();
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'leaderboard.rank_up_min'");
        try {
            xp(3, 250, THIS_WEEK);
            assertThat(notifier.runOnce()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT student_id FROM student_notifications", UUID.class)).isEqualTo(students.get(3));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'leaderboard.rank_up_min'");
        }
    }

    @Test
    void studentsWithoutANicknameHaveNoRankAndDoNotShiftOthersDown() {
        jdbc.update("UPDATE student_stats SET nickname = NULL WHERE student_id = ?", students.get(0));
        notifier.runOnce();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_rank_snapshots WHERE student_id = ?", Long.class, students.get(0))).isZero();
        assertThat(rankOf(1)).isEqualTo(1);
    }

    @Test
    void aStudentWhoDropsOutOfTheBoardAndComesBackIsNotComparedWithAStaleRank() {
        notifier.runOnce(); // S5 hạng 5
        jdbc.update("UPDATE student_stats SET leaderboard_hidden = true WHERE student_id = ?", students.get(4));
        notifier.runOnce();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_rank_snapshots WHERE student_id = ?", Long.class, students.get(4))).isZero();
        jdbc.update("UPDATE student_stats SET leaderboard_hidden = false WHERE student_id = ?", students.get(4));
        xp(4, 900, THIS_WEEK); // quay lại ở hạng 1
        assertThat(notifier.runOnce()).isZero(); // không báo "từ hạng 5 lên hạng 1" dựa trên lần chụp cũ
        // Cả bảng rỗng thì dọn hết lần chụp của tuần.
        jdbc.update("UPDATE student_stats SET nickname = NULL WHERE center_id = ?", center);
        notifier.runOnce();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_rank_snapshots", Long.class)).isZero();
    }

    @Test
    void aStudentWhoJoinsTheBoardLaterIsNotAnnouncedFromNowhere() {
        jdbc.update("UPDATE student_stats SET nickname = NULL WHERE student_id = ?", students.get(4));
        notifier.runOnce();
        jdbc.update("UPDATE student_stats SET nickname = 'S5' WHERE student_id = ?", students.get(4));
        xp(4, 900, THIS_WEEK);
        assertThat(notifier.runOnce()).isZero(); // chưa có hạng trước để so
        assertThat(rankOf(4)).isEqualTo(1);
    }

    @Test
    void lastWeeksRanksAreNeitherSnapshottedNorCompared() {
        jdbc.update("DELETE FROM weekly_xp");
        for (int i = 0; i < 5; i++) {
            xp(i, 100 * (5 - i), THIS_WEEK + " - 7");
        }
        assertThat(notifier.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_rank_snapshots", Long.class)).isZero();
    }

    @Test
    void aCenterWithTheLeaderboardOffIsSkippedAndOldSnapshotsAreCleaned() {
        jdbc.update("UPDATE centers SET leaderboard_enabled = false WHERE id = ?", center);
        assertThat(notifier.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_rank_snapshots", Long.class)).isZero();
        jdbc.update("INSERT INTO weekly_rank_snapshots (center_id, week_start, student_id, rank, snapshot_on) VALUES (?, " + THIS_WEEK + " - 60, ?, 1, current_date)", center, students.get(0));
        notifier.runOnce();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_rank_snapshots", Long.class)).isZero(); // tuần quá cũ bị dọn
    }

    @Test
    void anotherInstanceHoldingTheLockMakesTheRunSkipWithoutSnapshotting() throws Exception {
        try (var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SELECT pg_advisory_xact_lock(" + RankUpNotifier.LOCK_KEY + ")");
                assertThat(notifier.runOnce()).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_rank_snapshots", Long.class)).isZero();
            }
            connection.rollback();
        }
    }

    private void xp(int student, int xp, String weekSql) {
        jdbc.update("INSERT INTO weekly_xp (center_id, week_start, student_id, course_id, xp) VALUES (?, " + weekSql + ", ?, ?, ?) "
                + "ON CONFLICT (center_id, week_start, student_id, course_id) DO UPDATE SET xp = weekly_xp.xp + EXCLUDED.xp",
                center, students.get(student), UUID.fromString("00000000-0000-0000-0000-000000000001"), xp);
    }

    private int rankOf(int student) {
        return jdbc.queryForObject("SELECT rank FROM weekly_rank_snapshots WHERE student_id = ?", Integer.class, students.get(student));
    }
}
