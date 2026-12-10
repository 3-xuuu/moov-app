package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Luật phòng thi của khoá bán lẻ (Nhóm 11, K5a): vai trò của đề (CHECKPOINT, MOCK, CERT), luật thi chứng chỉ (mở khi đã xong đủ bài và đã làm thi thử, tối đa 3 lần, cách nhau
 * 24 giờ, tính lần cao nhất, điểm đạt 70) do server kiểm, và luật đi vào bản xuất bản nên một lần thi giữ đúng luật lúc nó bắt đầu.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExamRulesIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\"}]}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID lesson;
    UUID mockLesson;
    UUID certLesson;
    UUID certQ1;
    UUID certQ2;
    List<UUID> learnActivities = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '3000' WHERE key = 'exam.saves_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'exam.starts_per_hour'");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = owner(fixtures, centerA, "owner-a@example.com");
        ownerB = owner(fixtures, centerB, "owner-b@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);

        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Sân khấu Khối")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Chặng 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        // Ba bài học thường, mỗi bài một bài tập.
        for (int i = 0; i < 3; i++) {
            UUID l = lessonIn(module, "Bài " + (i + 1), "STANDARD");
            lesson = l;
            learnActivities.add(activity(l, "MCQ", MCQ, null, 1));
        }
        mockLesson = lessonIn(module, "Thi thử 1", "EXAM");
        activity(mockLesson, "MCQ", MCQ, null, 1);
        certLesson = lessonIn(module, "Thi chứng chỉ", "EXAM");
        certQ1 = activity(certLesson, "MCQ", MCQ, null, 1);
        certQ2 = activity(certLesson, "MCQ", MCQ, null, 1);
        enroll(anna, centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'exam.starts_per_hour'");
    }

    private void configure(String certConfig) throws Exception {
        examConfig(mockLesson, "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"MOCK\"}").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MOCK"));
        examConfig(certLesson, certConfig).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
    }

    @Test
    void aCertExamWithoutExplicitRulesGetsTheDefaultsFromTheSettings() throws Exception {
        examConfig(certLesson, "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.rules.passScore").value(70)).andExpect(jsonPath("$.rules.maxAttempts").value(3)).andExpect(jsonPath("$.rules.waitHours").value(24))
                .andExpect(jsonPath("$.rules.minLessonsDone").value(16)).andExpect(jsonPath("$.rules.requiresMock").value(true));
        // Setting đổi thì lần lưu SAU lấy giá trị mới (bản đã lưu giữ nguyên).
        jdbc.update("UPDATE platform_settings SET value = '80' WHERE key = 'exam.cert_pass_score'");
        examConfig(certLesson, "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\"}").andExpect(jsonPath("$.rules.passScore").value(80));
        jdbc.update("UPDATE platform_settings SET value = '70' WHERE key = 'exam.cert_pass_score'");
    }

    @Test
    void theConfigIsValidatedAndRolesBelongOnlyToExamLessons() throws Exception {
        for (String bad : List.of("{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"BOSS\"}",
                "{\"sections\":[],\"scoreScale\":\"NONE\",\"rules\":{\"passScore\":70,\"waitHours\":0,\"requiresMock\":false}}",
                "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":0,\"waitHours\":0,\"requiresMock\":false}}",
                "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":70,\"maxAttempts\":0,\"waitHours\":0,\"requiresMock\":false}}",
                "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":70,\"waitHours\":-1,\"requiresMock\":false}}")) {
            examConfig(certLesson, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_INVALID"));
        }
        // Bài học thường không có cấu hình thi.
        UUID standard = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = 'STANDARD' LIMIT 1", UUID.class, course);
        examConfig(standard, "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_ONLY"));
        // Trung tâm khác không đọc, không sửa được.
        mvc.perform(put(base("/lessons/" + certLesson + "/exam-config")).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\"}")).andExpect(status().isNotFound());
    }

    @Test
    void theCertExamIsLockedUntilEnoughLessonsAreDoneAndAMockIsTaken() throws Exception {
        configure("{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":70,\"maxAttempts\":3,\"waitHours\":24,\"minLessonsDone\":2,\"requiresMock\":true}}");
        // Chưa xong bài nào.
        start(certLesson).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("EXAM_LOCKED"));
        listed().andExpect(jsonPath("$[?(@.lessonId == '" + certLesson + "')].rules.lockedCode").value("EXAM_LOCKED"))
                .andExpect(jsonPath("$[?(@.lessonId == '" + certLesson + "')].rules.role").value("CERT"));
        // Xong 2 bài nhưng chưa thi thử.
        for (int i = 0; i < 2; i++) {
            done(learnActivities.get(i));
        }
        start(certLesson).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("EXAM_LOCKED"));
        // Thi thử (vai trò MOCK, không giới hạn): nộp xong thì chứng chỉ mở.
        UUID mock = UUID.fromString(body(start(mockLesson).andExpect(status().isOk())).get("attemptId").asText());
        submit(mock).andExpect(status().isOk());
        listed().andExpect(jsonPath("$[?(@.lessonId == '" + certLesson + "')].rules.lockedCode").value(org.hamcrest.Matchers.contains(org.hamcrest.Matchers.nullValue())));
        start(certLesson).andExpect(status().isOk());
    }

    @Test
    void attemptsAreLimitedSpacedApartAndTheBestOneCountsAndAPartlyDoneAttemptCanBeResumed() throws Exception {
        configure("{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":70,\"maxAttempts\":2,\"waitHours\":24,\"requiresMock\":false}}");
        // Lần 1: sai cả hai câu, 0 điểm. Đang làm dở thì mở lại được (không bị chặn bởi luật).
        UUID first = UUID.fromString(body(start(certLesson).andExpect(status().isOk())).get("attemptId").asText());
        UUID again = UUID.fromString(body(start(certLesson).andExpect(status().isOk())).get("attemptId").asText());
        assertThat(again).isEqualTo(first);
        save(first, certQ1, "{\"optionIds\":[\"b\"]}").andExpect(status().isNoContent());
        submit(first).andExpect(status().isOk());
        // Chưa qua giờ chờ.
        start(certLesson).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_WAIT"));
        jdbc.update("UPDATE exam_attempts SET submitted_at = now() - interval '25 hours', started_at = now() - interval '26 hours', deadline_at = now() - interval '25 hours' WHERE id = ?", first);
        listed().andExpect(jsonPath("$[?(@.lessonId == '" + certLesson + "')].rules.passed").value(false)).andExpect(jsonPath("$[?(@.lessonId == '" + certLesson + "')].rules.attemptsUsed").value(1));
        // Lần 2: đúng cả hai câu, 100 điểm; điểm cao nhất tính và đạt.
        UUID second = UUID.fromString(body(start(certLesson).andExpect(status().isOk())).get("attemptId").asText());
        save(second, certQ1, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        save(second, certQ2, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        submit(second).andExpect(status().isOk());
        jdbc.update("UPDATE exam_attempts SET submitted_at = now() - interval '25 hours', started_at = now() - interval '26 hours', deadline_at = now() - interval '25 hours' WHERE id = ?", second);
        listed().andExpect(jsonPath("$[?(@.lessonId == '" + certLesson + "')].rules.bestPercent").value(100.0)).andExpect(jsonPath("$[?(@.lessonId == '" + certLesson + "')].rules.passed").value(true))
                .andExpect(jsonPath("$[?(@.lessonId == '" + certLesson + "')].rules.lockedCode").value("EXAM_ATTEMPTS_EXHAUSTED"));
        // Hết 2 lần: không thi nữa dù đã qua giờ chờ.
        start(certLesson).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_ATTEMPTS_EXHAUSTED"));
    }

    @Test
    void theRulesAreFrozenInThePublishedVersionAndAnExamWithoutARoleIsNotLimited() throws Exception {
        configure("{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":70,\"maxAttempts\":1,\"waitHours\":0,\"requiresMock\":false}}");
        // Sửa luật SAU khi xuất bản mà chưa xuất bản lại: học sinh vẫn thấy luật của bản đã xuất bản.
        examConfig(certLesson, "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":70,\"maxAttempts\":9,\"waitHours\":0,\"requiresMock\":false}}").andExpect(status().isOk());
        UUID first = UUID.fromString(body(start(certLesson).andExpect(status().isOk())).get("attemptId").asText());
        submit(first).andExpect(status().isOk());
        start(certLesson).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_ATTEMPTS_EXHAUSTED"));
        // Đề không vai trò (xoá vai trò) thi lại thoải mái.
        examConfig(certLesson, "{\"sections\":[],\"scoreScale\":\"NONE\"}").andExpect(status().isOk()).andExpect(jsonPath("$.role").doesNotExist());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        start(certLesson).andExpect(status().isOk());
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private ResultActions examConfig(UUID lessonId, String body) throws Exception {
        return mvc.perform(put(base("/lessons/" + lessonId + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID lessonIn(UUID module, String title, String kind) throws Exception {
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", title, "kind", kind)).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
    }

    private void done(UUID activityId) {
        jdbc.update("INSERT INTO activity_progress (student_id, center_id, course_id, lesson_id, activity_id, first_fraction, first_points, best_fraction) "
                        + "SELECT ?, ?, course_id, lesson_id, id, 1, 1, 1 FROM activities WHERE id = ?", anna.studentId(), centerA, activityId);
    }

    private ResultActions listed() throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get("/api/student/exams").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk());
    }

    private ResultActions start(UUID lessonId) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/lessons/" + lessonId + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()));
    }

    private ResultActions save(UUID attempt, UUID activityId, String answerJson) throws Exception {
        return mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + activityId).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":" + answerJson + "}"));
    }

    private ResultActions submit(UUID attempt) throws Exception {
        return mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()));
    }

    private UUID activity(UUID lessonId, String type, String contentJson, String section, Integer points) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        request.put("section", section);
        request.put("points", points);
        staff(post(base("/lessons/" + lessonId + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses" + (path.isEmpty() ? "" : "/" + course + path);
    }

    private Cookie owner(StaffFixtures fixtures, UUID center, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(center, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private void enroll(StudentFixtures.Browser student, UUID center) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, course);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
