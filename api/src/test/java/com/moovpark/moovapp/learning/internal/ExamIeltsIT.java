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
 * Đề IELTS (B25): bài đọc kèm câu con (PASSAGE), đề làm từng phần với đồng hồ riêng, quy đổi điểm thô sang band, và giáo viên chấm bài viết.
 */
@SpringBootTest(properties = "moovapp.ai.mode=fake")
@AutoConfigureMockMvc
class ExamIeltsIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    @Autowired com.moovpark.moovapp.learning.ExamWritings examWritings;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID lesson;
    UUID passage;
    UUID reading1;
    UUID reading2;
    UUID writing;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '3000' WHERE key = 'exam.saves_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'exam.starts_per_hour'");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = owner(fixtures, centerA, "owner-a@example.com");
        ownerB = owner(fixtures, centerB, "owner-b@example.com");
        // AI chấm nháp do trung tâm trả bằng lượt mua thêm (V174): cấp sẵn cho cả hai trung tâm. Luật trừ lượt test ở WritingDraftRunsIT.
        jdbc.update("INSERT INTO quota_ai_balances (center_id, writing_runs) VALUES (?, 100), (?, 100)", centerA, centerB);
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);

        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "IELTS Academic")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Mock 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = UUID.fromString(body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "IELTS mock", "kind", "EXAM")).andExpect(status().isCreated())).at("/modules/0/lessons/0/id").asText());
        String passageContent = "{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"PASSAGE-TEXT The giraffe is tall.\"}],\"questions\":["
                + "{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"Tallest?\",\"options\":[{\"id\":\"a\",\"text\":\"Giraffe\",\"correct\":true},{\"id\":\"b\",\"text\":\"Cat\"}]},"
                + "{\"id\":\"q2\",\"kind\":\"TFNG\",\"prompt\":\"Lives in Asia.\",\"answer\":\"FALSE\"},"
                + "{\"id\":\"q3\",\"kind\":\"FILL\",\"prompt\":\"The ____ one.\",\"answers\":[\"tallest\"]},"
                + "{\"id\":\"q4\",\"kind\":\"TFNG\",\"prompt\":\"Eats leaves.\",\"answer\":\"NOT_GIVEN\"}],\"explanation\":\"EXPL-P-secret\"}";
        passage = activity("PASSAGE", passageContent, "Listening", 4);
        reading1 = activity("MCQ", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Red\"},{\"id\":\"b\",\"text\":\"Blue\",\"correct\":true}]}", "Reading", 1);
        reading2 = activity("MCQ", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"One\",\"correct\":true},{\"id\":\"b\",\"text\":\"Two\"}]}", "Reading", 1);
        writing = activity("WRITING", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Write about your city.\"}],\"maxWords\":150}", "Writing", null);
        enroll(anna, centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'exam.starts_per_hour'");
    }

    private void configure() throws Exception {
        String config = "{\"sections\":[{\"name\":\"Listening\",\"minutes\":10},{\"name\":\"Reading\",\"minutes\":10},{\"name\":\"Writing\",\"minutes\":10}],\"scoreScale\":\"IELTS_BAND\",\"scoreTable\":{"
                + "\"Listening\":[{\"min\":0,\"score\":0},{\"min\":2,\"score\":5.0},{\"min\":4,\"score\":7.0}],\"Reading\":[{\"min\":0,\"score\":0},{\"min\":1,\"score\":4.5},{\"min\":2,\"score\":6.0}]}}";
        mvc.perform(put(base("/lessons/" + lesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(config))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scoreScale").value("IELTS_BAND"));
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
    }

    @Test
    void anotherCenterCannotReadOrChangeTheExamConfig() throws Exception {
        String path = base("/lessons/" + lesson + "/exam-config");
        mvc.perform(MockMvcRequestBuilders.get(path).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        mvc.perform(put(path).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sections\":[],\"scoreScale\":\"NONE\"}")).andExpect(status().isNotFound());
        mvc.perform(MockMvcRequestBuilders.get(path).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk());
    }

    @Test
    void theExamConfigIsValidatedAndTheSectionsMustMatchTheActivitiesAtPublishTime() throws Exception {
        // Cấu hình sai: tổng giờ quá 300, điểm thang sai bước, bảng không bắt đầu từ 0, phần trùng tên.
        for (String bad : List.of("{\"sections\":[{\"name\":\"A\",\"minutes\":200},{\"name\":\"B\",\"minutes\":200}],\"scoreScale\":\"NONE\"}",
                "{\"sections\":[],\"scoreScale\":\"IELTS_BAND\",\"scoreTable\":{\"Listening\":[{\"min\":0,\"score\":6.3}]}}",
                "{\"sections\":[],\"scoreScale\":\"IELTS_BAND\",\"scoreTable\":{\"Listening\":[{\"min\":1,\"score\":6.0}]}}",
                "{\"sections\":[],\"scoreScale\":\"NONE\",\"scoreTable\":{\"Listening\":[{\"min\":0,\"score\":0}]}}",
                "{\"sections\":[{\"name\":\"A\",\"minutes\":0}],\"scoreScale\":\"NONE\"}")) {
            mvc.perform(put(base("/lessons/" + lesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(bad))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_INVALID"));
        }
        // Giờ của phần "Speaking" không có bài tập nào: xuất bản bị từ chối.
        mvc.perform(put(base("/lessons/" + lesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sections\":[{\"name\":\"Listening\",\"minutes\":10},{\"name\":\"Reading\",\"minutes\":10},{\"name\":\"Writing\",\"minutes\":10},{\"name\":\"Speaking\",\"minutes\":10}],\"scoreScale\":\"NONE\"}")).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_MISMATCH"));
        // Bảng quy đổi cho phần không có trong đề cũng bị từ chối.
        mvc.perform(put(base("/lessons/" + lesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sections\":[],\"scoreScale\":\"IELTS_BAND\",\"scoreTable\":{\"Speaking\":[{\"min\":0,\"score\":0}]}}")).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_MISMATCH"));
        // Bài tập chung (không phần) thì không có giờ theo phần.
        activity("MCQ", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"A\",\"correct\":true},{\"id\":\"b\",\"text\":\"B\"}]}", null, 1);
        mvc.perform(put(base("/lessons/" + lesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sections\":[{\"name\":\"Listening\",\"minutes\":10},{\"name\":\"Reading\",\"minutes\":10},{\"name\":\"Writing\",\"minutes\":10}],\"scoreScale\":\"NONE\"}")).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_MISMATCH"));
    }

    @Test
    void sectionsOpenOneAtATimeWithTheirOwnClockAndLockedSectionsAreNotRecoverable() throws Exception {
        configure();
        String started = start().andExpect(status().isOk()).andExpect(jsonPath("$.timeLimitMinutes").value(30)).andExpect(jsonPath("$.currentSection").value(0))
                .andExpect(jsonPath("$.plan.length()").value(3)).andExpect(jsonPath("$.plan[0].status").value("CURRENT")).andExpect(jsonPath("$.plan[1].status").value("UPCOMING"))
                .andExpect(jsonPath("$.sections.length()").value(1)).andExpect(jsonPath("$.sections[0].name").value("Listening")).andReturn().getResponse().getContentAsString();
        // Chỉ phần Listening lộ ra; bài đọc của phần sau và đáp án của bài đọc kèm câu con không lộ.
        assertThat(started).contains("PASSAGE-TEXT").doesNotContain("Blue").doesNotContain("Write about your city").doesNotContain("secret").doesNotContain("\"correct\"")
                .doesNotContain("NOT_GIVEN").doesNotContain("tallest");
        UUID attempt = UUID.fromString(json.readTree(started).get("attemptId").asText());

        String listeningAnswer = "{\"answers\":{\"q1\":{\"optionIds\":[\"a\"]},\"q2\":{\"value\":\"FALSE\"},\"q3\":{\"text\":\"Tallest\"},\"q4\":{\"value\":\"NOT_GIVEN\"}}}";
        save(attempt, passage, listeningAnswer).andExpect(status().isNoContent());
        // Phần chưa tới chưa lưu được.
        save(attempt, reading1, "{\"optionIds\":[\"b\"]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_SECTION_LOCKED"));

        // Sang Reading: Listening khoá, đáp án Listening không còn trả về.
        String reading = mvc.perform(next(attempt)).andExpect(status().isOk()).andExpect(jsonPath("$.currentSection").value(1)).andExpect(jsonPath("$.sections[0].name").value("Reading"))
                .andExpect(jsonPath("$.plan[0].status").value("DONE")).andReturn().getResponse().getContentAsString();
        assertThat(reading).doesNotContain("PASSAGE-TEXT").contains("Blue");
        save(attempt, passage, listeningAnswer).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_SECTION_LOCKED"));
        save(attempt, reading1, "{\"optionIds\":[\"b\"]}").andExpect(status().isNoContent());
        // Bấm đúp "sang phần kế" ở Reading: lần hai là sang Writing (mỗi lần một phần), không làm hỏng gì.
        mvc.perform(next(attempt)).andExpect(status().isOk()).andExpect(jsonPath("$.currentSection").value(2));
        save(attempt, writing, "{\"text\":\"My city is lovely.\"}").andExpect(status().isNoContent());
        mvc.perform(next(attempt)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_LAST_SECTION"));
    }

    @Test
    void aSectionThatRunsOutOfTimeLocksByItselfWithoutAnyJob() throws Exception {
        configure();
        UUID attempt = UUID.fromString(body(start().andExpect(status().isOk())).get("attemptId").asText());
        // Lùi giờ bắt đầu 11 phút: Listening (10 phút) đã hết, đang ở Reading dù không ai bấm gì.
        jdbc.update("UPDATE exam_attempts SET started_at = started_at - interval '11 minutes', deadline_at = deadline_at - interval '11 minutes' WHERE id = ?", attempt);
        mvc.perform(MockMvcRequestBuilders.get("/api/student/exams/" + attempt).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.currentSection").value(1)).andExpect(jsonPath("$.sections[0].name").value("Reading"));
        save(attempt, passage, "{\"answers\":{}}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_SECTION_LOCKED"));
        save(attempt, reading2, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
    }

    @Test
    void rawScoresBecomeBandsAndTheOverallBandWaitsForTheTeacherToGradeWriting() throws Exception {
        configure();
        UUID attempt = UUID.fromString(body(start().andExpect(status().isOk())).get("attemptId").asText());
        save(attempt, passage, "{\"answers\":{\"q1\":{\"optionIds\":[\"a\"]},\"q2\":{\"value\":\"FALSE\"},\"q3\":{\"text\":\"Tallest\"},\"q4\":{\"value\":\"NOT_GIVEN\"}}}").andExpect(status().isNoContent());
        mvc.perform(next(attempt)).andExpect(status().isOk());
        save(attempt, reading1, "{\"optionIds\":[\"b\"]}").andExpect(status().isNoContent());
        mvc.perform(next(attempt)).andExpect(status().isOk());
        save(attempt, writing, "{\"text\":\"My city is lovely and big.\"}").andExpect(status().isNoContent());

        // Nộp: Listening thô 4 -> 7.0; Reading thô 1 -> 4.5; Writing chờ chấm nên chưa có điểm tổng.
        mvc.perform(submit(attempt)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.scale.kind").value("IELTS_BAND")).andExpect(jsonPath("$.scale.sections[0].raw").value(4)).andExpect(jsonPath("$.scale.sections[0].score").value(7.0))
                .andExpect(jsonPath("$.scale.sections[1].score").value(4.5)).andExpect(jsonPath("$.scale.sections[2].pending").value(true))
                .andExpect(jsonPath("$.scale.pendingWriting").value(true)).andExpect(jsonPath("$.scale.overall").doesNotExist());

        // Danh sách đề của học sinh: thuộc nhóm IELTS·TOEIC, có giờ từng phần, lần thi gần nhất chờ chấm Writing.
        mvc.perform(MockMvcRequestBuilders.get("/api/student/exams").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].track").value("IELTS_TOEIC")).andExpect(jsonPath("$[0].scoreScale").value("IELTS_BAND"))
                .andExpect(jsonPath("$[0].sections[0].name").value("Listening")).andExpect(jsonPath("$[0].sections[0].minutes").value(10)).andExpect(jsonPath("$[0].last.status").value("SUBMITTED"))
                .andExpect(jsonPath("$[0].last.pendingWriting").value(true));

        // Giáo viên thấy bài viết chờ chấm (biệt danh, không tên thật), đề bài và bài làm.
        JsonNode pending = body(mvc.perform(MockMvcRequestBuilders.get("/api/admin/reports/exam-writings").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)));
        assertThat(pending.at("/items/0/text").asText()).isEqualTo("My city is lovely and big.");
        assertThat(pending.at("/items/0/status").asText()).isEqualTo("PENDING");
        assertThat(pending.at("/items/0/scoreScale").asText()).isEqualTo("IELTS_BAND");
        assertThat(pending.at("/items/0/prompt").toString()).contains("Write about your city");
        // Trung tâm khác không thấy và không chấm được.
        mvc.perform(MockMvcRequestBuilders.get("/api/admin/reports/exam-writings").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        grade("b", ownerB, attempt, 6.5, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("WRITING_NOT_FOUND"));
        // Điểm sai thang (6.3 không phải bội của 0,5) bị từ chối.
        grade("a", ownerA, attempt, 6.3, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GRADE_INVALID"));

        grade("a", ownerA, attempt, 6.5, "Good ideas, fix the grammar.").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("GRADED")).andExpect(jsonPath("$.score").value(6.5));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'exam.writing_grade'", Long.class)).isEqualTo(1);
        mvc.perform(MockMvcRequestBuilders.get("/api/admin/reports/exam-writings").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(jsonPath("$.total").value(0));

        // Học sinh thấy điểm: (7.0 + 4.5 + 6.5) / 3 = 6.0, kèm nhận xét của giáo viên.
        mvc.perform(MockMvcRequestBuilders.get("/api/student/exams/" + attempt).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.scale.pendingWriting").value(false)).andExpect(jsonPath("$.scale.overall").value(6.0)).andExpect(jsonPath("$.scale.sections[2].score").value(6.5))
                .andExpect(jsonPath("$.writing[0].comment").value("Good ideas, fix the grammar."));
        // Chấm lại ghi đè.
        grade("a", ownerA, attempt, 7.5, null).andExpect(status().isOk());
        mvc.perform(MockMvcRequestBuilders.get("/api/student/exams/" + attempt).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(jsonPath("$.scale.overall").value(6.5));
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    /** AI chấm nháp: tắt mặc định, chỉ giáo viên trung tâm đó, tôn trọng phụ huynh, và KHÔNG thành điểm chính thức. */
    @Test
    void theAiDraftIsOffByDefaultTeacherOnlyAndNeverBecomesTheOfficialGrade() throws Exception {
        configure();
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key IN ('ai.enabled', 'ai.writing_grade_enabled')");
        UUID attempt = UUID.fromString(body(start().andExpect(status().isOk())).get("attemptId").asText());
        mvc.perform(next(attempt)).andExpect(status().isOk());
        mvc.perform(next(attempt)).andExpect(status().isOk());
        save(attempt, writing, "{\"text\":\"My city is lovely and big.\"}").andExpect(status().isNoContent());
        mvc.perform(submit(attempt)).andExpect(status().isOk());

        Map<String, Object> email = Map.of("rubric", "CAMBRIDGE_A2_KEY", "taskType", "EMAIL", "feedbackLanguage", "vi");
        mvc.perform(MockMvcRequestBuilders.get("/api/admin/ai/exam-writings/status").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        draft("a", ownerA, attempt, null).andExpect(status().isOk()).andExpect(jsonPath("$.draft").doesNotExist());
        draft("a", ownerA, attempt, email).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("WRITING_DRAFT_OFF"));
        try {
            jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key IN ('ai.enabled', 'ai.writing_grade_enabled')");
            draft("a", ownerA, attempt, Map.of("rubric", "IELTS_ACADEMIC", "taskType", "IELTS_TASK_1")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WRITING_DRAFT_INVALID"));
            draft("a", ownerA, attempt, Map.of("rubric", "CAMBRIDGE_A2_KEY", "taskType", "PICTURE_STORY")).andExpect(status().isBadRequest());
            draft("b", ownerB, attempt, email).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("WRITING_NOT_FOUND"));

            jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, false) ON CONFLICT (student_id) DO UPDATE SET ai_enabled = false", anna.studentId());
            draft("a", ownerA, attempt, email).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("WRITING_DRAFT_NOT_ALLOWED"));
            jdbc.update("UPDATE student_parent_settings SET ai_enabled = true WHERE student_id = ?", anna.studentId());

            draft("a", ownerA, attempt, email).andExpect(status().isOk()).andExpect(jsonPath("$.draft.grade.status").value("GRADED")).andExpect(jsonPath("$.draft.grade.total").value(7.0));
            draft("a", ownerA, attempt, null).andExpect(jsonPath("$.draft.rubric").value("CAMBRIDGE_A2_KEY")).andExpect(jsonPath("$.draft.grade.criteria[0].code").value("CONTENT"));
            draft("b", ownerB, attempt, null).andExpect(jsonPath("$.draft").doesNotExist());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM exam_writing_grades", Long.class)).isZero();
        } finally {
            jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key IN ('ai.enabled', 'ai.writing_grade_enabled')");
        }
    }

    @Test
    void agreementCountsOnlyEssaysTheTeacherGradedBeforeSeeingTheAiScore() throws Exception {
        // Đề không thang: điểm giáo viên 0 đến 100, so được với điểm AI (bản giả cho 7/10).
        UUID second = activity("WRITING", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Write about your school.\"}]}", "Writing", null);
        UUID third = activity("WRITING", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Discuss both views.\"}]}", "Writing", null);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        UUID attempt = UUID.fromString(body(start().andExpect(status().isOk())).get("attemptId").asText());
        save(attempt, writing, "{\"text\":\"My city is lovely.\"}").andExpect(status().isNoContent());
        save(attempt, second, "{\"text\":\"My school is big.\"}").andExpect(status().isNoContent());
        save(attempt, third, "{\"text\":\"Some people agree.\"}").andExpect(status().isNoContent());
        mvc.perform(submit(attempt)).andExpect(status().isOk());
        Map<String, Object> email = Map.of("rubric", "CAMBRIDGE_A2_KEY", "taskType", "EMAIL");
        String agreement = "/api/admin/ai/exam-writings/agreement";
        try {
            jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key IN ('ai.enabled', 'ai.writing_grade_enabled')");
            grade("a", ownerA, attempt, 55, null).andExpect(status().isOk());
            draft("a", ownerA, attempt, email).andExpect(status().isOk());
            // Bài thứ hai: xem AI rồi mới chấm nên không được tính, kể cả khi bấm chấm lại sau đó.
            String url = "/api/admin/ai/exam-writings/" + attempt + "/" + second + "/draft";
            staff(post(url), email).andExpect(status().isOk());
            staff(put("/api/admin/reports/exam-writings/" + attempt + "/" + second), Map.of("score", 70)).andExpect(status().isOk());
            staff(post(url), email).andExpect(status().isOk());
            // Bài thứ nhất sửa điểm sau khi đã xem AI, và chạy AI lại bằng dạng đề khác: số đo giữ nguyên cặp chấm mù ban đầu.
            grade("a", ownerA, attempt, 68, "sửa").andExpect(status().isOk());
            draft("a", ownerA, attempt, Map.of("rubric", "CAMBRIDGE_B1_PRELIMINARY", "taskType", "STORY")).andExpect(status().isOk());
            // Bài thứ ba chấm tay trước nhưng AI chấm theo band IELTS: không quy ra phần trăm nên không vào số đo, kể cả khi sau đó chạy lại theo Cambridge.
            String ielts = "/api/admin/ai/exam-writings/" + attempt + "/" + third + "/draft";
            staff(put("/api/admin/reports/exam-writings/" + attempt + "/" + third), Map.of("score", 40)).andExpect(status().isOk());
            staff(post(ielts), Map.of("rubric", "IELTS_ACADEMIC", "taskType", "IELTS_TASK_2")).andExpect(status().isOk());
            staff(post(ielts), email).andExpect(status().isOk());

            mvc.perform(MockMvcRequestBuilders.get(agreement).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.leftOut").value(1)).andExpect(jsonPath("$.tasks[0].taskType").value("EMAIL")).andExpect(jsonPath("$.tasks[0].pairs").value(1))
                    .andExpect(jsonPath("$.tasks[0].meanGap").value(15.0)).andExpect(jsonPath("$.tasks[0].within10").value(0)).andExpect(jsonPath("$.tasks[1]").doesNotExist());
            mvc.perform(MockMvcRequestBuilders.get(agreement).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.tasks").isEmpty()).andExpect(jsonPath("$.leftOut").value(0));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key IN ('ai.enabled', 'ai.writing_grade_enabled')");
        }
    }

    @Test
    void theStoredAiGuideReachesTheTeacherButNeverTheStudentAndMoversSentencesSeeEachOther() throws Exception {
        String guide = ",\"aiGuide\":{\"rubric\":\"CAMBRIDGE_A1_MOVERS\",\"taskType\":\"MOVERS_WRITE_SENTENCE\",\"visualFacts\":\"SECRET-FACTS a dog\",\"contentPoints\":[\" SECRET-POINT \",\"\"]}}";
        UUID first = activity("WRITING", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Sentence five.\"}]" + guide, "Writing", null);
        UUID second = activity("WRITING", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Sentence six.\"}]" + guide, "Writing", null);
        // Câu thuộc tranh KHÁC: không được ghép với hai câu trên.
        UUID otherPicture = activity("WRITING", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Another picture.\"}]" + guide.replace("a dog", "a cat"), "Writing", null);
        // Đề có hình mà thiếu mô tả tranh, hay dạng đề lạ: không lưu được.
        for (String bad : List.of("{\"rubric\":\"CAMBRIDGE_A1_MOVERS\",\"taskType\":\"MOVERS_WRITE_SENTENCE\"}", "{\"rubric\":\"IELTS_ACADEMIC\",\"taskType\":\"IELTS_TASK_1\"}",
                "{\"rubric\":\"IELTS_GENERAL\",\"taskType\":\"IELTS_TASK_9\"}")) {
            staff(post(base("/lessons/" + lesson + "/activities")), Map.of("type", "WRITING", "title", "Sai", "content",
                    json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"x\"}],\"aiGuide\":" + bad + "}"))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        }
        // Bài Cambridge chỉ xuất bản được ở đề không thang (luật V171), vẫn chia phần có giờ như đề IELTS ở trên.
        mvc.perform(put(base("/lessons/" + lesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sections\":[{\"name\":\"Listening\",\"minutes\":10},{\"name\":\"Reading\",\"minutes\":10},{\"name\":\"Writing\",\"minutes\":10}],\"scoreScale\":\"NONE\"}"))
                .andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        String started = start().andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID attempt = UUID.fromString(json.readTree(started).get("attemptId").asText());
        String reading = mvc.perform(next(attempt)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String writingSection = mvc.perform(next(attempt)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(writingSection).contains("Sentence five.");
        assertThat(started + reading + writingSection).doesNotContain("aiGuide").doesNotContain("SECRET-");
        save(attempt, first, "{\"text\":\"The dog runs.\"}").andExpect(status().isNoContent());
        save(attempt, second, "{\"text\":\"The dog sits.\"}").andExpect(status().isNoContent());
        save(attempt, otherPicture, "{\"text\":\"The cat sleeps.\"}").andExpect(status().isNoContent());
        assertThat(mvc.perform(submit(attempt)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).doesNotContain("SECRET-");

        mvc.perform(MockMvcRequestBuilders.get("/api/admin/ai/exam-writings/" + attempt + "/" + first + "/draft").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.guide.taskType").value("MOVERS_WRITE_SENTENCE")).andExpect(jsonPath("$.guide.contentPoints[0]").value("SECRET-POINT"))
                .andExpect(jsonPath("$.guide.contentPoints[1]").doesNotExist());
        mvc.perform(MockMvcRequestBuilders.get("/api/admin/ai/exam-writings/" + attempt + "/" + first + "/draft").header("X-Forwarded-Host", host("b")).cookie(ownerB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.guide").doesNotExist());
        assertThat(examWritings.find(centerA, attempt, first).orElseThrow().siblingText()).isEqualTo("The dog sits.");
        assertThat(examWritings.find(centerA, attempt, second).orElseThrow().siblingText()).isEqualTo("The dog runs.");
        assertThat(examWritings.find(centerA, attempt, otherPicture).orElseThrow().siblingText()).isNull();
        try {
            jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key IN ('ai.enabled', 'ai.writing_grade_enabled')");
            // Mở lại bản nháp phải thấy đúng ý và mô tả tranh đã dùng để chấm, kể cả khi khác cài đặt soạn sẵn.
            String url = "/api/admin/ai/exam-writings/" + attempt + "/" + first + "/draft";
            staff(post(url), Map.of("rubric", "CAMBRIDGE_A1_MOVERS", "taskType", "MOVERS_WRITE_SENTENCE", "contentPoints", List.of("edited point"), "visualFacts", "edited facts")).andExpect(status().isOk());
            mvc.perform(MockMvcRequestBuilders.get(url).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(jsonPath("$.draft.contentPoints[0]").value("edited point"))
                    .andExpect(jsonPath("$.draft.visualFacts").value("edited facts"));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key IN ('ai.enabled', 'ai.writing_grade_enabled')");
        }
    }

    private ResultActions draft(String suffix, Cookie teacher, UUID attempt, Map<String, Object> body) throws Exception {
        String url = "/api/admin/ai/exam-writings/" + attempt + "/" + writing + "/draft";
        MockHttpServletRequestBuilder request = body == null ? MockMvcRequestBuilders.get(url) : post(url).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).cookie(teacher));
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

    private UUID activity(String type, String contentJson, String section, Integer points) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        request.put("section", section);
        request.put("points", points);
        staff(post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lesson);
    }

    private ResultActions start() throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/lessons/" + lesson + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()));
    }

    private ResultActions save(UUID attempt, UUID activityId, String answerJson) throws Exception {
        return mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + activityId).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":" + answerJson + "}"));
    }

    private MockHttpServletRequestBuilder next(UUID attempt) {
        return post("/api/student/exams/" + attempt + "/sections/next").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies());
    }

    private MockHttpServletRequestBuilder submit(UUID attempt) {
        return post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies());
    }

    private ResultActions grade(String suffix, Cookie teacher, UUID attempt, double score, String comment) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("score", score);
        body.put("comment", comment);
        return mvc.perform(put("/api/admin/reports/exam-writings/" + attempt + "/" + writing).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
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
