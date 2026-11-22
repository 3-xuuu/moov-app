package com.moovpark.moovapp.family.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Báo cáo tuần qua email (plan GĐ2 B16): đúng tối Chủ nhật theo giờ từng trung tâm, chỉ học sinh đã bật, mỗi (học sinh, trung tâm, tuần) một thư, không gửi
 * thư toàn số 0, bỏ qua tài khoản không có email, một instance một lúc.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WeeklyReportJobIT {

    /** Chủ nhật 15/11/2026, 20:00 giờ Việt Nam: tối Chủ nhật của tuần thứ Hai 09/11. */
    private static final Instant SUNDAY_EVENING = Instant.parse("2026-11-15T13:00:00Z");
    private static final String MONDAY = "2026-11-09";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    WeeklyReportJob job;
    @Autowired
    com.moovpark.moovapp.shared.crypto.PiiCipher pii;
    final ObjectMapper json = new ObjectMapper();

    UUID center;
    UUID anna;
    UUID course;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        center = fixtures.createCenter("center-a");
        UUID staff = fixtures.createStaff("owner-a@example.com", "NONE");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null).studentId();
        course = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, 'Starters', ?)", course, center, staff);
        enroll(anna, center);
        optIn(anna, true);
        studyOnMonday(anna, center, 5400, 10, 8); // 90 phút, 10 bài có điểm, 8 đúng
        jdbc.update("DELETE FROM email_outbox");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE platform_settings SET value = '19' WHERE key = 'parent.weekly_report_hour'");
    }

    @Test
    void aStudentWhoOptedInGetsOneReportOnSundayEveningWithTheWeeksNumbers() throws Exception {
        studyOnDay(anna, center, "2026-11-02", 3600, 4, 2); // tuần trước: 60 phút
        assertThat(job.runOnce(SUNDAY_EVENING)).isEqualTo(1);

        List<Map<String, Object>> mails = jdbc.queryForList("SELECT to_email, template, locale, payload::text AS payload FROM email_outbox");
        assertThat(mails).hasSize(1);
        assertThat(mails.get(0)).containsEntry("to_email", "student1@example.com").containsEntry("template", "parent-weekly-report").containsEntry("locale", "vi");
        JsonNode payload = json.readTree((String) mails.get(0).get("payload"));
        assertThat(payload.get("minutes").asInt()).isEqualTo(90);
        assertThat(payload.get("minutesDelta").asText()).isEqualTo("+30");
        assertThat(payload.get("accuracy").asText()).isEqualTo("80%");
        assertThat(payload.get("weekLabel").asText()).isEqualTo("09/11 – 15/11/2026");
        assertThat(payload.get("appUrl").asText()).contains("center-a.app.moovpark.com");
        assertThat(payload.get("lessonsDone").asInt()).isZero();
        assertThat(jdbc.queryForObject("SELECT week_start::text FROM parent_weekly_reports", String.class)).isEqualTo(MONDAY);
    }

    @Test
    void theSameWeekIsNeverSentTwiceAndANewWeekIsReportedAgain() {
        assertThat(job.runOnce(SUNDAY_EVENING)).isEqualTo(1);
        assertThat(job.runOnce(SUNDAY_EVENING)).isZero();
        assertThat(job.runOnce(SUNDAY_EVENING.plusSeconds(3600))).isZero(); // 21:00 cùng tối
        assertThat(count("email_outbox")).isEqualTo(1);
        studyOnDay(anna, center, "2026-11-16", 1200, 1, 1);
        assertThat(job.runOnce(SUNDAY_EVENING.plusSeconds(7 * 86_400))).isEqualTo(1); // Chủ nhật 22/11
        assertThat(count("email_outbox")).isEqualTo(2);
        assertThat(count("parent_weekly_reports")).isEqualTo(2);
    }

    @Test
    void nothingIsSentOutsideSundayEveningInTheCentersOwnTimeZone() {
        assertThat(job.runOnce(Instant.parse("2026-11-14T13:00:00Z"))).isZero(); // thứ Bảy 20:00
        assertThat(job.runOnce(Instant.parse("2026-11-15T10:00:00Z"))).isZero(); // Chủ nhật 17:00, trước 19:00
        assertThat(job.runOnce(Instant.parse("2026-11-16T13:00:00Z"))).isZero(); // thứ Hai 20:00
        assertThat(count("email_outbox")).isZero();
        assertThat(count("parent_weekly_reports")).isZero();
        // Trung tâm ở múi giờ khác: cùng một khoảnh khắc nhưng mỗi nơi một giờ địa phương.
        jdbc.update("UPDATE centers SET timezone = 'Pacific/Honolulu' WHERE id = ?", center); // UTC-10: Chủ nhật 03:00
        assertThat(job.runOnce(SUNDAY_EVENING)).isZero();
        jdbc.update("UPDATE centers SET timezone = 'Asia/Tokyo' WHERE id = ?", center); // UTC+9: Chủ nhật 22:00
        assertThat(job.runOnce(SUNDAY_EVENING)).isEqualTo(1);
    }

    @Test
    void theHourIsASetting() {
        jdbc.update("UPDATE platform_settings SET value = '21' WHERE key = 'parent.weekly_report_hour'");
        assertThat(job.runOnce(SUNDAY_EVENING)).isZero(); // 20:00 < 21:00
        assertThat(job.runOnce(SUNDAY_EVENING.plusSeconds(3600))).isEqualTo(1);
    }

    @Test
    void onlyStudentsWhoTurnedItOnGetAReport() {
        optIn(anna, false);
        assertThat(job.runOnce(SUNDAY_EVENING)).isZero();
        assertThat(count("parent_weekly_reports")).isZero();
        jdbc.update("DELETE FROM student_parent_settings");
        assertThat(job.runOnce(SUNDAY_EVENING)).isZero(); // mặc định là tắt
    }

    @Test
    void aWeekWithNoLearningAtThatCenterIsClaimedButNoEmptyReportIsSent() {
        jdbc.update("DELETE FROM study_days");
        assertThat(job.runOnce(SUNDAY_EVENING)).isZero();
        assertThat(count("email_outbox")).isZero();
        assertThat(count("parent_weekly_reports")).isEqualTo(1); // đã xét tuần này: không hỏi lại mỗi giờ
    }

    @Test
    void aStudentIsReportedPerCenterWhereTheyLearnedAndEnglishAccountsGetEnglish() throws Exception {
        UUID centerB = new StaffFixtures(mvc, jdbc, encoder).createCenter("center-b");
        UUID second = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) SELECT ?, ?, 'Movers', created_by FROM courses WHERE id = ?", second, centerB, course);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna, centerB, second);
        studyOnMonday(anna, centerB, 600, 2, 2);
        jdbc.update("UPDATE students SET locale = 'en' WHERE id = ?", anna);
        assertThat(job.runOnce(SUNDAY_EVENING)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT locale FROM email_outbox", String.class)).containsExactly("en", "en");
        assertThat(jdbc.queryForList("SELECT payload->>'appUrl' FROM email_outbox", String.class)).anyMatch(u -> u.contains("center-a")).anyMatch(u -> u.contains("center-b"));
    }

    @Test
    void accountsWithoutAUsableEmailAreSkippedAndDoNotStopTheOthers() throws Exception {
        UUID disabled = student("disabled");
        jdbc.update("UPDATE students SET disabled_at = now() WHERE id = ?", disabled);
        UUID broken = student("broken");
        jdbc.update("UPDATE students SET email_enc = decode('0102030405060708090a0b0c0d0e0f1011121314', 'hex') WHERE id = ?", broken);
        UUID phoneOnly = UUID.randomUUID();
        jdbc.update("INSERT INTO students (id, phone_enc, phone_idx, locale) VALUES (?, decode('00', 'hex'), 'phone-only', 'vi')", phoneOnly);
        for (UUID s : List.of(disabled, broken, phoneOnly)) {
            enroll(s, center);
            optIn(s, true);
            studyOnMonday(s, center, 600, 1, 1);
        }
        assertThat(job.runOnce(SUNDAY_EVENING)).isEqualTo(1); // chỉ Anna
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox", String.class)).containsExactly("student1@example.com");
    }

    @Test
    void oneFailingStudentDoesNotRollBackTheOthersAndIsRetriedNextRun() throws Exception {
        UUID second = student("second");
        enroll(second, center);
        optIn(second, true);
        studyOnMonday(second, center, 600, 1, 1);
        // Địa chỉ dài quá cột to_email: câu xếp thư của em này lỗi.
        jdbc.update("UPDATE students SET email_enc = ? WHERE id = ?", pii.encrypt("students.email", "x".repeat(400) + "@example.com"), second);
        assertThat(job.runOnce(SUNDAY_EVENING)).isEqualTo(1); // Anna vẫn được gửi
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox", String.class)).containsExactly("student1@example.com");
        // Cặp lỗi bị rollback cả câu chiếm: lượt sau (cùng tối) thử lại thay vì mất tuần đó.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM parent_weekly_reports WHERE student_id = ?", Long.class, second)).isZero();
    }

    @Test
    void oldClaimRowsAreCleanedAtTheEndOfARun() {
        jdbc.update("INSERT INTO parent_weekly_reports (student_id, center_id, week_start) VALUES (?, ?, '2026-08-03'), (?, ?, '2026-11-02')", anna, center, anna, center);
        job.runOnce(SUNDAY_EVENING);
        assertThat(jdbc.queryForList("SELECT week_start::text FROM parent_weekly_reports ORDER BY 1", String.class)).containsExactly("2026-11-02", MONDAY);
    }

    @Test
    void manyStudentsAreScannedAcrossPages() {
        int extra = WeeklyReportJob.PAGE + 40;
        jdbc.update("INSERT INTO students (phone_enc, phone_idx, locale) SELECT decode('00', 'hex'), 'bulk-' || g, 'vi' FROM generate_series(1, ?) g", extra);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) SELECT id, ?, ?, now() - interval '1 day', now() + interval '30 days' FROM students WHERE phone_idx LIKE 'bulk-%'", center, course);
        jdbc.update("INSERT INTO student_parent_settings (student_id, weekly_report) SELECT id, true FROM students WHERE phone_idx LIKE 'bulk-%'");
        assertThat(job.runOnce(SUNDAY_EVENING)).isEqualTo(1); // chỉ Anna có email; mọi em khác được xét đúng một lần
        assertThat(count("parent_weekly_reports")).isEqualTo(extra + 1);
        assertThat(job.runOnce(SUNDAY_EVENING)).isZero();
    }

    @Test
    void aRepeatRunTheSameEveningOpensNoTransactionPerAlreadyClaimedPair() throws Exception {
        int extra = WeeklyReportJob.PAGE - 20;
        jdbc.update("INSERT INTO students (phone_enc, phone_idx, locale) SELECT decode('00', 'hex'), 'bulk-' || g, 'vi' FROM generate_series(1, ?) g", extra);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) SELECT id, ?, ?, now() - interval '1 day', now() + interval '30 days' FROM students WHERE phone_idx LIKE 'bulk-%'", center, course);
        jdbc.update("INSERT INTO student_parent_settings (student_id, weekly_report) SELECT id, true FROM students WHERE phone_idx LIKE 'bulk-%'");
        job.runOnce(SUNDAY_EVENING);
        assertThat(count("parent_weekly_reports")).isEqualTo(extra + 1);
        // Job chạy mỗi giờ suốt tối Chủ nhật: lượt sau thấy mọi cặp đã chiếm bằng MỘT câu SELECT, không mở một transaction riêng cho từng cặp.
        int repeat = com.moovpark.moovapp.testsupport.QueryCounter.count(() -> assertThat(job.runOnce(SUNDAY_EVENING.plusSeconds(3600))).isZero());
        assertThat(repeat).isLessThan(30);
    }

    @Test
    void anotherInstanceHoldingTheLockMakesTheRunSkip() throws Exception {
        try (var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SELECT pg_advisory_xact_lock(" + WeeklyReportJob.LOCK_KEY + ")");
                assertThat(job.runOnce(SUNDAY_EVENING)).isZero();
                assertThat(count("parent_weekly_reports")).isZero();
            }
            connection.rollback();
        }
        assertThat(job.runOnce(SUNDAY_EVENING)).isEqualTo(1);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void optIn(UUID student, boolean on) {
        jdbc.update("INSERT INTO student_parent_settings (student_id, weekly_report) VALUES (?, ?) ON CONFLICT (student_id) DO UPDATE SET weekly_report = EXCLUDED.weekly_report", student, on);
    }

    private void enroll(UUID student, UUID centerId) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days') ON CONFLICT DO NOTHING",
                student, centerId, course);
    }

    private void studyOnMonday(UUID student, UUID centerId, int seconds, int scored, int correct) {
        studyOnDay(student, centerId, MONDAY, seconds, scored, correct);
    }

    private void studyOnDay(UUID student, UUID centerId, String day, int seconds, int scored, int correct) {
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done, active_ms, scored_done, first_correct) VALUES (?, ?, CAST(? AS date), gen_random_uuid(), ?, ?, ?, ?, ?)",
                student, centerId, day, course, scored, seconds * 1000, scored, correct);
    }

    /** Tài khoản có email đọc được (mượn mã hoá của Anna, đổi blind index). */
    private UUID student(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO students (id, email_enc, email_idx, locale) SELECT ?, email_enc, ?, locale FROM students WHERE id = ?", id, "idx-" + name, anna);
        return id;
    }
}
