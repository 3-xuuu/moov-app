package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.learning.StreakRules;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Nhắc giữ chuỗi ngày học: chỉ em còn chuỗi, hôm nay chưa học, chuỗi chưa đứt, còn quyền học, đúng giờ của trung tâm; mỗi ngày một lần (thông báo và email); luật sống còn của chuỗi ở {@link StreakRules}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StreakReminderIT {

    private static final String TODAY = "(now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    StreakReminder reminder;
    final ObjectMapper json = new ObjectMapper();

    UUID center;
    UUID anna;
    UUID staff;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        center = fixtures.createCenter("center-a");
        staff = fixtures.createStaff("owner-a@example.com", "NONE");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null).studentId();
        jdbc.update("DELETE FROM email_outbox");
        // Mọi giờ đều là "giờ nhắc" để test không phụ thuộc đồng hồ.
        jdbc.update("UPDATE platform_settings SET value = to_jsonb(extract(hour FROM now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::int) WHERE key = 'gamification.streak_reminder_hour'");
        stats(3, 2);
        enroll("now() + interval '30 days'");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE platform_settings SET value = '18' WHERE key = 'gamification.streak_reminder_hour'");
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
    }

    @Test
    void aStudentWithALiveStreakWhoHasNotStudiedTodayGetsOneNotificationAndOneEmailPerDay() throws Exception {
        assertThat(reminder.runOnce()).isEqualTo(1);

        List<Map<String, Object>> notes = jdbc.queryForList("SELECT student_id, center_id, kind, params::text AS params FROM student_notifications");
        assertThat(notes).hasSize(1);
        assertThat(notes.get(0)).containsEntry("student_id", anna).containsEntry("center_id", center).containsEntry("kind", "STREAK_REMINDER");
        JsonNode params = json.readTree((String) notes.get(0).get("params"));
        assertThat(params.get("streak").asInt()).isEqualTo(3);
        // Học gần nhất 2 ngày trước, chịu nghỉ 7 ngày: còn 6 ngày (kể cả hôm nay) để giữ chuỗi.
        assertThat(params.get("daysLeft").asInt()).isEqualTo(6);

        List<Map<String, Object>> mails = jdbc.queryForList("SELECT to_email, template, locale, payload::text AS payload FROM email_outbox");
        assertThat(mails).hasSize(1);
        assertThat(mails.get(0)).containsEntry("to_email", "student1@example.com").containsEntry("template", "streak-reminder").containsEntry("locale", "vi");
        JsonNode payload = json.readTree((String) mails.get(0).get("payload"));
        assertThat(payload.get("streak").asInt()).isEqualTo(3);
        assertThat(payload.get("daysLeft").asInt()).isEqualTo(6);
        assertThat(payload.get("learnUrl").asText()).contains("center-a.app.moovpark.com");
        assertThat(jdbc.queryForObject("SELECT streak_reminded_on = " + TODAY + " FROM student_stats WHERE student_id = ?", Boolean.class, anna)).isTrue();

        // Chạy lại trong ngày: không nhắc hai lần.
        assertThat(reminder.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isEqualTo(1);

        // Ngày hôm sau (dòng chiếm đã ghi từ hôm qua, hôm qua có thông báo khác khoá chống trùng) thì nhắc lại: còn một ngày ít hơn.
        jdbc.update("DELETE FROM student_notifications");
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE student_stats SET streak_reminded_on = " + TODAY + " - 1, last_active_date = " + TODAY + " - 3");
        assertThat(reminder.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT (params ->> 'daysLeft')::int FROM student_notifications", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isEqualTo(1);
    }

    @Test
    void theLastDayToKeepTheStreakIsStillRemindedAndTheNextDayItIsNot() {
        jdbc.update("UPDATE student_stats SET last_active_date = " + TODAY + " - 7");
        assertThat(reminder.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT (params ->> 'daysLeft')::int FROM student_notifications", Integer.class)).isEqualTo(1);

        jdbc.update("DELETE FROM student_notifications");
        jdbc.update("UPDATE student_stats SET last_active_date = " + TODAY + " - 8, streak_reminded_on = NULL");
        assertThat(reminder.runOnce()).isZero();
    }

    @Test
    void nobodyIsRemindedWhoStudiedTodayHasNoStreakLostAccessOrIsAtAnInactiveCenter() {
        jdbc.update("UPDATE student_stats SET last_active_date = " + TODAY);
        assertThat(reminder.runOnce()).isZero();

        jdbc.update("UPDATE student_stats SET last_active_date = " + TODAY + " - 1, streak_current = 0");
        assertThat(reminder.runOnce()).isZero();

        jdbc.update("UPDATE student_stats SET streak_current = 3");
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day'");
        assertThat(reminder.runOnce()).isZero();

        jdbc.update("UPDATE enrollments SET access_end = now() + interval '5 days'");
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", center);
        assertThat(reminder.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isZero();
    }

    @Test
    void itOnlyRunsInTheCentersReminderHour() {
        int other = (jdbc.queryForObject("SELECT extract(hour FROM now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::int", Integer.class) + 5) % 24;
        jdbc.update("UPDATE platform_settings SET value = to_jsonb(?::int) WHERE key = 'gamification.streak_reminder_hour'", other);
        assertThat(reminder.runOnce()).isZero();
    }

    @Test
    void theStreakRuleKeepsTheStreakUpToTheGraceDays() {
        LocalDate today = LocalDate.of(2026, 12, 21);
        assertThat(StreakRules.alive(today, today, 7)).isTrue();
        assertThat(StreakRules.alive(today.minusDays(7), today, 7)).isTrue();
        assertThat(StreakRules.alive(today.minusDays(8), today, 7)).isFalse();
        assertThat(StreakRules.alive(null, today, 7)).isFalse();
        // grace = 1 là luật cũ: bỏ một ngày là đứt.
        assertThat(StreakRules.alive(today.minusDays(1), today, 1)).isTrue();
        assertThat(StreakRules.alive(today.minusDays(2), today, 1)).isFalse();
        assertThat(StreakRules.daysLeft(today.minusDays(7), today, 7)).isEqualTo(1);
        assertThat(StreakRules.daysLeft(today.minusDays(1), today, 7)).isEqualTo(7);
        assertThat(StreakRules.daysLeft(today.minusDays(8), today, 7)).isZero();
        // Ngày học gần nhất ở tương lai (trung tâm đổi múi giờ lùi): kẹp ở graceDays + 1, không ra "còn 9 ngày".
        assertThat(StreakRules.daysLeft(today.plusDays(2), today, 7)).isEqualTo(8);
    }

    private void stats(int streak, int daysAgo) {
        jdbc.update("INSERT INTO student_stats (student_id, center_id, xp_total, activities_completed, streak_current, streak_best, last_active_date) VALUES (?, ?, 10, 1, ?, ?, " + TODAY + " - ?)",
                anna, center, streak, streak, daysAgo);
    }

    private void enroll(String endSql) {
        UUID course = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, 'Starters', ?)", course, center, staff);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '10 days', " + endSql + ")", anna, center, course);
    }
}
