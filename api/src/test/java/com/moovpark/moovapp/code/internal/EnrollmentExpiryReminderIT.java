package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.CourseTranslations;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Job nhắc khoá sắp hết hạn (plan GĐ2 B15): mốc ngày theo setting, mỗi (quyền học, hạn, mốc) nhắc một lần, gia hạn xong thì nhắc lại theo hạn
 * mới, thông báo trong app luôn có còn email chỉ khi tài khoản có email chưa bị khoá, quét nhiều lô, một instance một lúc.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EnrollmentExpiryReminderIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    EnrollmentExpiryReminder reminder;
    @Autowired
    PiiCipher pii;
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
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, 'Starters <A1>', ?)", course, center, staff);
        jdbc.update("DELETE FROM email_outbox");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
    }

    /** Bé tự tạo tài khoản bằng mã thẻ (Nhóm 19) không có email lẫn SĐT: vẫn được thông báo trong app, không có thư, không làm hỏng lượt nhắc của em khác. */
    @Test
    void aStudentWithOnlyAUsernameIsRemindedInTheAppWithoutAnEmail() {
        UUID kid = jdbc.queryForObject("INSERT INTO students (username_enc, username_idx) VALUES (?, 'kid-idx') RETURNING id", UUID.class,
                pii.encrypt("students.username", "cao4827"));
        enroll(kid, "now() + interval '5 days'");
        enroll(anna, "now() + interval '5 days'");

        assertThat(reminder.runOnce()).isEqualTo(2);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications WHERE student_id = ?", Long.class, kid)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox", String.class)).containsExactly("student1@example.com");
    }

    // ── Mốc và cửa sổ ─────────────────────────────────────────────────────────

    @Test
    void aCourseEndingWithinTheFirstMilestoneIsRemindedOnceInTheAppAndByEmail() throws Exception {
        enroll(anna, "now() + interval '5 days'");
        assertThat(reminder.runOnce()).isEqualTo(1);

        List<Map<String, Object>> notes = jdbc.queryForList("SELECT student_id, center_id, kind, params::text AS params FROM student_notifications");
        assertThat(notes).hasSize(1);
        assertThat(notes.get(0)).containsEntry("student_id", anna).containsEntry("center_id", center).containsEntry("kind", "COURSE_EXPIRING");
        JsonNode params = json.readTree((String) notes.get(0).get("params"));
        assertThat(params.get("courseTitle").asText()).isEqualTo("Starters <A1>");
        assertThat(params.get("daysLeft").asInt()).isEqualTo(5);
        assertThat(params.get("courseId").asText()).isEqualTo(course.toString());
        assertThat(params.has("accessEnd")).isTrue();

        List<Map<String, Object>> mails = jdbc.queryForList("SELECT to_email, template, locale, payload::text AS payload FROM email_outbox");
        assertThat(mails).hasSize(1);
        assertThat(mails.get(0)).containsEntry("to_email", "student1@example.com").containsEntry("template", "course-expiring").containsEntry("locale", "vi");
        JsonNode payload = json.readTree((String) mails.get(0).get("payload"));
        assertThat(payload.get("courses")).hasSize(1);
        assertThat(payload.at("/courses/0/courseTitle").asText()).isEqualTo("Starters <A1>");
        assertThat(payload.at("/courses/0/daysLeft").asInt()).isEqualTo(5);
        assertThat(payload.get("activateUrl").asText()).contains("center-a.app.moovpark.com/activate");
        assertThat(payload.at("/courses/0/accessEnd").asText()).matches("\\d{2}/\\d{2}/\\d{4}");
        assertThat(payload.get("centerName").asText()).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT days_before FROM enrollment_expiry_reminders", Integer.class)).isEqualTo(7);

        // Chạy lại: đã nhắc, không nhắc hai lần (thông báo, thư, dòng chiếm).
        assertThat(reminder.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isEqualTo(1);
    }

    @Test
    void theWindowsDoNotOverlapSoAMilestoneIsOnlyUsedInsideItsOwnRange() {
        enroll(anna, "now() + interval '20 hours'");
        assertThat(reminder.runOnce()).isEqualTo(1);
        // Còn 20 giờ: thuộc cửa sổ của mốc 1 ngày (0, 1], không phải mốc 7 ngày (1, 7].
        assertThat(jdbc.queryForList("SELECT days_before FROM enrollment_expiry_reminders", Integer.class)).containsExactly(1);
        assertThat(jdbc.queryForObject("SELECT (params ->> 'daysLeft')::int FROM student_notifications", Integer.class)).isEqualTo(1);
    }

    @Test
    void aReminderAtAnEarlierMilestoneDoesNotBlockTheLaterOne() {
        enroll(anna, "now() + interval '20 hours'");
        jdbc.update("INSERT INTO enrollment_expiry_reminders (student_id, center_id, course_id, access_end, days_before, sent_at) SELECT student_id, center_id, course_id, access_end, 7, now() - interval '5 days' FROM enrollments");
        assertThat(reminder.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT days_before FROM enrollment_expiry_reminders ORDER BY days_before", Integer.class)).containsExactly(1, 7);
    }

    /** Moov admin đổi mốc ở màn Giới hạn: em đã được nhắc trong cửa sổ của mốc mới thì không nhận thêm thông báo và thư lần nữa. */
    @Test
    void changingTheMilestonesDoesNotRemindTheSameStudentAgain() {
        enroll(anna, "now() + interval '5 days'");
        assertThat(reminder.runOnce()).isEqualTo(1);
        jdbc.update("UPDATE platform_settings SET value = '[10, 1]' WHERE key = 'enrollment.expiry_reminder_days'");
        try {
            enroll(student("bob"), "now() + interval '9 days'");
            assertThat(reminder.runOnce()).as("chỉ Bob, em chưa được nhắc lần nào").isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications WHERE student_id = ?", Long.class, anna)).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '[7, 1]' WHERE key = 'enrollment.expiry_reminder_days'");
        }
    }

    @Test
    void farExpiredAndOutOfWindowEnrollmentsAreIgnored() {
        enroll(anna, "now() + interval '9 days'");
        UUID bob = student("bob");
        enroll(bob, "now() - interval '1 hour'");
        assertThat(reminder.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isZero();
    }

    @Test
    void renewingChangesTheEndSoTheReminderComesAgainForTheNewEnd() {
        enroll(anna, "now() + interval '5 days'");
        assertThat(reminder.runOnce()).isEqualTo(1);
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '6 days' WHERE student_id = ?", anna);
        assertThat(reminder.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isEqualTo(2);
    }

    @Test
    void theMilestonesAreASetting() {
        jdbc.update("UPDATE platform_settings SET value = '[3]' WHERE key = 'enrollment.expiry_reminder_days'");
        try {
            enroll(anna, "now() + interval '5 days'");
            assertThat(reminder.runOnce()).isZero();
            jdbc.update("UPDATE enrollments SET access_end = now() + interval '2 days'");
            assertThat(reminder.runOnce()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT days_before FROM enrollment_expiry_reminders", Integer.class)).isEqualTo(3);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '[7, 1]' WHERE key = 'enrollment.expiry_reminder_days'");
        }
    }

    // ── Người nhận ────────────────────────────────────────────────────────────

    @Test
    void aStudentWithoutAnEmailOrWithADisabledAccountGetsTheAppNoticeButNoEmail() {
        UUID phoneOnly = UUID.randomUUID();
        jdbc.update("INSERT INTO students (id, phone_enc, phone_idx, locale) VALUES (?, decode('00', 'hex'), 'phone-only', 'vi')", phoneOnly);
        UUID disabled = student("disabled");
        jdbc.update("UPDATE students SET disabled_at = now() WHERE id = ?", disabled);
        enroll(phoneOnly, "now() + interval '5 days'");
        enroll(disabled, "now() + interval '5 days'");
        assertThat(reminder.runOnce()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isZero();
    }

    @Test
    void anEnglishAccountGetsAnEnglishEmailWithAnIsoDate() throws Exception {
        jdbc.update("UPDATE students SET locale = 'en' WHERE id = ?", anna);
        enroll(anna, "now() + interval '5 days'");
        reminder.runOnce();
        assertThat(jdbc.queryForObject("SELECT locale FROM email_outbox", String.class)).isEqualTo("en");
        assertThat(json.readTree(jdbc.queryForObject("SELECT payload::text FROM email_outbox", String.class)).at("/courses/0/accessEnd").asText()).matches("\\d{4}-\\d{2}-\\d{2}");
    }

    @Test
    void theSameAccountEnrolledInTwoCoursesGetsTwoNoticesButOneEmailListingBoth() throws Exception {
        UUID second = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) SELECT ?, center_id, 'Movers', created_by FROM courses WHERE id = ?", second, course);
        enroll(anna, "now() + interval '5 days'");
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '2 days')", anna, center, second);
        assertThat(reminder.runOnce()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT params ->> 'courseTitle' FROM student_notifications ORDER BY 1", String.class)).containsExactly("Movers", "Starters <A1>");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isEqualTo(1); // một thư, không phải hai
        JsonNode courses = json.readTree(jdbc.queryForObject("SELECT payload::text FROM email_outbox", String.class)).get("courses");
        assertThat(courses).hasSize(2);
        assertThat(List.of(courses.get(0).get("courseTitle").asText(), courses.get(1).get("courseTitle").asText())).containsExactlyInAnyOrder("Movers", "Starters <A1>");
    }

    @Test
    void aRemovedCourseIsNotRemindedButIsNotScannedAgain() {
        enroll(anna, "now() + interval '5 days'");
        jdbc.update("UPDATE courses SET removed_at = now() WHERE id = ?", course);
        assertThat(reminder.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isZero();
        assertThat(reminder.runOnce()).isZero();
    }

    @Test
    void oneUndecryptableEmailDoesNotStopTheOthersFromBeingReminded() {
        UUID bob = student("bob");
        jdbc.update("UPDATE students SET email_enc = decode('0102030405060708090a0b0c0d0e0f1011121314', 'hex') WHERE id = ?", anna); // hỏng
        enroll(anna, "now() + interval '5 days'");
        enroll(bob, "now() + interval '5 days'");
        assertThat(reminder.runOnce()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class)).isEqualTo(2); // cả hai vẫn có thông báo trong app
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isEqualTo(1); // thư chỉ cho em có email đọc được
    }

    // ── Tên khoá theo ngôn ngữ người nhận ─────────────────────────────────────

    @Test
    void courseNamesFollowEachRecipientInTheAppAndInTheEmail() throws Exception {
        CourseTranslations.publish(jdbc, course, Map.of("fr", "Débutants", "en", "Beginners"));
        UUID bob = student("bob");
        UUID carol = student("carol");
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", anna);
        jdbc.update("UPDATE students SET locale = 'en' WHERE id = ?", bob);
        enroll(anna, "now() + interval '5 days'");
        enroll(bob, "now() + interval '5 days'");
        enroll(carol, "now() + interval '5 days'");
        // Carol để app tiếng Việt nhưng học khoá bằng tiếng Pháp: chuông theo tiếng em học, thư theo tiếng của hộp thư.
        jdbc.update("UPDATE enrollments SET language = 'fr' WHERE student_id = ?", carol);

        assertThat(reminder.runOnce()).isEqualTo(3);

        assertThat(noticeTitle(anna)).isEqualTo("Débutants");
        assertThat(noticeTitle(bob)).isEqualTo("Beginners");
        assertThat(noticeTitle(carol)).isEqualTo("Débutants");
        assertThat(mailTitle("fr")).isEqualTo("Débutants");
        assertThat(mailTitle("en")).isEqualTo("Beginners");
        assertThat(mailTitle("vi")).isEqualTo("Starters <A1>");
    }

    @Test
    void aFrenchReaderFallsBackToEnglishThenToTheOriginalName() throws Exception {
        CourseTranslations.publish(jdbc, course, Map.of("en", "Beginners"));
        UUID untranslated = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) SELECT ?, center_id, 'Movers', created_by FROM courses WHERE id = ?", untranslated, course);
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", anna);
        enroll(anna, "now() + interval '5 days'");
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '6 days')", anna, center, untranslated);

        assertThat(reminder.runOnce()).isEqualTo(2);

        assertThat(jdbc.queryForList("SELECT params ->> 'courseTitle' FROM student_notifications", String.class)).containsExactlyInAnyOrder("Beginners", "Movers");
        JsonNode lines = json.readTree(jdbc.queryForObject("SELECT payload::text FROM email_outbox WHERE locale = 'fr'", String.class)).get("courses");
        assertThat(List.of(lines.get(0).get("courseTitle").asText(), lines.get(1).get("courseTitle").asText())).containsExactlyInAnyOrder("Beginners", "Movers");
    }

    private String noticeTitle(UUID student) {
        return jdbc.queryForObject("SELECT params ->> 'courseTitle' FROM student_notifications WHERE student_id = ?", String.class, student);
    }

    private String mailTitle(String locale) throws Exception {
        return json.readTree(jdbc.queryForObject("SELECT payload::text FROM email_outbox WHERE locale = ?", String.class, locale)).at("/courses/0/courseTitle").asText();
    }

    // ── Quy mô và cạnh tranh ──────────────────────────────────────────────────

    @Test
    void moreEnrollmentsThanOneBatchAreAllRemindedExactlyOnce() {
        int count = EnrollmentExpiryReminder.BATCH + 123;
        jdbc.update("INSERT INTO students (phone_enc, phone_idx, locale) SELECT decode('00', 'hex'), 'bulk-' || g, 'vi' FROM generate_series(1, ?) g", count);
        jdbc.update("""
                INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end)
                SELECT id, ?, ?, now() - interval '1 day', now() + interval '3 days' FROM students WHERE phone_idx LIKE 'bulk-%'""", center, course);
        assertThat(reminder.runOnce()).isEqualTo(count);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM enrollment_expiry_reminders", Long.class)).isEqualTo(count);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT student_id) FROM student_notifications", Long.class)).isEqualTo(count);
        assertThat(reminder.runOnce()).isZero();
    }

    @Test
    void anotherInstanceHoldingTheLockMakesTheRunSkipAndOldReminderRowsAreCleaned() throws Exception {
        enroll(anna, "now() + interval '5 days'");
        try (var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SELECT pg_advisory_xact_lock(" + EnrollmentExpiryReminder.LOCK_KEY + ")");
                assertThat(reminder.runOnce()).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM enrollment_expiry_reminders", Long.class)).isZero();
            }
            connection.rollback();
        }
        jdbc.update("INSERT INTO enrollment_expiry_reminders (student_id, center_id, course_id, access_end, days_before) VALUES (?, ?, ?, now() - interval '40 days', 7)", anna, center, UUID.randomUUID());
        assertThat(reminder.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM enrollment_expiry_reminders", Long.class)).isEqualTo(1); // dòng của hạn đã qua lâu bị dọn
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private UUID student(String name) {
        UUID id = UUID.randomUUID();
        // Email giả hợp lệ để giải mã được: mượn mã hoá của tài khoản anna rồi đổi blind index.
        jdbc.update("INSERT INTO students (id, email_enc, email_idx, locale) SELECT ?, email_enc, ?, locale FROM students WHERE id = ?", id, "idx-" + name, anna);
        return id;
    }

    private void enroll(UUID student, String endSql) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '10 days', " + endSql + ")", student, center, course);
    }
}
