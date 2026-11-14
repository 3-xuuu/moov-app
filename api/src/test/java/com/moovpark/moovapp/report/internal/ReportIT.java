package com.moovpark.moovapp.report.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.RecordingOtpSender;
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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Báo cáo cho giáo viên (plan mục 4.9, tuần 6, lát B6a): danh sách học sinh với tiến độ, XP, streak và liên hệ dạng che; tiến độ và điểm
 * từng bài; điểm đề thi theo phần và bài viết; tách theo trung tâm.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    RecordingOtpSender otpSender;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    UUID ownerAId;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    UUID course;
    UUID lesson;
    UUID examLesson;
    UUID[] practice = new UUID[3];
    UUID listening;
    UUID essay;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerAId = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, ownerAId, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID teacher = fixtures.createStaff("teacher-a@example.com", "NONE");
        fixtures.addMember(centerA, teacher, "TEACHER", "ACTIVE");
        teacherA = fixtures.login("teacher-a@example.com");
        UUID ownerBId = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, ownerBId, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        students = new StudentFixtures(mvc, jdbc, otpSender);
        anna = students.loginWithPhone("+84912345678", null);
        bob = students.loginWithPhone("+84987654321", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), ownerA, "a", Map.of("title", "Movers")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base() + "/modules"), ownerA, "a", Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = addLesson(module, "Bài 1", "STANDARD");
        examLesson = addLesson(module, "Mock test", "EXAM");
        for (int i = 0; i < 3; i++) {
            addActivity(lesson, "MCQ", MCQ, null);
        }
        addActivity(examLesson, "MCQ", MCQ, "Listening");
        addActivity(examLesson, "WRITING", "{\"prompt\":[" + TEXT + "],\"maxWords\":30}", "Writing");
        staff(post(base() + "/publish"), ownerA, "a", Map.of()).andExpect(status().isOk());
        var ids = jdbc.queryForList("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position", UUID.class, lesson);
        for (int i = 0; i < 3; i++) {
            practice[i] = ids.get(i);
        }
        var examIds = jdbc.queryForList("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position", UUID.class, examLesson);
        listening = examIds.get(0);
        essay = examIds.get(1);
        enroll(anna, "now() + interval '30 days'");
        enroll(bob, "now() - interval '2 days'");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        otpSender.reset();
    }

    @Test
    void theStudentListShowsProgressStatsAndOnlyAMaskedContact() throws Exception {
        nickname(anna, "Anna Xanh");
        submit(anna, practice[0], "a");
        submit(anna, practice[1], "b");
        jdbc.update("INSERT INTO code_batches (id, center_id, course_id, request_id, label, quantity, duration_months, validity_from, course_source, credit_per_code, created_by)"
                + " VALUES (?, ?, ?, ?, 'Lớp 3A', 1, 6, 'ACTIVATION', 'OWN', 1, ?)", UUID.randomUUID(), centerA, course, UUID.randomUUID(), ownerAId);
        UUID batch = jdbc.queryForObject("SELECT id FROM code_batches WHERE center_id = ?", UUID.class, centerA);
        jdbc.update("INSERT INTO activation_codes (id, center_id, batch_id, seq, code, status, activated_at, activated_by) VALUES (?, ?, ?, 1, 'ABCD2345EFGH6789', 'ACTIVATED', now(), ?)",
                UUID.randomUUID(), centerA, batch, anna.studentId());

        String list = staff(get("/api/admin/reports/students"), teacherA, "a", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items.length()").value(2))
                // hạn xa nhất trước: Anna (còn 30 ngày) rồi Bob (đã hết hạn)
                .andExpect(jsonPath("$.items[0].studentId").value(anna.studentId().toString()))
                .andExpect(jsonPath("$.items[0].nickname").value("Anna Xanh"))
                .andExpect(jsonPath("$.items[0].classLabel").value("Lớp 3A"))
                .andExpect(jsonPath("$.items[0].courseTitle").value("Movers"))
                .andExpect(jsonPath("$.items[0].expired").value(false))
                .andExpect(jsonPath("$.items[0].activitiesDone").value(2)).andExpect(jsonPath("$.items[0].activitiesTotal").value(5))
                .andExpect(jsonPath("$.items[0].xp").value(10)).andExpect(jsonPath("$.items[0].streak").value(1))
                .andExpect(jsonPath("$.items[0].lastActivityAt").exists())
                .andExpect(jsonPath("$.items[1].studentId").value(bob.studentId().toString()))
                .andExpect(jsonPath("$.items[1].expired").value(true))
                .andExpect(jsonPath("$.items[1].activitiesDone").value(0)).andExpect(jsonPath("$.items[1].lastActivityAt").doesNotExist())
                .andExpect(jsonPath("$.items[1].classLabel").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        // Liên hệ chỉ ở dạng che: không có bản rõ của SĐT.
        JsonNode items = json.readTree(list).get("items");
        assertThat(items.get(0).get("contact").asText()).contains("•").endsWith("678");
        assertThat(list).doesNotContain("0912345678").doesNotContain("912345678").doesNotContain("987654321").doesNotContain("ABCD2345EFGH6789");
    }

    @Test
    void theListFiltersByCourseAndStatusAndPages() throws Exception {
        UUID other = UUID.fromString(body(staff(post("/api/admin/courses"), ownerA, "a", Map.of("title", "Khác")).andExpect(status().isCreated())).get("id").asText());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '90 days')",
                anna.studentId(), centerA, other);

        staff(get("/api/admin/reports/students?status=ACTIVE"), ownerA, "a", null).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].courseTitle").value("Khác")).andExpect(jsonPath("$.items[1].courseTitle").value("Movers"));
        staff(get("/api/admin/reports/students?status=EXPIRED"), ownerA, "a", null).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].studentId").value(bob.studentId().toString()));
        staff(get("/api/admin/reports/students?courseId=" + course), ownerA, "a", null).andExpect(jsonPath("$.total").value(2));
        staff(get("/api/admin/reports/students?courseId=" + other), ownerA, "a", null).andExpect(jsonPath("$.total").value(1));
        staff(get("/api/admin/reports/students?size=1&page=1"), ownerA, "a", null).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.page").value(1));
        staff(get("/api/admin/reports/students?status=ZZZ"), ownerA, "a", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_STATUS"));
    }

    @Test
    void aStudentDetailShowsEveryLessonWithScoresAndExamAttempts() throws Exception {
        submit(anna, practice[0], "a");
        submit(anna, practice[0], "b");
        submit(anna, practice[1], "b");
        UUID attempt = takeExam(anna, "a", "Em tả con mèo.");

        JsonNode detail = body(staff(get(detailUrl(anna)), teacherA, "a", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.courseTitle").value("Movers")).andExpect(jsonPath("$.xp").value(20)).andExpect(jsonPath("$.lessons.length()").value(2)));
        JsonNode first = detail.at("/lessons/0");
        assertThat(first.get("title").asText()).isEqualTo("Bài 1");
        assertThat(first.get("moduleTitle").asText()).isEqualTo("Unit 1");
        // Chặng có id: giao diện gom bài theo id, hai chặng trùng tên không bị gộp.
        assertThat(first.get("moduleId").asText()).isEqualTo(detail.at("/lessons/1/moduleId").asText()).isNotBlank();
        assertThat(first.get("activitiesDone").asInt()).isEqualTo(2);
        assertThat(first.get("activitiesTotal").asInt()).isEqualTo(3);
        // Bài 1: làm đúng ở lần đầu rồi sai ở lần hai (lần đầu tính điểm, lần tốt nhất vẫn là đúng); bài 2 sai lần đầu; bài 3 chưa làm.
        assertThat(first.at("/activities/0/done").asBoolean()).isTrue();
        assertThat(first.at("/activities/0/firstFraction").asDouble()).isEqualTo(1.0);
        assertThat(first.at("/activities/0/firstPoints").asInt()).isEqualTo(10);
        assertThat(first.at("/activities/0/attempts").asInt()).isEqualTo(2);
        assertThat(first.at("/activities/1/firstFraction").asDouble()).isEqualTo(0.0);
        assertThat(first.at("/activities/2/done").asBoolean()).isFalse();
        assertThat(first.at("/activities/2/firstFraction").isNull()).isTrue();
        // Đề thi: một lần thi đã nộp kèm điểm theo phần.
        JsonNode exam = detail.at("/lessons/1");
        assertThat(exam.get("kind").asText()).isEqualTo("EXAM");
        assertThat(exam.get("timeLimitMinutes").asInt()).isEqualTo(30);
        assertThat(exam.get("examAttempts")).hasSize(1);
        assertThat(exam.at("/examAttempts/0/id").asText()).isEqualTo(attempt.toString());
        assertThat(exam.at("/examAttempts/0/pointsEarned").asInt()).isEqualTo(10);
        assertThat(exam.at("/examAttempts/0/sections/0/name").asText()).isEqualTo("Listening");
        assertThat(exam.at("/examAttempts/0/sections/0/pointsEarned").asInt()).isEqualTo(10);
        assertThat(exam.at("/examAttempts/0/sections/1/ungradedAnswers").asInt()).isEqualTo(1);
        // Một lần nộp bài viết không gồm đáp án đúng trong chi tiết bài tập của học sinh (chỉ điểm).
        assertThat(detail.toString()).doesNotContain("Em tả con mèo");
    }

    @Test
    void aSubmittedExamAttemptShowsTheWritingToTheTeacher() throws Exception {
        UUID attempt = takeExam(anna, "a", "Em tả con mèo.\nNó màu đen.");
        staff(get("/api/admin/reports/exam-attempts/" + attempt), teacherA, "a", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt.studentId").value(anna.studentId().toString()))
                .andExpect(jsonPath("$.attempt.pointsEarned").value(10))
                .andExpect(jsonPath("$.writing['" + essay + "']").value("Em tả con mèo.\nNó màu đen."))
                .andExpect(jsonPath("$.result.pointsPossible").value(10));
        // Lần thi chưa nộp hoặc không có: 404.
        UUID open = UUID.fromString(body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + examLesson + "/exam/start")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))).get("attemptId").asText());
        staff(get("/api/admin/reports/exam-attempts/" + open), teacherA, "a", null).andExpect(status().isNotFound());
        staff(get("/api/admin/reports/exam-attempts/" + UUID.randomUUID()), teacherA, "a", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
    }

    @Test
    void reportsStayInsideTheCenterAndNeedTheRightRole() throws Exception {
        submit(anna, practice[0], "a");
        UUID attempt = takeExam(anna, "a", "Hello");
        // Trung tâm B không thấy gì của A, dù biết id.
        staff(get("/api/admin/reports/students"), ownerB, "b", null).andExpect(jsonPath("$.total").value(0));
        staff(get(detailUrl(anna)), ownerB, "b", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("STUDENT_NOT_FOUND"));
        staff(get("/api/admin/reports/exam-attempts/" + attempt), ownerB, "b", null).andExpect(status().isNotFound());
        staff(get("/api/admin/reports/students?courseId=" + course), ownerB, "b", null).andExpect(jsonPath("$.total").value(0));
        // Học sinh không có khoá này ở trung tâm: 404.
        StudentFixtures.Browser carol = students.loginWithPhone("+84900000001", null);
        staff(get(detailUrl(carol)), ownerA, "a", null).andExpect(status().isNotFound());
        // Chưa đăng nhập, hoặc không phải thành viên.
        mvc.perform(get("/api/admin/reports/students").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        staff(get("/api/admin/reports/students"), ownerB, "a", null).andExpect(status().isForbidden());
        // Học sinh không gọi được API báo cáo bằng cookie học sinh.
        mvc.perform(get("/api/admin/reports/students").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isUnauthorized());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private String detailUrl(StudentFixtures.Browser student) {
        return "/api/admin/reports/students/" + student.studentId() + "/courses/" + course;
    }

    private UUID addLesson(UUID module, String title, String kind) throws Exception {
        JsonNode tree = body(staff(post(base() + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        JsonNode lessons = tree.at("/modules/0/lessons");
        return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
    }

    private void addActivity(UUID lessonId, String type, String contentJson, String section) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        request.put("section", section);
        staff(post(base() + "/lessons/" + lessonId + "/activities"), ownerA, "a", request).andExpect(status().isCreated());
    }

    private void enroll(StudentFixtures.Browser student, String endExpression) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '5 days', " + endExpression + ")",
                student.studentId(), centerA, course);
    }

    private void nickname(StudentFixtures.Browser student, String nickname) throws Exception {
        mvc.perform(put("/api/student/nickname").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(student.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("nickname", nickname)))).andExpect(status().isNoContent());
    }

    private void submit(StudentFixtures.Browser student, UUID activityId, String option) throws Exception {
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(student.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"" + option + "\"]}}")).andExpect(status().isOk());
    }

    /** Một lần thi trọn vẹn: nghe đúng, nộp bài viết. Trả id lần thi. */
    private UUID takeExam(StudentFixtures.Browser student, String suffix, String essayText) throws Exception {
        UUID attempt = UUID.fromString(body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + examLesson + "/exam/start")
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(student.cookies())).andExpect(status().isOk())).get("attemptId").asText());
        save(student, suffix, attempt, listening, "{\"optionIds\":[\"a\"]}");
        save(student, suffix, attempt, essay, json.writeValueAsString(Map.of("text", essayText)));
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(student.cookies())).andExpect(status().isOk());
        return attempt;
    }

    private void save(StudentFixtures.Browser student, String suffix, UUID attempt, UUID activityId, String answerJson) throws Exception {
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + activityId).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN)
                .cookie(student.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"answer\":" + answerJson + "}")).andExpect(status().isNoContent());
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, String suffix, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
