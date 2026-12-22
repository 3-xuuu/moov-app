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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phần thực hành của đề chứng chỉ (Nhóm 11, K5c phần B): bài dự án chỉ có trong đề CERT, em chỉ mở và lưu dự án trong lúc phần chứa nó đang mở, điểm đề = 40% lý thuyết + 60% thực hành
 * (chấm từ dự án ĐÃ LƯU ở server, không từ câu trả lời client), mỗi lần thi mới bắt đầu từ dự án mẫu, và sau khi nộp thì không sửa được nữa.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExamPracticalIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\"}]}";
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}}]}";
    /** Cần Button VÀ Label: dự án chỉ có Button đạt 1 trên 2 điều kiện (50%). */
    private static final String APP = "{\"prompt\":[" + TEXT + "],\"design\":" + DESIGN + ",\"blocks\":[],\"rubric\":{\"requiredComponents\":[\"Button\",\"Label\"],\"requiredEvents\":[],\"minBlocks\":0},"
            + "\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"x\"}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    Cookie ownerA;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID module;
    UUID examLesson;
    UUID theory;
    UUID practical;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'exam.starts_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '60' WHERE key = 'exam.practical_weight'");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        ownerA = owner(fixtures, centerA, "owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Xưởng App")).andExpect(status().isCreated())).get("id").asText());
        // Khoá kiểm luật thi, không có dự án tốt nghiệp: chọn rõ "chỉ cần thi đạt" để xuất bản được đề chứng chỉ (V153).
        jdbc.update("UPDATE courses SET cert_exam_only = true WHERE id = ?", course);
        module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Chặng 4")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Thi chứng chỉ", "kind", "EXAM")).andExpect(status().isCreated());
        examLesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
        activity(examLesson, "MCQ", MCQ, "Lý thuyết").andExpect(status().isCreated());
        theory = latestActivity();
        // Đề chưa là đề chứng chỉ: bài dự án bị từ chối. Đặt vai trò CERT rồi mới thêm được.
        activity(examLesson, "APP_BUILDER", APP, "Thực hành").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        examConfig("{\"sections\":[{\"name\":\"Lý thuyết\",\"minutes\":30},{\"name\":\"Thực hành\",\"minutes\":45}],\"scoreScale\":\"NONE\",\"role\":\"CERT\","
                + "\"rules\":{\"passScore\":70,\"maxAttempts\":5,\"waitHours\":0,\"minLessonsDone\":0,\"requiresMock\":false}}");
        activity(examLesson, "APP_BUILDER", APP, "Thực hành").andExpect(status().isCreated());
        practical = latestActivity();
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        enroll(anna, centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'exam.starts_per_hour'");
    }

    @Test
    void theScoreIsFortyPercentTheoryAndSixtyPercentThePracticalProjectSavedDuringTheExam() throws Exception {
        UUID attempt = start();
        // Phần Lý thuyết đang mở: dự án thực hành chưa mở được (404), kể cả đọc.
        saveProject(DESIGN).andExpect(status().isNotFound());
        answerTheory(attempt, true);
        mvc.perform(post("/api/student/exams/" + attempt + "/sections/next").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
        // Phần Thực hành mở: lưu dự án (chỉ có Button, thiếu Label: 1 trên 2 điều kiện).
        saveProject(DESIGN).andExpect(status().isOk());
        // Câu trả lời client gửi cho bài dự án bị bỏ khi chấm: đề không nhận dự án khai gian.
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + practical).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"design\":{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{}},"
                        + "{\"id\":\"Label1\",\"type\":\"Label\",\"parent\":null,\"props\":{}}]},\"blocks\":[]}}"));
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());

        // Lý thuyết 100%, thực hành 50% (dự án đã lưu, không phải bản client khai): 0,4 x 100 + 0,6 x 50 = 70.
        JsonNode result = json.readTree(jdbc.queryForObject("SELECT result::text FROM exam_attempts", String.class));
        assertThat(result.at("/weighted/theoryPercent").asDouble()).isEqualTo(100.0);
        assertThat(result.at("/weighted/practicalPercent").asDouble()).isEqualTo(50.0);
        assertThat(result.at("/weighted/practicalWeight").asInt()).isEqualTo(60);
        assertThat(result.at("/weighted/percent").asDouble()).isEqualTo(70.0);
        assertThat(jdbc.queryForMap("SELECT points_earned, points_possible FROM exam_attempts")).containsEntry("points_earned", 7000).containsEntry("points_possible", 10000);
        mvc.perform(get("/api/student/exams").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(jsonPath("$[0].rules.bestPercent").value(70.0)).andExpect(jsonPath("$[0].rules.passed").value(true));

        // Đã nộp: không sửa được dự án làm trong phòng thi nữa.
        saveProject(DESIGN).andExpect(status().isNotFound());
    }

    @Test
    void aNewAttemptStartsFromTheStarterProjectAndAnEmptyProjectScoresZeroPractical() throws Exception {
        UUID first = start();
        answerTheory(first, true);
        mvc.perform(post("/api/student/exams/" + first + "/sections/next").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
        saveProject(DESIGN).andExpect(status().isOk());
        mvc.perform(post("/api/student/exams/" + first + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_projects", Long.class)).isEqualTo(1L);

        // Lần thi mới: dự án làm lần trước bị xoá, phần B chỉ tính bản làm trong lần thi này. Không lưu gì thì phần thực hành 0 điểm: 0,4 x 100 + 0,6 x 0 = 40.
        UUID second = start();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_projects", Long.class)).isZero();
        answerTheory(second, true);
        mvc.perform(post("/api/student/exams/" + second + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
        JsonNode result = json.readTree(jdbc.queryForObject("SELECT result::text FROM exam_attempts WHERE id = ?", String.class, second));
        assertThat(result.at("/weighted/percent").asDouble()).isEqualTo(40.0);
        assertThat(result.at("/weighted/practicalPercent").asDouble()).isEqualTo(0.0);
        // Lần cao nhất vẫn là lần đầu (70), không bị lần sau kéo xuống.
        mvc.perform(get("/api/student/exams").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(jsonPath("$[0].rules.bestPercent").value(70.0));
    }

    @Test
    void projectActivitiesStayOutOfOtherExamsAndOutOfPublishWhenTheRoleIsNotCert() throws Exception {
        examConfig("{\"sections\":[{\"name\":\"Lý thuyết\",\"minutes\":30},{\"name\":\"Thực hành\",\"minutes\":45}],\"scoreScale\":\"NONE\",\"role\":\"MOCK\"}");
        staff(post(base("/publish")), Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_MISMATCH"));
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private UUID start() throws Exception {
        JsonNode state = body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + examLesson + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(anna.cookies())).andExpect(status().isOk()));
        return UUID.fromString(state.get("attemptId").asText());
    }

    private void answerTheory(UUID attempt, boolean right) throws Exception {
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + theory).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"optionIds\":[\"" + (right ? "a" : "b") + "\"]}}")).andExpect(status().isNoContent());
    }

    private ResultActions saveProject(String design) throws Exception {
        return mvc.perform(put("/api/student/courses/" + course + "/activities/" + practical + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + currentVersion() + ",\"design\":" + design + ",\"blocks\":[]}"));
    }

    private int currentVersion() {
        Integer version = jdbc.query("SELECT version FROM app_projects WHERE activity_id = ?", rs -> rs.next() ? rs.getInt(1) : 0, practical);
        return version == null ? 0 : version;
    }

    private void examConfig(String body) throws Exception {
        mvc.perform(put(base("/lessons/" + examLesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private ResultActions activity(UUID lessonId, String type, String contentJson, String section) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("section", section);
        request.put("content", json.readTree(contentJson));
        request.put("points", "APP_BUILDER".equals(type) ? 100 : 1);
        return staff(post(base("/lessons/" + lessonId + "/activities")), request);
    }

    private UUID latestActivity() {
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, examLesson);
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
