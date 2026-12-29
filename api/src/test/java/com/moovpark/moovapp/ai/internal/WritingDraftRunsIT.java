package com.moovpark.moovapp.ai.internal;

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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AI chấm nháp bài viết trừ lượt của trung tâm (V174): trừ theo hệ, trả khi hỏng, không âm, không dùng chung. */
@SpringBootTest(properties = "moovapp.ai.mode=fake")
@AutoConfigureMockMvc
class WritingDraftRunsIT {

    private static final Map<String, Object> IELTS = Map.of("rubric", "IELTS_ACADEMIC", "taskType", "IELTS_TASK_2");
    private static final Map<String, Object> CAMBRIDGE = Map.of("rubric", "CAMBRIDGE_A2_KEY", "taskType", "EMAIL");
    private static final Map<String, Object> TOEIC = Map.of("rubric", "TOEIC_SW", "taskType", "TOEIC_W_WRITTEN_REQUEST");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    @MockitoSpyBean AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie owner;
    Cookie teacher;
    String url;
    StudentFixtures.Browser anna;
    String aiEnabledBefore;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        aiEnabledBefore = jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'ai.enabled'", String.class);
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key IN ('ai.enabled', 'ai.writing_grade_enabled')");
        reset(gateway);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        fixtures.addMember(centerA, fixtures.createStaff("owner-a@example.com", "NONE"), "OWNER", "ACTIVE");
        fixtures.addMember(centerA, fixtures.createStaff("teacher-a@example.com", "NONE"), "TEACHER", "ACTIVE");
        owner = fixtures.login("owner-a@example.com");
        teacher = fixtures.login("teacher-a@example.com");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        url = submitExam("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Write about your city.\"}]}");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.writing_grade_enabled'");
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'ai.enabled'", aiEnabledBefore);
        jdbc.update("DELETE FROM rate_limits");
    }

    @Test
    void eachGradeSpendsTheRunsOfItsExamSystemAndGradingAgainSpendsAgain() throws Exception {
        give(centerA, 10);
        staff(get("/api/admin/ai/exam-writings/status"), teacher, null).andExpect(jsonPath("$.runsLeft").value(10)).andExpect(jsonPath("$.gradeRuns.ielts").value(3))
                .andExpect(jsonPath("$.gradeRuns.cambridge").value(2)).andExpect(jsonPath("$.gradeRuns.toeic").value(1));
        grade(IELTS).andExpect(status().isOk());
        assertThat(runs(centerA)).isEqualTo(7);
        grade(CAMBRIDGE).andExpect(status().isOk());
        assertThat(runs(centerA)).isEqualTo(5);
        grade(TOEIC).andExpect(status().isOk());
        assertThat(runs(centerA)).isEqualTo(4);
        grade(TOEIC).andExpect(status().isOk());
        assertThat(runs(centerA)).as("chấm lại vẫn trừ").isEqualTo(3);
        staff(get(url), teacher, null).andExpect(jsonPath("$.draft.rubric").value("TOEIC_SW"));
        assertThat(runs(centerA)).as("mở bản nháp không tốn lượt").isEqualTo(3);
    }

    @Test
    void withoutEnoughRunsNothingIsSpentTheAiIsNotCalledAndAnotherCentersRunsDoNotCount() throws Exception {
        give(centerB, 50);
        grade(TOEIC).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("WRITING_DRAFT_NO_RUNS")).andExpect(jsonPath("$.details.needed").value(1))
                .andExpect(jsonPath("$.details.left").value(0));
        give(centerA, 2);
        grade(IELTS).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.details.needed").value(3)).andExpect(jsonPath("$.details.left").value(2));
        verify(gateway, never()).gradeWriting(any(), any());
        assertThat(runs(centerA)).isEqualTo(2);
        assertThat(runs(centerB)).isEqualTo(50);
        assertThat(dailyUsed()).as("hết lượt không ăn trần ngày").isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_writing_drafts", Integer.class)).isZero();
    }

    @Test
    void aBlankEssayIsRefusedBeforeAnyRunIsSpent() throws Exception {
        give(centerA, 5);
        jdbc.update("UPDATE exam_attempts SET answers = replace(answers::text, 'My city is lovely and big.', '  ')::jsonb");
        grade(IELTS).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WRITING_DRAFT_INVALID"));
        verify(gateway, never()).gradeWriting(any(), any());
        assertThat(runs(centerA)).isEqualTo(5);
        assertThat(dailyUsed()).isZero();
    }

    @Test
    void theRunsComeBackWhenTheAiFailsOrTheDraftCannotBeSaved() throws Exception {
        give(centerA, 3);
        doThrow(new AiGatewayException("UNAVAILABLE", "hỏng")).when(gateway).gradeWriting(any(), any());
        grade(IELTS).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("WRITING_DRAFT_FAILED"));
        assertThat(runs(centerA)).isEqualTo(3);
        assertThat(dailyUsed()).isZero();

        reset(gateway);
        jdbc.execute("CREATE FUNCTION test_reject_draft() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'test'; END $$");
        jdbc.execute("CREATE TRIGGER test_reject_draft BEFORE INSERT ON ai_writing_drafts FOR EACH ROW EXECUTE FUNCTION test_reject_draft()");
        try {
            int failed;
            try {
                failed = grade(IELTS).andReturn().getResponse().getStatus();
            } catch (jakarta.servlet.ServletException e) {
                failed = 500;
            }
            assertThat(failed).isEqualTo(500);
        } finally {
            jdbc.execute("DROP TRIGGER test_reject_draft ON ai_writing_drafts");
            jdbc.execute("DROP FUNCTION test_reject_draft()");
        }
        verify(gateway, times(1)).gradeWriting(any(), any());
        assertThat(runs(centerA)).isEqualTo(3);
    }

    @Test
    void twoGradesAtOnceOnTheLastRunsOnlyOneGoesThrough() throws Exception {
        give(centerA, 3);
        clearInvocations(gateway);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> call = () -> grade(IELTS).andReturn().getResponse().getStatus();
            List<Integer> statuses = new ArrayList<>();
            for (var result : pool.invokeAll(List.of(call, call))) {
                statuses.add(result.get());
            }
            // Lần sau bị chặn: 409 khi đến lúc lần đầu đang chấm, 402 khi đến sau (đã hết lượt).
            assertThat(statuses).contains(200).containsAnyOf(402, 409);
        }
        verify(gateway, times(1)).gradeWriting(any(), any());
        assertThat(runs(centerA)).isZero();
    }

    /** Soạn, xuất bản đề một câu viết, cho em làm và nộp; trả đường dẫn bản nháp của bài đó. */
    private String submitExam(String content) throws Exception {
        String course = body(staff(post("/api/admin/courses"), owner, Map.of("title", "English A2")).andExpect(status().isCreated())).get("id").asText();
        String module = body(staff(post("/api/admin/courses/" + course + "/modules"), owner, Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText();
        String lesson = body(staff(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), owner, Map.of("title", "Test", "kind", "EXAM")).andExpect(status().isCreated()))
                .at("/modules/0/lessons/0/id").asText();
        staff(post("/api/admin/courses/" + course + "/lessons/" + lesson + "/activities"), owner, Map.of("type", "WRITING", "title", "Viết",
                "content", json.readTree(content))).andExpect(status().isCreated());
        UUID activity = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, UUID.fromString(lesson));
        staff(post("/api/admin/courses/" + course + "/publish"), owner, Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, UUID.fromString(course));
        String attempt = body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + lesson + "/exam/start").header("X-Forwarded-Host", host("a"))
                .header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies())).andExpect(status().isOk())).get("attemptId").asText();
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + activity).header("X-Forwarded-Host", host("a")).header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"text\":\"My city is lovely and big.\"}}")).andExpect(status().isNoContent());
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isOk());
        return "/api/admin/ai/exam-writings/" + attempt + "/" + activity + "/draft";
    }

    @Test
    void submittingAnExamGradesTheWritingThatHasATaskAndTheTeacherOnlyApproves() throws Exception {
        give(centerA, 10);
        String draft = submitExam("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Email your friend.\"}],\"aiGuide\":{\"rubric\":\"CAMBRIDGE_A2_KEY\",\"taskType\":\"EMAIL\"}}");
        for (int i = 0; i < 100 && drafts() == 0; i++) {
            Thread.sleep(100);
        }
        staff(get(draft), teacher, null).andExpect(jsonPath("$.draft.rubric").value("CAMBRIDGE_A2_KEY"));
        assertThat(runs(centerA)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM exam_writing_grades", Integer.class)).as("điểm chính thức vẫn chờ giáo viên").isZero();
    }

    private int drafts() {
        return jdbc.queryForObject("SELECT count(*) FROM ai_writing_drafts", Integer.class);
    }

    private ResultActions grade(Map<String, Object> task) throws Exception {
        return staff(post(url), teacher, task);
    }

    private void give(UUID center, int runs) {
        jdbc.update("INSERT INTO quota_ai_balances (center_id, writing_runs) VALUES (?, ?)", center, runs);
    }

    private int runs(UUID center) {
        return jdbc.queryForObject("SELECT writing_runs FROM quota_ai_balances WHERE center_id = ?", Integer.class, center);
    }

    private int dailyUsed() {
        return jdbc.queryForObject("SELECT COALESCE(sum(hits), 0) FROM rate_limits WHERE limit_key LIKE 'ai-writing-draft:%'", Integer.class);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, Object body) throws Exception {
        MockHttpServletRequestBuilder built = request.header("X-Forwarded-Host", host("a")).header("Origin", StaffFixtures.ORIGIN).cookie(by);
        return mvc.perform(body == null ? built : built.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
