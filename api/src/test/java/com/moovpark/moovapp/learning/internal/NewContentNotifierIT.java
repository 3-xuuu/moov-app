package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.CourseTranslations;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Job báo nội dung mới (plan GĐ2 B15): chỉ báo khi bản xuất bản mới có chặng hoặc bài học mới (so theo id), chỉ cho em còn hạn học khoá (ở mọi
 * trung tâm), mỗi bản chỉ xét một lần, chỉ xét bản trong cửa sổ ngày, quét keyset qua nhiều trang, không báo khoá đã gỡ.
 */
@SpringBootTest
@AutoConfigureMockMvc
class NewContentNotifierIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String CARDS = "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    NewContentNotifier notifier;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    UUID course;
    UUID module;
    UUID lesson;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID ownerId = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, ownerId, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Animals")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(staff(post(base() + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated())).get("modules").get(0).get("id").asText());
        lesson = addLesson(module, "Bài 1");
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk()); // v1
        enroll(anna, centerA, "now() + interval '30 days'");
        enroll(bob, centerA, "now() - interval '1 hour'"); // hết hạn: không báo
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void theFirstVersionOfACourseIsNotNews() {
        assertThat(notifier.runOnce()).isZero();
        assertThat(count()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_version_notices", Long.class)).isZero(); // v1 không bao giờ được xét
    }

    @Test
    void aNewLessonNotifiesTheActiveLearnersOnceAndOnlyThem() throws Exception {
        addLesson(module, "Bài 2");
        publish();
        assertThat(notifier.runOnce()).isEqualTo(1);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT student_id, center_id, kind, params::text AS params, dedupe_key FROM student_notifications");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("student_id", anna.studentId()).containsEntry("center_id", centerA).containsEntry("kind", "CONTENT_NEW")
                .containsEntry("dedupe_key", "content:" + course + ":2");
        JsonNode params = json.readTree((String) rows.get(0).get("params"));
        assertThat(params.get("courseTitle").asText()).isEqualTo("Animals");
        assertThat(params.get("newLessons").asInt()).isEqualTo(1);
        assertThat(params.get("newModules").asInt()).isZero();
        assertThat(params.get("courseId").asText()).isEqualTo(course.toString());
        assertThat(params.toString()).doesNotContain("owner"); // không có tên người soạn
        // Xét một lần: chạy lại không báo thêm.
        assertThat(notifier.runOnce()).isZero();
        assertThat(count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT notified FROM course_version_notices", Integer.class)).isEqualTo(1);
    }

    @Test
    void aNewModuleWithLessonsCountsBothAndALaterVersionNotifiesAgain() throws Exception {
        UUID unit2 = UUID.fromString(body(staff(post(base() + "/modules"), Map.of("title", "Unit 2")).andExpect(status().isCreated())).get("modules").get(1).get("id").asText());
        addLesson(unit2, "Bài 2.1");
        addLesson(unit2, "Bài 2.2");
        publish();
        assertThat(notifier.runOnce()).isEqualTo(1);
        JsonNode params = json.readTree(jdbc.queryForObject("SELECT params::text FROM student_notifications", String.class));
        assertThat(params.get("newModules").asInt()).isEqualTo(1);
        assertThat(params.get("newLessons").asInt()).isEqualTo(2);
        addLesson(module, "Bài 3");
        publish();
        assertThat(notifier.runOnce()).isEqualTo(1);
        assertThat(count()).isEqualTo(2); // hai bản, hai khoá chống trùng khác nhau
    }

    @Test
    void editsThatAddNoModuleOrLessonAreNotNews() throws Exception {
        // Đổi tên bài học và thêm bài tập vào bài học cũ: không phải chặng hay bài mới.
        staff(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(base() + "/lessons/" + lesson), Map.of("title", "Tên mới", "kind", "STANDARD")).andExpect(status().isOk());
        staff(post(base() + "/lessons/" + lesson + "/activities"), Map.of("type", "FLASHCARD", "title", "Thêm", "content", json.readTree("{\"cards\":[{\"front\":\"dog\",\"back\":\"chó\"}]}"))).andExpect(status().isCreated());
        publish();
        assertThat(notifier.runOnce()).isZero();
        assertThat(count()).isZero();
        assertThat(jdbc.queryForObject("SELECT notified FROM course_version_notices", Integer.class)).isZero(); // đã xét, không báo
        assertThat(notifier.runOnce()).isZero();
    }

    @Test
    void learnersAtEveryCenterGetItAtTheirOwnCenter() throws Exception {
        enroll(anna, centerB, "now() + interval '30 days'"); // khoá kho: nhiều trung tâm cùng dạy một khoá
        addLesson(module, "Bài 2");
        publish();
        assertThat(notifier.runOnce()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT center_id FROM student_notifications WHERE student_id = ?", UUID.class, anna.studentId())).containsExactlyInAnyOrder(centerA, centerB);
    }

    @Test
    void manyLearnersAreScannedAcrossPagesWithoutMissingOrRepeatingAnyone() throws Exception {
        int extra = NewContentNotifier.PAGE * 2 + 37;
        jdbc.update("""
                INSERT INTO students (email_enc, email_idx, locale)
                SELECT decode('00', 'hex'), 'bulk-' || g, 'vi' FROM generate_series(1, ?) g""", extra);
        jdbc.update("""
                INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end)
                SELECT id, ?, ?, now() - interval '1 day', now() + interval '30 days' FROM students WHERE email_idx LIKE 'bulk-%'""", centerA, course);
        addLesson(module, "Bài 2");
        publish();
        assertThat(notifier.runOnce()).isEqualTo(extra + 1); // cộng anna
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT student_id) FROM student_notifications", Long.class)).isEqualTo(extra + 1);
        jdbc.update("DELETE FROM student_notifications WHERE student_id IN (SELECT id FROM students WHERE email_idx LIKE 'bulk-%')");
        jdbc.update("DELETE FROM enrollments WHERE student_id IN (SELECT id FROM students WHERE email_idx LIKE 'bulk-%')");
        jdbc.update("DELETE FROM students WHERE email_idx LIKE 'bulk-%'");
    }

    @Test
    void versionsOlderThanTheWindowAreIgnoredAndTheWindowIsASetting() throws Exception {
        addLesson(module, "Bài 2");
        publish();
        jdbc.update("UPDATE course_versions SET published_at = now() - interval '4 days' WHERE course_id = ? AND version = 2", course);
        assertThat(notifier.runOnce()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_version_notices", Long.class)).isZero();
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'notification.new_content_days'");
        try {
            assertThat(notifier.runOnce()).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'notification.new_content_days'");
        }
    }

    @Test
    void aStudentWhoActivatedAfterThePublishIsNotToldAboutContentTheyAlreadyHave() throws Exception {
        addLesson(module, "Bài 2");
        publish();
        UUID carol = new StudentFixtures(mvc, jdbc, outbox).login("student3@example.com", null).studentId();
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() + interval '1 minute', now() + interval '30 days')", carol, centerA, course);
        assertThat(notifier.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT student_id FROM student_notifications", UUID.class)).containsExactly(anna.studentId());
    }

    @Test
    void manyAlreadyHandledVersionsDoNotHideANewerOne() throws Exception {
        addLesson(module, "Bài 2");
        publish(); // v2: bản thật
        // 250 bản giả xuất bản sớm hơn và đã xét rồi: nhiều hơn trang quét và trần mỗi lần chạy.
        int fakes = NewContentNotifier.SCAN_PAGE + 50;
        jdbc.update("""
                INSERT INTO course_versions (center_id, course_id, version, snapshot, published_by, published_at)
                SELECT center_id, course_id, 2 + g, snapshot, published_by, now() - interval '1 hour' - make_interval(secs => g) FROM course_versions
                 CROSS JOIN generate_series(1, ?) g WHERE course_id = ? AND version = 1""", fakes, course);
        jdbc.update("INSERT INTO course_version_notices (version_id, notified) SELECT id, 0 FROM course_versions WHERE course_id = ? AND version > 2", course);
        assertThat(notifier.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT dedupe_key FROM student_notifications", String.class)).containsExactly("content:" + course + ":2");
    }

    @Test
    void aRemovedCourseIsNeverAnnounced() throws Exception {
        addLesson(module, "Bài 2");
        publish();
        jdbc.update("UPDATE courses SET removed_at = now() WHERE id = ?", course);
        assertThat(notifier.runOnce()).isZero();
        assertThat(count()).isZero();
    }

    @Test
    void anotherInstanceHoldingTheLockMakesTheRunSkip() throws Exception {
        addLesson(module, "Bài 2");
        publish();
        try (var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SELECT pg_advisory_xact_lock(" + NewContentNotifier.LOCK_KEY + ")");
                assertThat(notifier.runOnce()).isZero();
                assertThat(count()).isZero();
            }
            connection.rollback();
        }
        assertThat(notifier.runOnce()).isEqualTo(1);
    }

    @Test
    void eachLearnerIsToldTheCourseNameInTheirOwnLanguage() throws Exception {
        addLesson(module, "Bài 2");
        publish();
        CourseTranslations.publish(jdbc, course, Map.of("fr", "Les animaux", "en", "Animals in English"));
        // Giáo viên đang sửa tên mà chưa xuất bản: chuông vẫn dùng tên đã xuất bản, như trang chủ của em.
        jdbc.update("UPDATE courses SET title = 'Nháp' WHERE id = ?", course);
        jdbc.update("UPDATE course_texts SET title = 'Nháp ' || lang WHERE course_id = ?", course);
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        StudentFixtures.Browser carol = students.login("student3@example.com", null);
        StudentFixtures.Browser dan = students.login("student4@example.com", null);
        for (StudentFixtures.Browser student : List.of(carol, dan)) {
            enroll(student, centerA, "now() + interval '30 days'");
        }
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id IN (?, ?)", anna.studentId(), dan.studentId());
        jdbc.update("UPDATE students SET locale = 'es' WHERE id = ?", carol.studentId()); // khoá không có tiếng es: đọc tiếng Anh
        jdbc.update("UPDATE enrollments SET language = 'vi' WHERE student_id = ?", dan.studentId()); // app tiếng Pháp nhưng học bản gốc

        assertThat(notifier.runOnce()).isEqualTo(3);

        assertThat(title(anna)).isEqualTo("Les animaux");
        assertThat(title(carol)).isEqualTo("Animals in English");
        assertThat(title(dan)).isEqualTo("Animals");
        assertThat(jdbc.queryForList("SELECT DISTINCT dedupe_key FROM student_notifications", String.class)).containsExactly("content:" + course + ":2");
        assertThat(notifier.runOnce()).isZero();
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private String title(StudentFixtures.Browser student) {
        return jdbc.queryForObject("SELECT params ->> 'courseTitle' FROM student_notifications WHERE student_id = ?", String.class, student.studentId());
    }

    private long count() {
        return jdbc.queryForObject("SELECT count(*) FROM student_notifications", Long.class);
    }

    private void publish() throws Exception {
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
    }

    private UUID addLesson(UUID moduleId, String title) throws Exception {
        staff(post(base() + "/modules/" + moduleId + "/lessons"), Map.of("title", title, "kind", "STANDARD")).andExpect(status().isCreated());
        UUID id = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? AND title = ?", UUID.class, moduleId, title);
        staff(post(base() + "/lessons/" + id + "/activities"), Map.of("type", "FLASHCARD", "title", "Thẻ", "content", json.readTree(CARDS))).andExpect(status().isCreated());
        return id;
    }

    private void enroll(StudentFixtures.Browser student, UUID center, String endSql) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '10 days', " + endSql + ")",
                student.studentId(), center, course);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA);
        return mvc.perform(withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
