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
 * Ngân hàng câu và bốc đề (Nhóm 11, K5b): thẻ nhóm và luật bốc ở cấu hình đề, bốc ngẫu nhiên một lần lúc bắt đầu thi, mở lại giữ nguyên danh sách, chỉ lưu nháp và chấm bài đã bốc,
 * và xuất bản bị từ chối khi nhóm không đủ câu.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExamDrawIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\"}]}";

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
    UUID exam;
    UUID always;
    List<UUID> easy = new java.util.ArrayList<>();
    List<UUID> hard = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '3000' WHERE key = 'exam.saves_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'exam.starts_per_hour'");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        ownerA = owner(fixtures, centerA, "owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);

        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Sân khấu Khối")).andExpect(status().isCreated())).get("id").asText());
        // Khoá kiểm luật thi, không có dự án tốt nghiệp: chọn rõ "chỉ cần thi đạt" để xuất bản được đề chứng chỉ (V153).
        jdbc.update("UPDATE courses SET cert_exam_only = true WHERE id = ?", course);
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Chặng 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Thi chứng chỉ", "kind", "EXAM")).andExpect(status().isCreated());
        exam = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
        always = activity(exam, "MCQ", MCQ, null, 1);
        for (int i = 0; i < 4; i++) {
            easy.add(activity(exam, "MCQ", MCQ, null, 1));
        }
        for (int i = 0; i < 3; i++) {
            hard.add(activity(exam, "MCQ", MCQ, null, 1));
        }
        enroll(anna, centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'exam.starts_per_hour'");
    }

    private String config(int easyCount, int hardCount) throws Exception {
        Map<String, Object> tags = new java.util.LinkedHashMap<>();
        easy.forEach(id -> tags.put(id.toString(), "easy"));
        hard.forEach(id -> tags.put(id.toString(), "hard"));
        return json.writeValueAsString(Map.of("sections", List.of(), "scoreScale", "NONE", "role", "CERT",
                "rules", Map.of("passScore", 70, "waitHours", 0, "requiresMock", false),
                "draw", Map.of("tags", tags, "rules", List.of(Map.of("tag", "easy", "count", easyCount), Map.of("tag", "hard", "count", hardCount)))));
    }

    @Test
    void eachAttemptDrawsTheConfiguredNumberFromEachGroupAndKeepsItWhenReopened() throws Exception {
        examConfig(exam, config(2, 1)).andExpect(status().isOk()).andExpect(jsonPath("$.draw.rules.length()").value(2));
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());

        java.util.Set<String> seenEasy = new java.util.HashSet<>();
        UUID previous = null;
        for (int round = 0; round < 8; round++) {
            JsonNode state = body(start(exam).andExpect(status().isOk()));
            List<String> ids = new java.util.ArrayList<>();
            state.at("/sections").forEach(section -> section.get("activities").forEach(a -> ids.add(a.get("id").asText())));
            // 1 bài không thẻ + 2 câu "easy" + 1 câu "hard".
            assertThat(ids).hasSize(4).contains(always.toString());
            assertThat(ids.stream().filter(id -> easy.contains(UUID.fromString(id))).count()).isEqualTo(2);
            assertThat(ids.stream().filter(id -> hard.contains(UUID.fromString(id))).count()).isEqualTo(1);
            ids.stream().filter(id -> easy.contains(UUID.fromString(id))).forEach(seenEasy::add);
            UUID attempt = UUID.fromString(state.get("attemptId").asText());
            // Mở lại lần đang làm: đúng danh sách đã bốc.
            JsonNode again = body(start(exam).andExpect(status().isOk()));
            List<String> idsAgain = new java.util.ArrayList<>();
            again.at("/sections").forEach(section -> section.get("activities").forEach(a -> idsAgain.add(a.get("id").asText())));
            assertThat(idsAgain).containsExactlyElementsOf(ids);
            submit(attempt).andExpect(status().isOk());
            previous = attempt;
        }
        assertThat(previous).isNotNull();
        // Qua 8 lần bốc 2 trên 4 câu, gần như chắc chắn thấy nhiều hơn 2 câu khác nhau (xác suất chỉ thấy đúng 2 câu là (1/6)^7).
        assertThat(seenEasy.size()).isGreaterThan(2);
    }

    @Test
    void onlyDrawnActivitiesCanBeSavedAndScored() throws Exception {
        examConfig(exam, config(1, 1)).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        JsonNode state = body(start(exam).andExpect(status().isOk()));
        UUID attempt = UUID.fromString(state.get("attemptId").asText());
        java.util.Set<UUID> drawn = new java.util.HashSet<>();
        state.at("/sections").forEach(section -> section.get("activities").forEach(a -> drawn.add(UUID.fromString(a.get("id").asText()))));
        assertThat(drawn).hasSize(3);
        List<UUID> notDrawn = new java.util.ArrayList<>(easy);
        notDrawn.addAll(hard);
        notDrawn.removeAll(drawn);
        // Lưu bài chưa bốc: như không có trong đề.
        save(attempt, notDrawn.get(0), "{\"optionIds\":[\"a\"]}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        for (UUID id : drawn) {
            save(attempt, id, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        }
        // Chấm chỉ trên 3 bài đã bốc: 3/3 điểm, không phải 3/8.
        submit(attempt).andExpect(status().isOk()).andExpect(jsonPath("$.result.pointsPossible").value(3)).andExpect(jsonPath("$.result.pointsEarned").value(3));
        listed().andExpect(jsonPath("$[0].rules.bestPercent").value(100.0)).andExpect(jsonPath("$[0].rules.passed").value(true));
    }

    @Test
    void theDrawConfigIsValidatedAndPublishingFailsWhenAGroupIsTooSmall() throws Exception {
        // Luật bốc trỏ tới nhóm không có bài nào mang thẻ.
        examConfig(exam, json.writeValueAsString(Map.of("sections", List.of(), "scoreScale", "NONE", "role", "CERT",
                "draw", Map.of("tags", Map.of(easy.get(0).toString(), "easy"), "rules", List.of(Map.of("tag", "hard", "count", 1))))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_INVALID"));
        // Thẻ sai định dạng, số câu bốc 0.
        examConfig(exam, json.writeValueAsString(Map.of("sections", List.of(), "scoreScale", "NONE",
                "draw", Map.of("tags", Map.of(easy.get(0).toString(), "bad tag!"), "rules", List.of())))).andExpect(status().isBadRequest());
        examConfig(exam, json.writeValueAsString(Map.of("sections", List.of(), "scoreScale", "NONE",
                "draw", Map.of("tags", Map.of(easy.get(0).toString(), "easy"), "rules", List.of(Map.of("tag", "easy", "count", 0)))))).andExpect(status().isBadRequest());
        // Cấu hình hợp lệ nhưng nhóm "hard" chỉ có 3 câu mà luật lấy 4: xuất bản bị từ chối.
        examConfig(exam, config(2, 4)).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_MISMATCH"));
        examConfig(exam, config(2, 3)).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        // Không có luật bốc thì đề phát mọi bài như trước.
        examConfig(exam, "{\"sections\":[],\"scoreScale\":\"NONE\"}").andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        JsonNode all = body(start(exam).andExpect(status().isOk()));
        List<String> ids = new java.util.ArrayList<>();
        all.at("/sections").forEach(section -> section.get("activities").forEach(a -> ids.add(a.get("id").asText())));
        assertThat(ids).hasSize(8);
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

    @Test
    void aSubmittedExamCountsAsDoneOnTheMapAndHomeEvenWhenOnlyADrawnPartWasAnswered() throws Exception {
        examConfig(exam, config(1, 1)).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        // Đang làm dở (chưa nộp): vẫn là bài đang học.
        JsonNode state = body(start(exam).andExpect(status().isOk()));
        UUID attempt = UUID.fromString(state.get("attemptId").asText());
        mvc.perform(MockMvcRequestBuilders.get("/api/student/courses/" + course).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[?(@.id=='" + exam + "')].activitiesDone").value(0));
        mvc.perform(MockMvcRequestBuilders.get("/api/student/home").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.resume.lessonId").value(exam.toString()));
        // Nộp: chỉ 3 trong 8 câu của ngân hàng được bốc, nhưng đề tính là xong.
        for (com.fasterxml.jackson.databind.JsonNode section : state.at("/sections")) {
            for (com.fasterxml.jackson.databind.JsonNode a : section.get("activities")) {
                save(attempt, UUID.fromString(a.get("id").asText()), "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
            }
        }
        submit(attempt).andExpect(status().isOk());
        mvc.perform(MockMvcRequestBuilders.get("/api/student/courses/" + course).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[?(@.id=='" + exam + "')].activitiesDone").value(8))
                .andExpect(jsonPath("$.lessonsDone").value(1));
        mvc.perform(MockMvcRequestBuilders.get("/api/student/home").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.resume").doesNotExist());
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
