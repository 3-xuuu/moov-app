package com.moovpark.moovapp.content.internal;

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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Studio cho đề thi (plan mục 4.8, tuần 5, lát B4a): giờ làm bài của bài học EXAM, phần (kỹ năng) của bài tập, bài viết chỉ
 * trong đề thi, snapshot có giờ và phần, và đề thi không phát hay chấm từng bài cho học sinh.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExamStudioIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String PROMPT = "[{\"type\":\"TEXT\",\"markdown\":\"Đề\"}]";
    private static final String MCQ = "{\"prompt\":" + PROMPT + ",\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    UUID course;
    UUID module;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com");
        ownerB = member(fixtures, centerB, "owner-b@example.com");
        course = UUID.fromString(body(send(post("/api/admin/courses"), "a", ownerA, Map.of("title", "Movers")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(send(post(base() + "/modules"), "a", ownerA, Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'exam.default_minutes'");
    }

    @Test
    void anExamLessonHasATimeLimitAndAStandardLessonNever() throws Exception {
        // Không gửi giờ: lấy setting exam.default_minutes (web hiện tại chưa gửi giờ).
        JsonNode tree = body(send(post(base() + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", "Mock 1", "kind", "EXAM")).andExpect(status().isCreated()));
        assertThat(tree.at("/modules/0/lessons/0/timeLimitMinutes").asInt()).isEqualTo(30);
        jdbc.update("UPDATE platform_settings SET value = '45' WHERE key = 'exam.default_minutes'");
        send(post(base() + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", "Mock 2", "kind", "EXAM")).andExpect(jsonPath("$.modules[0].lessons[1].timeLimitMinutes").value(45));
        send(post(base() + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", "Mock 3", "kind", "EXAM", "timeLimitMinutes", 90))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.modules[0].lessons[2].timeLimitMinutes").value(90));
        send(post(base() + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", "Bài thường", "kind", "STANDARD"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.modules[0].lessons[3].timeLimitMinutes").doesNotExist());

        // Sửa tên không đổi giờ đã đặt; sửa giờ thì đổi.
        UUID mock3 = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        UUID third = lessonId(2);
        send(patch(base() + "/lessons/" + third), "a", ownerA, Map.of("title", "Mock 3 (sửa)", "kind", "EXAM")).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[2].timeLimitMinutes").value(90));
        send(patch(base() + "/lessons/" + third), "a", ownerA, Map.of("title", "Mock 3", "kind", "EXAM", "timeLimitMinutes", 60)).andExpect(jsonPath("$.modules[0].lessons[2].timeLimitMinutes").value(60));
        assertThat(mock3).isNotNull();

        // Giờ ngoài khoảng, hoặc gửi giờ cho bài thường: 400.
        send(post(base() + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", "X", "kind", "EXAM", "timeLimitMinutes", 301)).andExpect(status().isBadRequest());
        send(post(base() + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", "X", "kind", "EXAM", "timeLimitMinutes", 0)).andExpect(status().isBadRequest());
        send(post(base() + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", "X", "kind", "STANDARD", "timeLimitMinutes", 20))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LESSON_INVALID"));
    }

    @Test
    void theKindOfALessonThatAlreadyHasActivitiesCannotChange() throws Exception {
        UUID lesson = addLesson("Bài", "STANDARD");
        addActivity(lesson, "MCQ", MCQ, null).andExpect(status().isCreated());
        send(patch(base() + "/lessons/" + lesson), "a", ownerA, Map.of("title", "Bài", "kind", "EXAM")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LESSON_NOT_EMPTY"));
        // Cùng loại thì sửa được.
        send(patch(base() + "/lessons/" + lesson), "a", ownerA, Map.of("title", "Bài mới", "kind", "STANDARD")).andExpect(status().isOk());
        // Lesson rỗng đổi loại được, và giờ theo loại mới.
        UUID empty = addLesson("Trống", "STANDARD");
        send(patch(base() + "/lessons/" + empty), "a", ownerA, Map.of("title", "Trống", "kind", "EXAM")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT time_limit_minutes FROM lessons WHERE id = ?", Integer.class, empty)).isEqualTo(30);
        send(patch(base() + "/lessons/" + empty), "a", ownerA, Map.of("title", "Trống", "kind", "STANDARD")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT time_limit_minutes FROM lessons WHERE id = ?", Integer.class, empty)).isNull();
    }

    @Test
    void sectionsBelongToExamLessonsAndWritingToBothKinds() throws Exception {
        UUID standard = addLesson("Thường", "STANDARD");
        UUID exam = addLesson("Thi", "EXAM");
        String writing = "{\"prompt\":" + PROMPT + ",\"maxWords\":40}";

        addActivity(standard, "MCQ", MCQ, "Listening").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        addActivity(standard, "MCQ", MCQ, null).andExpect(status().isCreated());
        // Bài viết luyện tập ở bài học thường: không chấm nên điểm 0.
        addActivity(standard, "WRITING", writing, null).andExpect(status().isCreated()).andExpect(jsonPath("$.modules[0].lessons[0].activities[1].points").value(0));

        addActivity(exam, "MCQ", MCQ, " Listening ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.modules[0].lessons[1].activities[0].section").value("Listening"));
        // Đề thi: phần không bắt buộc (web hiện tại chưa gửi); bài viết không chấm nên điểm luôn 0.
        addActivity(exam, "MCQ", MCQ, null).andExpect(status().isCreated()).andExpect(jsonPath("$.modules[0].lessons[1].activities[1].section").doesNotExist());
        addActivity(exam, "WRITING", writing, "Writing").andExpect(status().isCreated())
                .andExpect(jsonPath("$.modules[0].lessons[1].activities[2].type").value("WRITING"))
                .andExpect(jsonPath("$.modules[0].lessons[1].activities[2].points").value(0));
        // Sửa bài tập đổi được phần, và vẫn bị chặn đặt phần cho bài học thường.
        UUID first = UUID.fromString(body(send(get(base()), "a", ownerA)).at("/modules/0/lessons/1/activities/0/id").asText());
        send(put(base() + "/activities/" + first), "a", ownerA, activity("MCQ", MCQ, "Reading")).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[1].activities[0].section").value("Reading"));
        UUID plain = UUID.fromString(body(send(get(base()), "a", ownerA)).at("/modules/0/lessons/0/activities/0/id").asText());
        send(put(base() + "/activities/" + plain), "a", ownerA, activity("MCQ", MCQ, "Reading")).andExpect(status().isBadRequest());
        send(get(base() + "/activities/" + first), "a", ownerA).andExpect(jsonPath("$.section").value("Reading"));
    }

    @Test
    void publishingRefusesAStandardLessonThatHoldsExamOnlyContent() throws Exception {
        UUID standard = addLesson("Thường", "STANDARD");
        addActivity(standard, "MCQ", MCQ, null).andExpect(status().isCreated());
        // Luật đã giữ lúc ghi; giả lập dữ liệu sai (ghi thẳng DB) để kiểm tra chốt cuối lúc xuất bản.
        jdbc.update("UPDATE activities SET section = 'Reading' WHERE lesson_id = ?", standard);
        send(post(base() + "/publish"), "a", ownerA, Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LESSON_INVALID"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_versions", Long.class)).isZero();
    }

    @Test
    void thePublishedSnapshotKeepsTheTimeLimitAndSections() throws Exception {
        UUID exam = addLesson("Thi", "EXAM");
        addActivity(exam, "MCQ", MCQ, "Reading").andExpect(status().isCreated());
        send(post(base() + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());

        JsonNode snapshot = json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, course));
        assertThat(snapshot.get("schema").asInt()).isEqualTo(18);
        assertThat(snapshot.at("/modules/0/lessons/0/timeLimitMinutes").asInt()).isEqualTo(30);
        assertThat(snapshot.at("/modules/0/lessons/0/activities/0/section").asText()).isEqualTo("Reading");
    }

    @Test
    void studentsCannotOpenOrGradeAnExamLessonOneActivityAtATime() throws Exception {
        UUID exam = addLesson("Thi", "EXAM");
        addActivity(exam, "MCQ", MCQ, "Reading").andExpect(status().isCreated());
        UUID activity = UUID.fromString(body(send(get(base()), "a", ownerA)).at("/modules/0/lessons/0/activities/0/id").asText());
        send(post(base() + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());
        StudentFixtures.Browser anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);

        // Sườn khoá có giờ làm bài để app hiện "30 phút"; bài học thì không mở được, và nộp từng bài thì không chấm.
        mvc.perform(getS("/api/student/courses/" + course, anna)).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[0].kind").value("EXAM"))
                .andExpect(jsonPath("$.modules[0].lessons[0].timeLimitMinutes").value(30));
        mvc.perform(getS("/api/student/courses/" + course + "/lessons/" + lessonId(0), anna)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAM_ONLY"));
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + activity + "/attempts")
                        .header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"optionIds\":[\"a\"]}}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_ONLY"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts", Long.class)).isZero();
    }

    @Test
    void examSettingsAndRulesStayInsideTheOwnCenter() throws Exception {
        UUID exam = addLesson("Thi", "EXAM");
        // Trung tâm B không đụng được bài học và bài tập của A.
        send(patch(base() + "/lessons/" + exam), "b", ownerB, Map.of("title", "Hack", "kind", "EXAM", "timeLimitMinutes", 5)).andExpect(status().isNotFound());
        send(post(base() + "/lessons/" + exam + "/activities"), "b", ownerB, activity("MCQ", MCQ, "Reading")).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT time_limit_minutes FROM lessons WHERE id = ?", Integer.class, exam)).isEqualTo(30);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private String base() {
        return "/api/admin/courses/" + course;
    }

    private UUID addLesson(String title, String kind) throws Exception {
        JsonNode tree = body(send(post(base() + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        JsonNode lessons = tree.at("/modules/0/lessons");
        return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
    }

    private UUID lessonId(int index) {
        return jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? ORDER BY position OFFSET ? LIMIT 1", UUID.class, course, index);
    }

    private Map<String, Object> activity(String type, String contentJson, String section) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        request.put("section", section);
        return request;
    }

    private ResultActions addActivity(UUID lesson, String type, String contentJson, String section) throws Exception {
        return send(post(base() + "/lessons/" + lesson + "/activities"), "a", ownerA, activity(type, contentJson, section));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String suffix, Cookie by) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").header("Origin", ORIGIN).cookie(by));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by) {
        return get(path).header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(by.cookies());
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
