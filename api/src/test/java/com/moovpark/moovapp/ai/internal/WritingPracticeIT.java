package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.CodeFixtures;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "AI chấm bài" ở bài viết luyện tập: công tắc riêng, phụ huynh, Kim cương (hoàn khi không chấm được), IELTS và TOEIC cần thêm công tắc, không chấm đề thi, không lộ cài đặt của giáo viên. */
@SpringBootTest
@AutoConfigureMockMvc
class WritingPracticeIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String EMAIL = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Write an email to Sam.\"}],\"aiGuide\":{\"rubric\":\"CAMBRIDGE_A2_KEY\",\"taskType\":\"EMAIL\",\"contentPoints\":[\"SECRET-POINT\"]}}";
    private static final String IELTS = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Discuss.\"}],\"aiGuide\":{\"rubric\":\"IELTS_ACADEMIC\",\"taskType\":\"IELTS_TASK_2\"}}";
    private static final String TOEIC = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Give your opinion.\"}],\"aiGuide\":{\"rubric\":\"TOEIC_SW\",\"taskType\":\"TOEIC_W_OPINION_ESSAY\"}}";
    private static final String CHART = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Describe the chart.\"}],\"aiGuide\":{\"rubric\":\"IELTS_ACADEMIC\",\"taskType\":\"IELTS_TASK_1\",\"visualFacts\":\"SECRET-FACTS\"}}";
    private static final String NO_GUIDE = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Free writing.\"}]}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    AiWallets wallets;
    @Autowired
    TransactionTemplate tx;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    Cookie ownerA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bea;
    UUID course;
    UUID module;
    UUID lesson;
    UUID email;
    UUID ielts;
    UUID noGuide;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        // Test này kiểm cách trừ Kim cương ngay: tắt lượt miễn phí (AiFreeTurnsIT kiểm lúc bật).
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.free_turns_enabled'");
        // Các test trừ Kim cương của file này tính mỗi bài 2 ở mọi hệ.
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key IN ('ai.cost_writing_toeic', 'ai.cost_writing_cambridge', 'ai.cost_writing_ielts')");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        UUID centerA = fixtures.createCenter("center-a");
        fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "KET")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Writing")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = UUID.fromString(body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Email", "kind", "STANDARD")).andExpect(status().isCreated())).at("/modules/0/lessons/0/id").asText());
        email = activity(lesson, EMAIL);
        ielts = activity(lesson, IELTS);
        noGuide = activity(lesson, NO_GUIDE);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, course);
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 20, 20_000L, UUID.randomUUID()));
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.free_turns_enabled'");
    }

    @Test
    void theSwitchStartsOffAndNothingIsCharged() throws Exception {
        state(anna, "a", email).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false)).andExpect(jsonPath("$.cost").value(2)).andExpect(jsonPath("$.result").doesNotExist());
        grade(anna, email, UUID.randomUUID(), "Hi Sam").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        // Công tắc chấm nháp của giáo viên không mở nút cho học sinh.
        set("ai.writing_grade_enabled", "true");
        state(anna, "a", email).andExpect(jsonPath("$.available").value(false));
        assertThat(balance()).isEqualTo(20);
        verify(gateway, never()).gradeWriting(any(), any());
    }

    @Test
    void theStudentGetsAGradeAtOncePaysOnceAndSeesItAgain() throws Exception {
        set("ai.writing_practice_enabled", "true");
        String before = state(anna, "a", email).andExpect(jsonPath("$.available").value(true)).andReturn().getResponse().getContentAsString();
        assertThat(before).doesNotContain("SECRET-");
        UUID request = UUID.randomUUID();
        String graded = grade(anna, email, request, "Hi Sam, see you soon.").andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("GRADED"))
                .andExpect(jsonPath("$.result.total").value(7.0)).andExpect(jsonPath("$.result.criteria[0].code").value("CONTENT")).andExpect(jsonPath("$.balance").value(18))
                .andReturn().getResponse().getContentAsString();
        assertThat(graded).doesNotContain("SECRET-").doesNotContain("confidence").doesNotContain("flags");
        grade(anna, email, request, "Hi Sam, see you soon.").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(18));
        verify(gateway, times(1)).gradeWriting(any(), any());
        state(anna, "a", email).andExpect(jsonPath("$.result.total").value(7.0));
        ArgumentCaptor<AiGateway.WritingInput> input = ArgumentCaptor.forClass(AiGateway.WritingInput.class);
        verify(gateway).gradeWriting(any(), input.capture());
        assertThat(input.getValue().rubric()).isEqualTo("CAMBRIDGE_A2_KEY");
        assertThat(input.getValue().contentPoints()).containsExactly("SECRET-POINT");
        assertThat(input.getValue().answerText()).isEqualTo("Hi Sam, see you soon.");
        assertThat(input.getValue().toString()).doesNotContain("student1@example.com").doesNotContain(anna.studentId().toString());
        Map<String, Object> row = jdbc.queryForMap("SELECT feature, summary, credits FROM ai_requests WHERE request_id = ?", request);
        assertThat(row.get("feature")).isEqualTo("WRITING_PRACTICE");
        assertThat((String) row.get("summary")).startsWith("Chấm bài viết:").doesNotContain("Hi Sam");
    }

    @Test
    void aPieceTheAiCannotRateIsRefunded() throws Exception {
        set("ai.writing_practice_enabled", "true");
        grade(anna, email, UUID.randomUUID(), "Hi Sam, see you soon.").andExpect(status().isOk());
        doReturn(new AiGateway.AiWritingGrade("NOT_RATEABLE", "TOO_SHORT", List.of(), null, null, null, "LOW", List.of(), List.of(), null, List.of(), List.of()))
                .when(gateway).gradeWriting(any(), any());
        grade(anna, email, UUID.randomUUID(), "Hi").andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("NOT_RATEABLE")).andExpect(jsonPath("$.balance").value(18));
        // Lượt đã hoàn không che mất điểm em đã trả tiền trước đó.
        state(anna, "a", email).andExpect(jsonPath("$.result.total").value(7.0));
    }

    @Test
    void onlyCambridgePracticeTasksOfAnEnrolledStudentAndWithParentConsent() throws Exception {
        set("ai.writing_practice_enabled", "true");
        for (UUID other : List.of(ielts, noGuide)) {
            state(anna, "a", other).andExpect(jsonPath("$.available").value(false));
            grade(anna, other, UUID.randomUUID(), "text").andExpect(status().isNotFound());
        }
        grade(anna, email, UUID.randomUUID(), "  ").andExpect(status().isBadRequest());
        state(bea, "a", email).andExpect(status().isNotFound());
        grade(bea, email, UUID.randomUUID(), "text").andExpect(status().isNotFound());
        assertThat(state(anna, "b", email).andReturn().getResponse().getStatus()).isGreaterThanOrEqualTo(400);
        jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, false) ON CONFLICT (student_id) DO UPDATE SET ai_enabled = false", anna.studentId());
        state(anna, "a", email).andExpect(jsonPath("$.available").value(false));
        grade(anna, email, UUID.randomUUID(), "text").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));
        assertThat(balance()).isEqualTo(20);
        verify(gateway, never()).gradeWriting(any(), any());
    }

    @Test
    void ieltsAndToeicStayClosedUntilTheirOwnSwitchIsOn() throws Exception {
        UUID toeic = publishedExtra(TOEIC);
        set("ai.writing_practice_enabled", "true");
        for (UUID closed : List.of(ielts, toeic)) {
            state(anna, "a", closed).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
            grade(anna, closed, UUID.randomUUID(), "text").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        }
        assertThat(balance()).isEqualTo(20);
        verify(gateway, never()).gradeWriting(any(), any());
    }

    @Test
    void withBothSwitchesOnIeltsAndToeicAreMarkedPaidAndRefunded() throws Exception {
        UUID toeic = publishedExtra(TOEIC);
        set("ai.writing_practice_enabled", "true");
        set("ai.writing_practice_ielts_toeic_enabled", "true");
        doReturn(new AiGateway.AiWritingGrade("GRADED", null, List.of(new AiGateway.WritingCriterion("TASK_RESPONSE", 6, 9, "Ok.", List.of())), 6.25, 9.0, null, "HIGH", List.of(), List.of(), null, List.of(), List.of()))
                .when(gateway).gradeWriting(any(), any());
        state(anna, "a", ielts).andExpect(jsonPath("$.available").value(true));
        grade(anna, ielts, UUID.randomUUID(), "My essay.").andExpect(status().isOk()).andExpect(jsonPath("$.result.total").value(6.25)).andExpect(jsonPath("$.result.rubric").value("IELTS_ACADEMIC"))
                .andExpect(jsonPath("$.result.cefr").doesNotExist()).andExpect(jsonPath("$.balance").value(18));
        ArgumentCaptor<AiGateway.WritingInput> input = ArgumentCaptor.forClass(AiGateway.WritingInput.class);
        verify(gateway).gradeWriting(any(), input.capture());
        assertThat(input.getValue().rubric()).isEqualTo("IELTS_ACADEMIC");
        assertThat(input.getValue().taskType()).isEqualTo("IELTS_TASK_2");
        assertThat(input.getValue().promptText()).isEqualTo("Discuss.");
        assertThat(input.getValue().visualFacts()).isNull();

        state(anna, "a", toeic).andExpect(jsonPath("$.available").value(true));
        grade(anna, toeic, UUID.randomUUID(), "I agree.").andExpect(status().isOk()).andExpect(jsonPath("$.result.rubric").value("TOEIC_SW")).andExpect(jsonPath("$.balance").value(16));

        doReturn(new AiGateway.AiWritingGrade("NOT_RATEABLE", "NO_CONTENT", List.of(), null, null, null, "HIGH", List.of(), List.of(), null, List.of(), List.of()))
                .when(gateway).gradeWriting(any(), any());
        grade(anna, ielts, UUID.randomUUID(), "Hi").andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("NOT_RATEABLE")).andExpect(jsonPath("$.balance").value(16));

        // Tắt lại: hết nút, không chấm thêm, kết quả đã trả Kim cương vẫn xem được.
        set("ai.writing_practice_ielts_toeic_enabled", "false");
        state(anna, "a", ielts).andExpect(jsonPath("$.available").value(false)).andExpect(jsonPath("$.result.total").value(6.25)).andExpect(jsonPath("$.result.rubric").value("IELTS_ACADEMIC"));
        grade(anna, ielts, UUID.randomUUID(), "My essay.").andExpect(status().isNotFound());
        assertThat(balance()).isEqualTo(16);
    }

    @Test
    void academicTask1NeedsTheTeacherToDescribeThePicture() throws Exception {
        // Studio không cho lưu đề có hình mà thiếu mô tả; gỡ thẳng trong DB để thử chốt chặn ở lúc chấm (dữ liệu cũ).
        UUID blind = activity(lesson, CHART);
        jdbc.update("UPDATE activities SET content = content #- '{aiGuide,visualFacts}' WHERE id = ?", blind);
        UUID described = publishedExtra(CHART);
        set("ai.writing_practice_enabled", "true");
        set("ai.writing_practice_ielts_toeic_enabled", "true");
        state(anna, "a", blind).andExpect(jsonPath("$.available").value(false));
        grade(anna, blind, UUID.randomUUID(), "The chart shows.").andExpect(status().isNotFound());
        verify(gateway, never()).gradeWriting(any(), any());
        String graded = grade(anna, described, UUID.randomUUID(), "The chart shows.").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(graded).doesNotContain("SECRET-");
        ArgumentCaptor<AiGateway.WritingInput> input = ArgumentCaptor.forClass(AiGateway.WritingInput.class);
        verify(gateway).gradeWriting(any(), input.capture());
        assertThat(input.getValue().visualFacts()).isEqualTo("SECRET-FACTS");
    }

    @Test
    void theCommonSwitchClosesEveryExamSystem() throws Exception {
        UUID toeic = publishedExtra(TOEIC);
        set("ai.writing_practice_ielts_toeic_enabled", "true");
        for (UUID closed : List.of(email, ielts, toeic)) {
            state(anna, "a", closed).andExpect(jsonPath("$.available").value(false));
            grade(anna, closed, UUID.randomUUID(), "text").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        }
        assertThat(balance()).isEqualTo(20);
        verify(gateway, never()).gradeWriting(any(), any());
    }

    @Test
    void aWritingTaskOfAnExamIsNeverMarkedHere() throws Exception {
        UUID exam = UUID.fromString(body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Mock", "kind", "EXAM")).andExpect(status().isCreated())).at("/modules/0/lessons/1/id").asText());
        Map<String, Object> request = new HashMap<>();
        request.put("type", "WRITING");
        request.put("title", "Task 2");
        request.put("section", "Writing");
        request.put("content", json.readTree(IELTS));
        staff(post(base("/lessons/" + exam + "/activities")), request).andExpect(status().isCreated());
        UUID task = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, exam);
        mvc.perform(put(base("/lessons/" + exam + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sections\":[{\"name\":\"Writing\",\"minutes\":60}],\"scoreScale\":\"IELTS_BAND\",\"scoreTable\":{}}"))
                .andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        set("ai.writing_practice_enabled", "true");
        set("ai.writing_practice_ielts_toeic_enabled", "true");
        state(anna, "a", task).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
        grade(anna, task, UUID.randomUUID(), "text").andExpect(status().isNotFound());
        verify(gateway, never()).gradeWriting(any(), any());
    }

    @Test
    void writingInALessonIsHandedInWithoutAScoreOrTheTeacherSettings() throws Exception {
        String lessons = mvc.perform(get("/api/student/courses/" + course + "/activities/" + email + "/writing-grade").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andReturn().getResponse().getContentAsString();
        assertThat(lessons).doesNotContain("SECRET-");
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + email + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{\"text\":\"Hi Sam.\"}}"))
                .andExpect(status().isOk());
    }

    @Test
    void onePaidCodeGivesOneFreePieceThenEachExamSystemHasItsOwnPrice() throws Exception {
        UUID toeic = publishedExtra(TOEIC);
        resetSettings();
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.free_turns_enabled'");
        set("ai.writing_practice_enabled", "true");
        set("ai.writing_practice_ielts_toeic_enabled", "true");
        doReturn(new AiGateway.AiWritingGrade("GRADED", null, List.of(), 6.0, 9.0, null, "HIGH", List.of(), List.of(), null, List.of(), List.of()))
                .when(gateway).gradeWriting(any(), any());
        CodeFixtures.activated(jdbc, anna.studentId(), jdbc.queryForObject("SELECT center_id FROM courses WHERE id = ?", UUID.class, course), course, 250);
        state(anna, "a", email).andExpect(jsonPath("$.freeLeft").value(1)).andExpect(jsonPath("$.cost").value(10));
        state(anna, "a", ielts).andExpect(jsonPath("$.cost").value(16));
        state(anna, "a", toeic).andExpect(jsonPath("$.cost").value(6));
        grade(anna, email, UUID.randomUUID(), "Hi Sam").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(20)).andExpect(jsonPath("$.freeLeft").value(0));
        for (var expected : Map.of(toeic, 6, email, 10, ielts, 16).entrySet()) {
            grade(anna, expected.getKey(), UUID.randomUUID(), "text").andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("AI_NEEDS_PAYMENT"))
                    .andExpect(jsonPath("$.details.reason").value("WRITING")).andExpect(jsonPath("$.details.cost").value(expected.getValue()));
        }
        assertThat(balance()).isEqualTo(20);
    }

    private ResultActions state(StudentFixtures.Browser by, String center, UUID activityId) throws Exception {
        return mvc.perform(get("/api/student/courses/" + course + "/activities/" + activityId + "/writing-grade").header("X-Forwarded-Host", host(center)).cookie(by.cookies()));
    }

    private ResultActions grade(StudentFixtures.Browser by, UUID activityId, UUID requestId, String text) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/writing-grade").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("requestId", requestId.toString()).put("text", text).put("language", "vi").toString()));
    }

    private long balance() {
        return wallets.balance(anna.studentId());
    }

    private void set(String key, String value) {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key);
    }

    private void resetSettings() {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("ai.enabled", "true");
        defaults.put("ai.writing_practice_enabled", "false");
        defaults.put("ai.writing_practice_ielts_toeic_enabled", "false");
        defaults.put("ai.writing_grade_enabled", "false");
        defaults.put("ai.cost_writing_toeic", "6");
        defaults.put("ai.cost_writing_cambridge", "10");
        defaults.put("ai.cost_writing_ielts", "16");
        defaults.put("ai.free_writing_per_code", "1");
        defaults.put("ai.cooldown_seconds", "0");
        defaults.put("ai.daily_cap", "50");
        defaults.put("ai.ip_max_per_minute", "120");
        defaults.forEach((key, value) -> set(key, value));
        jdbc.update("DELETE FROM rate_limits");
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private UUID activity(UUID lessonId, String contentJson) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", "WRITING");
        request.put("title", "Bài viết");
        request.put("content", json.readTree(contentJson));
        staff(post(base("/lessons/" + lessonId + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    /** Thêm một bài viết vào bài học đã có rồi xuất bản lại. */
    private UUID publishedExtra(String contentJson) throws Exception {
        UUID activityId = activity(lesson, contentJson);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        return activityId;
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
