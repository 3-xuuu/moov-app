package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.testsupport.QueryCounter;
import com.moovpark.moovapp.shared.error.ApiException;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cổng AI cho học sinh (plan GĐ2 B18): gợi ý Auto-Hint, chấm phát âm, trình tự 8 bước, chống lạm dụng, hoàn credit khi AI lỗi, nhật ký AI, điểm luyện nói vào nộp bài và đề
 * thi. Cổng AI là {@code FakeAiGateway} (test đặt {@code moovapp.ai.mode=fake}), bọc spy để ép lỗi hay đáp án rò rỉ.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề bài\"}";
    private static final String FILL = "{\"text\":\"I {{1}} to school.\",\"blanks\":[{\"answers\":[\"go-secret\"]}],\"explanation\":\"EXPL-secret\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";
    private static final String SPEAKING = "{\"prompt\":[" + TEXT + "],\"sentences\":[{\"id\":\"s1\",\"text\":\"I like cats\"},{\"id\":\"s2\",\"text\":\"She goes to school\"}]}";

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
    @Autowired
    AiMaintenance maintenance;
    @Autowired
    AiPipeline pipeline;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID lesson;
    UUID fill;
    UUID mcq;
    UUID plain;
    UUID speaking;
    UUID examLesson;
    UUID examSpeaking;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Movers")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = lesson(module, "Animals", "STANDARD");
        fill = activity(lesson, "FILL_BLANK", FILL, true);
        mcq = activity(lesson, "MCQ", MCQ, true);
        plain = activity(lesson, "MCQ", MCQ, false);
        speaking = activity(lesson, "SPEAKING", SPEAKING, false);
        examLesson = lesson(module, "Mock test", "EXAM");
        examSpeaking = activity(examLesson, "SPEAKING", SPEAKING, false);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);
        fund(50);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Trạng thái ────────────────────────────────────────────────────────────

    @Test
    void statusHidesAiUntilTheSwitchIsOnAndReflectsTheParentSetting() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        aiStatus(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.balance").value(50));
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        aiStatus(anna, "a").andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.parentAllowed").value(true)).andExpect(jsonPath("$.hintCost").value(1))
                .andExpect(jsonPath("$.pronunciationCost").value(2)).andExpect(jsonPath("$.hintMaxSteps").value(3)).andExpect(jsonPath("$.cooldownSeconds").isNumber());
        parentAi(false);
        aiStatus(anna, "a").andExpect(jsonPath("$.parentAllowed").value(false));
    }

    @Test
    void eachFeatureHasItsOwnSwitchOnTopOfTheMasterSwitch() throws Exception {
        byte[] audio = wavWithScore(85, 100);
        attempt(fill, "{\"answers\":[\"went\"]}");

        // Gợi ý tắt: nút gợi ý ẩn, lượt xin bị chặn và ghi nhật ký BLOCKED, 0 credit; chấm phát âm vẫn chạy.
        setSwitch("ai.hint_enabled", false);
        aiStatus(anna, "a").andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.hintEnabled").value(false)).andExpect(jsonPath("$.pronunciationEnabled").value(true));
        UUID hintOff = UUID.randomUUID();
        hint(anna, "a", fill, hintOff, 1).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        assertThat(jdbc.queryForMap("SELECT status, block_reason FROM ai_requests WHERE request_id = ?", hintOff)).containsEntry("status", "BLOCKED").containsEntry("block_reason", "AI_OFF");
        aiStatus(anna, "a").andExpect(jsonPath("$.balance").value(50));
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", audio, null).andExpect(status().isOk());

        // Chấm phát âm tắt, gợi ý bật: ngược lại.
        setSwitch("ai.hint_enabled", true);
        setSwitch("ai.pronunciation_enabled", false);
        aiStatus(anna, "a").andExpect(jsonPath("$.hintEnabled").value(true)).andExpect(jsonPath("$.pronunciationEnabled").value(false));
        UUID pronunciationOff = UUID.randomUUID();
        pronounce(anna, "a", pronunciationOff, speaking, "s1", audio, null).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        assertThat(jdbc.queryForMap("SELECT status, block_reason FROM ai_requests WHERE request_id = ?", pronunciationOff)).containsEntry("status", "BLOCKED").containsEntry("block_reason", "AI_OFF");
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isOk());
        // Một lượt phát âm (2) và một gợi ý (1) đã trừ; hai lượt bị chặn không trừ gì.
        aiStatus(anna, "a").andExpect(jsonPath("$.balance").value(47));

        // Công tắc tổng tắt thì cả hai cùng tắt dù công tắc riêng đang bật.
        setSwitch("ai.pronunciation_enabled", true);
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        aiStatus(anna, "a").andExpect(jsonPath("$.hintEnabled").value(false)).andExpect(jsonPath("$.pronunciationEnabled").value(false));
    }

    // ── Gợi ý ─────────────────────────────────────────────────────────────────

    @Test
    void hintsNeedAWrongAttemptAndGoStepByStepEachStepCostingCredits() throws Exception {
        jdbc.update("UPDATE enrollments SET ai_buddy_included = true, ai_buddy_daily_cap = 30 WHERE student_id = ?", anna.studentId());
        UUID request = UUID.randomUUID();

        attempt(fill, "{\"answers\":[\"went\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(false));
        String first = hint(anna, "a", fill, request, 1).andExpect(status().isOk()).andExpect(jsonPath("$.step").value(1)).andExpect(jsonPath("$.stepsLeft").value(2))
                .andExpect(jsonPath("$.balance").value(49)).andReturn().getResponse().getContentAsString();
        assertThat(first).doesNotContain("go-secret");

        // Cả bài (có đáp án) và câu trả lời sai của em đi tới AI ở server; không có dữ liệu cá nhân.
        org.mockito.ArgumentCaptor<AiGateway.HintInput> sent = org.mockito.ArgumentCaptor.forClass(AiGateway.HintInput.class);
        verify(gateway).hint(any(), sent.capture());
        assertThat(sent.getValue().activityType()).isEqualTo("FILL_BLANK");
        assertThat(sent.getValue().content().path("blanks").get(0).path("answers").get(0).asText()).isEqualTo("go-secret");
        assertThat(sent.getValue().studentAnswer().path("answers").get(0).asText()).isEqualTo("went");
        assertThat(sent.getValue().step()).isEqualTo(1);
        // Gợi ý viết theo ngôn ngữ của khoá (F1, 21/12), không cố định "vi".
        assertThat(sent.getValue().language()).isEqualTo(jdbc.queryForObject("SELECT teaching_language FROM courses WHERE id = ?", String.class, course));

        // Gửi lại cùng mã: đúng kết quả cũ, không gọi AI, không trừ credit lần hai.
        hint(anna, "a", fill, request, 1).andExpect(status().isOk()).andExpect(jsonPath("$.hint").value(json.readTree(first).get("hint").asText())).andExpect(jsonPath("$.balance").value(49));
        verify(gateway, times(1)).hint(any(), any());
        assertThat(count("ai_credit_ledger WHERE entry_type = 'USE'")).isEqualTo(1);

        // Bước phải kế tiếp; sau đó đến trần số bước.
        hint(anna, "a", fill, UUID.randomUUID(), 3).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HINT_STEP_INVALID"));
        hint(anna, "a", fill, UUID.randomUUID(), 2).andExpect(status().isOk()).andExpect(jsonPath("$.stepsLeft").value(1));
        hint(anna, "a", fill, UUID.randomUUID(), 3).andExpect(status().isOk()).andExpect(jsonPath("$.stepsLeft").value(0)).andExpect(jsonPath("$.balance").value(47));
        hint(anna, "a", fill, UUID.randomUUID(), 4).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HINT_LIMIT"));
        // Làm lại bài thì app đọc lại các gợi ý đã nhận (không gọi AI, không trừ credit).
        mvc.perform(get("/api/student/courses/" + course + "/activities/" + fill + "/hints").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hints.length()").value(3)).andExpect(jsonPath("$.stepsLeft").value(0));
        verify(gateway, times(3)).hint(any(), any());
        mvc.perform(get("/api/student/courses/" + UUID.randomUUID() + "/activities/" + fill + "/hints").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isNotFound());
        // Gợi ý trước của bài đi cùng các bước sau.
        org.mockito.ArgumentCaptor<AiGateway.HintInput> third = org.mockito.ArgumentCaptor.forClass(AiGateway.HintInput.class);
        verify(gateway, times(3)).hint(any(), third.capture());
        assertThat(third.getAllValues().get(2).previousHints()).hasSize(2);

        // Nhật ký: tên bài, không có câu trả lời hay đáp án.
        assertThat(jdbc.queryForList("SELECT summary FROM ai_requests WHERE status = 'DONE'", String.class)).containsOnly("Gợi ý: Bài tập");
        assertThat(jdbc.queryForObject("SELECT string_agg(summary || coalesce(result::text, ''), ' ') FROM ai_requests", String.class)).doesNotContain("went").doesNotContain("go-secret");
    }

    @Test
    void multipleChoiceHintCanBeAskedBeforeAnyAttempt() throws Exception {
        hint(anna, "a", mcq, UUID.randomUUID(), 1).andExpect(status().isOk()).andExpect(jsonPath("$.step").value(1));
    }

    @Test
    void anOrderingHintCanBeAskedBeforeAnyAttemptToo() throws Exception {
        UUID order = activity(lesson, "ORDER", "{\"items\":[{\"id\":\"a\",\"text\":\"Mở vòi\"},{\"id\":\"b\",\"text\":\"Xoa xà phòng\"},{\"id\":\"c\",\"text\":\"Lau khô\"}]}", true);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        hint(anna, "a", order, UUID.randomUUID(), 1).andExpect(status().isOk()).andExpect(jsonPath("$.step").value(1));
    }

    @Test
    void hintsAreRefusedForCorrectAnswersAndForActivitiesWithoutAutoHint() throws Exception {
        attempt(mcq, "{\"optionIds\":[\"a\"]}").andExpect(jsonPath("$.correct").value(true));
        hint(anna, "a", mcq, UUID.randomUUID(), 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HINT_NEEDS_WRONG_ATTEMPT"));
        attempt(plain, "{\"optionIds\":[\"b\"]}").andExpect(jsonPath("$.correct").value(false));
        hint(anna, "a", plain, UUID.randomUUID(), 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HINT_NOT_AVAILABLE"));
        hint(anna, "a", UUID.randomUUID(), UUID.randomUUID(), 1).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        // Sai rồi nộp đúng: gợi ý chỉ khi lần nộp GẦN NHẤT sai.
        attempt(fill, "{\"answers\":[\"went\"]}");
        attempt(fill, "{\"answers\":[\"go-secret\"]}").andExpect(jsonPath("$.correct").value(true));
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HINT_NEEDS_WRONG_ATTEMPT"));
        assertThat(count("ai_requests")).isZero();
        assertThat(count("ai_credit_ledger WHERE entry_type = 'USE'")).isZero();
    }

    @Test
    void aHintThatContainsTheAnswerIsBlockedAndTheCreditIsRefunded() throws Exception {
        attempt(fill, "{\"answers\":[\"went\"]}");
        doReturn("Đáp án là GO-SECRET đó em!").when(gateway).hint(any(), any());
        UUID request = UUID.randomUUID();
        hint(anna, "a", fill, request, 1).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("AI_FAILED"));
        assertThat(balance()).isEqualTo(50);
        Map<String, Object> row = jdbc.queryForMap("SELECT status, credits, refunded, error_code FROM ai_requests WHERE request_id = ?", request);
        assertThat(row).containsEntry("status", "FAILED").containsEntry("credits", 1).containsEntry("refunded", true).containsEntry("error_code", "HINT_LEAK");
        // Khoá sổ theo id dòng ai_requests (V114), không theo requestId của client.
        UUID requestRow = jdbc.queryForObject("SELECT id FROM ai_requests WHERE request_id = ?", UUID.class, request);
        assertThat(jdbc.queryForList("SELECT entry_type || ':' || idempotency_key FROM ai_credit_ledger ORDER BY id", String.class))
                .contains("USE:ai-use:" + requestRow, "REFUND:ai-refund:" + requestRow);
        // Gửi lại cùng mã vẫn lỗi như cũ (không chạy lại).
        hint(anna, "a", fill, request, 1).andExpect(status().isBadGateway());
        verify(gateway, times(1)).hint(any(), any());
        // Một gợi ý sạch thì qua.
        doReturn("Em nhớ chia động từ theo chủ ngữ nhé.").when(gateway).hint(any(), any());
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isOk());
    }

    @Test
    void aRequestThatCannotBeMarkedDoneBecauseTheSweeperGotThereFirstStillGivesBackTheQuota() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'ai.cooldown_seconds'");
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.daily_cap'");
        attempt(fill, "{\"answers\":[\"went\"]}");
        // Job dọn đánh dấu lượt FAILED (và hoàn credit) trong lúc AI còn đang trả lời: bước ghi DONE thấy lượt không còn PENDING.
        doAnswer(invocation -> {
            jdbc.update("UPDATE ai_requests SET status = 'FAILED', error_code = 'TIMEOUT', refunded = true, finished_at = now() WHERE status = 'PENDING'");
            return "Thử đọc kỹ chủ ngữ của câu.";
        }).when(gateway).hint(any(), any());
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AI_REQUEST_EXPIRED"));

        // Em thử lại như lời nhắn: chờ 30 giây và trần 1 lượt mỗi ngày đã được trả lại, nên không vướng AI_COOLDOWN hay AI_DAILY_CAP.
        doReturn("Thử đọc kỹ chủ ngữ của câu.").when(gateway).hint(any(), any());
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isOk());
    }

    // ── Ví và hạn mức dùng chung mọi trung tâm (V114) ────────────────────────

    /** Một lượt gọi thẳng cổng của pipeline ở trung tâm tuỳ ý (em có thể đang dùng app của trung tâm khác); AI luôn trả lời xong. */
    private void runAt(UUID center, UUID request) {
        pipeline.run(new AiPipeline.Ask(anna.studentId(), center, request, "HINT", fill, "x", 1, "10.0.0.1"), new AiPipeline.Job<Void>() {
            @Override
            public Void prepare() {
                return null;
            }

            @Override
            public com.fasterxml.jackson.databind.JsonNode call(Void prepared) {
                return json.createObjectNode().put("hint", "ok");
            }
        });
    }

    @Test
    void theCooldownAndTheDailyCapAreSharedByEveryCenterSoSwitchingCenterDoesNotDoubleThem() {
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'ai.cooldown_seconds'");
        runAt(centerA, UUID.randomUUID());
        assertThatThrownBy(() -> runAt(centerB, UUID.randomUUID())).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("AI_COOLDOWN"));

        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.cooldown_seconds'");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.daily_cap'");
        // Lượt thứ hai ở trung tâm B là lượt cuối của trần chung (lượt đầu ở A đã tính); lượt thứ ba ở A bị chặn.
        runAt(centerB, UUID.randomUUID());
        assertThatThrownBy(() -> runAt(centerA, UUID.randomUUID())).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("AI_DAILY_CAP"));
    }

    @Test
    void oneWalletPaysForAiAtAnyCenterAndTheSameRequestIdAtTwoCentersIsNotAnError() {
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.cooldown_seconds'");
        UUID same = UUID.randomUUID();
        runAt(centerA, same);
        runAt(centerB, same);
        assertThat(balance()).isEqualTo(48);
        assertThat(jdbc.queryForList("SELECT center_id FROM ai_credit_ledger WHERE entry_type = 'USE' ORDER BY id", UUID.class)).containsExactly(centerA, centerB);
        assertThat(count("ai_credit_ledger WHERE entry_type = 'USE' AND idempotency_key LIKE 'ai-use:%'")).isEqualTo(2);
    }

    @Test
    void anAiFailureRefundsTheCreditAndGivesBackTheCooldownAndDailyQuota() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'ai.cooldown_seconds'");
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.daily_cap'");
        attempt(fill, "{\"answers\":[\"went\"]}");
        doThrow(new AiGatewayException("UPSTREAM_ERROR", "hỏng")).when(gateway).hint(any(), any());
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isBadGateway());
        assertThat(balance()).isEqualTo(50);
        // Lượt lỗi không ăn hạn mức: cả chờ 30 giây lẫn trần 1 lượt mỗi ngày đều còn nguyên.
        doReturn("Thử đọc kỹ chủ ngữ của câu.").when(gateway).hint(any(), any());
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isOk());
        assertThat(balance()).isEqualTo(49);
    }

    // ── Giáo viên bật gợi ý, em thấy cờ ───────────────────────────────────────

    @Test
    void theLessonShowsHintAvailableOnlyWhereTheTeacherTurnedAutoHintOn() throws Exception {
        String lessonJson = mvc.perform(get("/api/student/courses/" + course + "/lessons/" + lesson).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].type").value("FILL_BLANK")).andExpect(jsonPath("$.activities[0].hintAvailable").value(true))
                .andExpect(jsonPath("$.activities[1].hintAvailable").value(true))
                .andExpect(jsonPath("$.activities[2].hintAvailable").value(false))
                .andExpect(jsonPath("$.activities[3].type").value("SPEAKING")).andExpect(jsonPath("$.activities[3].hintAvailable").value(false))
                .andExpect(jsonPath("$.activities[3].content.sentences.length()").value(2)).andExpect(jsonPath("$.activities[3].content.sentences[0].text").value("I like cats"))
                .andReturn().getResponse().getContentAsString();
        // Không lộ đáp án qua việc phát bài: đáp án và lời giải của bài điền chỉ có sau khi nộp.
        assertThat(lessonJson).doesNotContain("go-secret").doesNotContain("EXPL-secret").doesNotContain("\"correct\"");
    }

    /** H1: bài dự án gợi ý theo tiêu chí còn thiếu; AI chỉ nhận đề, rubric và tóm tắt khối (loại thành phần, sự kiện, số khối), không nhận dự án hay chữ em gõ. */
    @Test
    void projectHintsSendOnlyThePromptTheRubricAndABlockSummary() throws Exception {
        String design = "{\"components\":[{\"id\":\"NutCuaNa\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Na 0912345678\"}}]}";
        String app = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app **có nút**.\"}],\"design\":" + design + ",\"blocks\":[],"
                + "\"rubric\":{\"requiredComponents\":[\"Button\",\"Label\"],\"requiredEvents\":[\"Button.Click\"],\"minBlocks\":2},\"imageMediaIds\":[],\"audioMediaIds\":[],"
                + "\"explanation\":\"EXPL-APP-secret\"}";
        UUID project = activity(lesson, "APP_BUILDER", app, true);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        String lessonUrl = "/api/student/courses/" + course + "/lessons/" + lesson;

        // Công tắc riêng tắt (mặc định, ai-service chưa có prompt cho dự án): khung gợi ý ẩn và lượt xin bị từ chối, không trừ gì.
        mvc.perform(get(lessonUrl).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(jsonPath("$.activities[4].type").value("APP_BUILDER")).andExpect(jsonPath("$.activities[4].hintAvailable").value(false));
        attempt(project, "{\"design\":" + design + ",\"blocks\":[]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(false));
        hint(anna, "a", project, UUID.randomUUID(), 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HINT_NOT_AVAILABLE"));

        setSwitch("ai.project_hint_enabled", true);
        mvc.perform(get(lessonUrl).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(jsonPath("$.activities[4].hintAvailable").value(true));
        hint(anna, "a", project, UUID.randomUUID(), 1).andExpect(status().isOk()).andExpect(jsonPath("$.step").value(1)).andExpect(jsonPath("$.balance").value(49));

        org.mockito.ArgumentCaptor<AiGateway.HintInput> sent = org.mockito.ArgumentCaptor.forClass(AiGateway.HintInput.class);
        verify(gateway).hint(any(), sent.capture());
        AiGateway.HintInput input = sent.getValue();
        assertThat(input.activityType()).isEqualTo("APP_BUILDER");
        assertThat(input.content().path("prompt").asText()).isEqualTo("Làm app có nút.");
        assertThat(input.content().path("rubric").path("requiredEvents").get(0).asText()).isEqualTo("Button.Click");
        assertThat(input.studentAnswer().path("componentTypes").toString()).isEqualTo("[\"Button\"]");
        assertThat(input.studentAnswer().path("blocks").asInt()).isZero();
        assertThat(input.studentAnswer().path("checks").toString()).contains("{\"kind\":\"component\",\"name\":\"Label\",\"ok\":false}");
        // Không có dự án mẫu, lời giải thích, tên thành phần hay chữ em gõ.
        String all = input.content().toString() + input.studentAnswer();
        assertThat(all).doesNotContain("EXPL-APP-secret").doesNotContain("0912345678").doesNotContain("NutCuaNa").doesNotContain("design");
    }

    @Test
    void oneButtonTurnsAutoHintOnOrOffForEveryAnswerableActivityOfTheCourseOrOfOneLesson() throws Exception {
        UUID module = jdbc.queryForObject("SELECT module_id FROM lessons WHERE id = ?", UUID.class, lesson);
        UUID second = lesson(module, "Bài hai", "STANDARD");
        UUID mcq2 = activity(second, "MCQ", MCQ, false);
        UUID reading = activity(second, "CONTENT", "{\"blocks\":[" + TEXT + "]}", false);
        UUID inExam = activity(examLesson, "MCQ", MCQ, false);

        staff(put(base("/hints")), Map.of("enabled", true)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, plain)).isTrue();
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, mcq2)).isTrue();
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, reading)).as("loại bài không có gợi ý giữ nguyên").isFalse();
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, inExam)).as("đề thi không có gợi ý").isFalse();

        // Chỉ một bài học.
        staff(put(base("/hints")), Map.of("enabled", false, "lessonId", second.toString())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, mcq2)).isFalse();
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, plain)).as("bài học khác giữ nguyên").isTrue();

        // Không đổi gì thì không đánh dấu khoá có thay đổi chưa xuất bản.
        jdbc.update("UPDATE courses SET updated_at = now() - interval '1 day'");
        java.sql.Timestamp before = jdbc.queryForObject("SELECT updated_at FROM courses LIMIT 1", java.sql.Timestamp.class);
        staff(put(base("/hints")), Map.of("enabled", false, "lessonId", second.toString())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT updated_at FROM courses LIMIT 1", java.sql.Timestamp.class)).isEqualTo(before);

        // Thiếu cờ, hay bài học của khoá khác.
        staff(put(base("/hints")), Map.of()).andExpect(status().isBadRequest());
        staff(put(base("/hints")), Map.of("enabled", true, "lessonId", UUID.randomUUID().toString())).andExpect(status().isNotFound());
    }

    @Test
    void autoHintCanOnlyBeTurnedOnForAnswerableTypesOutsideExams() throws Exception {
        Map<String, Object> content = new HashMap<>();
        content.put("type", "CONTENT");
        content.put("title", "Đọc");
        content.put("content", json.readTree("{\"blocks\":[" + TEXT + "]}"));
        content.put("hintEnabled", true);
        staff(post(base("/lessons/" + lesson + "/activities")), content).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        Map<String, Object> speak = new HashMap<>(content);
        speak.put("type", "SPEAKING");
        speak.put("content", json.readTree(SPEAKING));
        staff(post(base("/lessons/" + lesson + "/activities")), speak).andExpect(status().isBadRequest());
        Map<String, Object> exam = new HashMap<>(content);
        exam.put("type", "MCQ");
        exam.put("content", json.readTree(MCQ));
        staff(post(base("/lessons/" + examLesson + "/activities")), exam).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        // Sửa: bật rồi tắt; vắng cờ thì giữ nguyên.
        Map<String, Object> update = new HashMap<>();
        update.put("type", "MCQ");
        update.put("title", "Bài tập");
        update.put("content", json.readTree(MCQ));
        staff(put(base("/activities/" + plain)), update).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, plain)).isFalse();
        update.put("hintEnabled", true);
        staff(put(base("/activities/" + plain)), update).andExpect(status().isOk()).andExpect(jsonPath("$.modules[0].lessons[0].activities[2].hintEnabled").value(true));
        update.remove("hintEnabled");
        staff(put(base("/activities/" + plain)), update).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, plain)).isTrue();
        update.put("hintEnabled", false);
        staff(put(base("/activities/" + plain)), update).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT hint_enabled FROM activities WHERE id = ?", Boolean.class, plain)).isFalse();
        // Sửa sang loại không có gợi ý khi cờ đang bật cũng bị từ chối.
        update.put("hintEnabled", true);
        staff(put(base("/activities/" + plain)), update).andExpect(status().isOk());
        Map<String, Object> toContent = new HashMap<>(content);
        toContent.remove("hintEnabled");
        staff(put(base("/activities/" + plain)), toContent).andExpect(status().isBadRequest());
    }

    // ── Chặn (bước 1 đến 6) ───────────────────────────────────────────────────

    @Test
    void blockedAttemptsAreLoggedWithZeroCreditAndDoNotCostAnyQuota() throws Exception {
        attempt(fill, "{\"answers\":[\"went\"]}");

        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        UUID off = UUID.randomUUID();
        hint(anna, "a", fill, off, 1).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");

        parentAi(false);
        UUID parent = UUID.randomUUID();
        hint(anna, "a", fill, parent, 1).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));
        parentAi(true);

        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'ai.cooldown_seconds'");
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isOk());
        UUID cooldown = UUID.randomUUID();
        hint(anna, "a", fill, cooldown, 2).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_COOLDOWN"));
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.cooldown_seconds'");

        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.daily_cap'");
        UUID cap = UUID.randomUUID();
        hint(anna, "a", fill, cap, 2).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_DAILY_CAP"));

        // Mỗi lượt bị chặn có đúng một dòng nhật ký, 0 credit; chỉ lượt thành công trừ credit.
        assertThat(jdbc.queryForList("SELECT block_reason FROM ai_requests WHERE status = 'BLOCKED' ORDER BY created_at", String.class))
                .containsExactly("AI_OFF", "PARENT_OFF", "COOLDOWN", "DAILY_CAP");
        assertThat(count("ai_requests WHERE status = 'BLOCKED' AND credits = 0")).isEqualTo(4);
        assertThat(balance()).isEqualTo(49);
        assertThat(count("ai_credit_ledger WHERE entry_type = 'USE'")).isEqualTo(1);
        // Gửi lại lượt bị chặn: trả đúng lỗi lúc đó, không chạy lại.
        hint(anna, "a", fill, off, 1).andExpect(status().isServiceUnavailable());
        hint(anna, "a", fill, parent, 1).andExpect(status().isForbidden());
    }

    @Test
    void anAttemptWithoutEnoughCreditIsBlockedWithoutChargingAndKeepsTheQuota() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'ai.cooldown_seconds'");
        attempt(fill, "{\"answers\":[\"went\"]}");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'ai.cost_hint'");
        tx.executeWithoutResult(s -> wallets.charge(anna.studentId(), centerA, 48, "ai-use:drain", "t", "drain"));
        UUID request = UUID.randomUUID();
        hint(anna, "a", fill, request, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AI_CREDIT_INSUFFICIENT"));
        assertThat(jdbc.queryForObject("SELECT block_reason FROM ai_requests WHERE request_id = ?", String.class, request)).isEqualTo("NO_CREDIT");
        assertThat(balance()).isEqualTo(2);
        // Hết credit không ăn lượt chờ 30 giây: nạp thêm xong hỏi được ngay.
        fund(10);
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isOk());
        assertThat(balance()).isEqualTo(9);
    }

    @Test
    void anIpOverTheMinuteLimitIsBlockedAndOnlyItsHashIsStored() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.ip_max_per_minute'");
        attempt(fill, "{\"answers\":[\"went\"]}");
        hint(anna, "a", fill, UUID.randomUUID(), 1, "203.0.113.9").andExpect(status().isOk());
        hint(anna, "a", fill, UUID.randomUUID(), 2, "203.0.113.9").andExpect(status().isOk());
        hint(anna, "a", fill, UUID.randomUUID(), 3, "203.0.113.9").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_IP_BLOCKED"));
        // Đã bị khoá: kể cả khi hạn mức nới ra, IP vẫn bị chặn tới hết thời gian khoá; IP khác không bị ảnh hưởng.
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'ai.ip_max_per_minute'");
        hint(anna, "a", fill, UUID.randomUUID(), 3, "203.0.113.9").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_IP_BLOCKED"));
        assertThat(count("ai_requests WHERE block_reason = 'IP_BLOCKED'")).isEqualTo(2);
        List<String> hashes = jdbc.queryForList("SELECT ip_hash FROM ai_ip_blocks", String.class);
        assertThat(hashes).hasSize(1).allMatch(h -> h.matches("[0-9a-f]{64}"));
        // HMAC có khoá của server, không phải SHA-256 trần của IP (dò ngược được trong không gian IPv4).
        String plainSha = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest("203.0.113.9".getBytes()));
        assertThat(hashes.getFirst()).isNotEqualTo(plainSha);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE limit_key LIKE '%' || ? || '%'", Long.class, plainSha)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE limit_key LIKE '%203.0.113.9%'", Long.class)).isZero();
        hint(anna, "a", fill, UUID.randomUUID(), 3, "198.51.100.7").andExpect(status().isOk());
        // Hết thời gian khoá thì dùng lại được.
        jdbc.update("UPDATE ai_ip_blocks SET blocked_until = now() - interval '1 second'");
        jdbc.update("DELETE FROM rate_limits");
        hint(anna, "a", fill, UUID.randomUUID(), 4, "203.0.113.9").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HINT_LIMIT"));
    }

    @Test
    void anotherStudentOrCenterCannotUseTheCourseAndRequestIdsDoNotCollideAcrossStudents() throws Exception {
        attempt(fill, "{\"answers\":[\"went\"]}");
        // Cùng khoá nhưng hỏi qua trung tâm khác: không có quyền học ở đó.
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + fill + "/hints").header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + UUID.randomUUID() + "\",\"step\":1}")).andExpect(status().isNotFound());
        assertThat(count("ai_requests")).isZero();
        // Học sinh khác (không có quyền học khoá này).
        StudentFixtures.Browser bob = students.login("student2@example.com", null);
        hint(bob, "a", fill, UUID.randomUUID(), 1).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        assertThat(count("ai_requests")).isZero();
    }

    @Test
    void twoRequestsWithTheSameIdChargeOnlyOnce() throws Exception {
        attempt(fill, "{\"answers\":[\"went\"]}");
        UUID request = UUID.randomUUID();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return hint(anna, "a", fill, request, 1).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).contains(200).allMatch(s -> s == 200 || s == 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("ai_credit_ledger WHERE entry_type = 'USE'")).isEqualTo(1);
        assertThat(count("ai_requests WHERE request_id = '" + request + "'")).isEqualTo(1);
        assertThat(balance()).isEqualTo(49);
    }

    // ── Chấm phát âm ──────────────────────────────────────────────────────────

    @Test
    void pronunciationScoresASentenceKeepsTheBestScoreAndNeverStoresTheAudio() throws Exception {
        byte[] low = wavWithScore(60, 69);
        byte[] high = wavWithScore(90, 100);
        UUID first = UUID.randomUUID();
        JsonNode one = body(pronounce(anna, "a", first, speaking, "s1", low, null).andExpect(status().isOk()).andExpect(jsonPath("$.words.length()").value(3)).andExpect(jsonPath("$.balance").value(48)));
        assertThat(one.get("score").asInt()).isEqualTo(fakeScore(low));
        assertThat(one.get("accuracy").asInt()).isEqualTo(fakeScore(low) + 5);
        assertThat(one.get("fluency").asInt()).isEqualTo(fakeScore(low) - 5);
        assertThat(one.get("completeness").asInt()).isEqualTo(100);
        assertThat(one.get("best").asInt()).isEqualTo(fakeScore(low));
        assertThat(one.get("attempts").asInt()).isEqualTo(1);

        // Gửi lại cùng mã: kết quả cũ, không chấm lại, không trừ lần hai.
        pronounce(anna, "a", first, speaking, "s1", low, null).andExpect(status().isOk()).andExpect(jsonPath("$.attempts").value(1)).andExpect(jsonPath("$.balance").value(48));
        verify(gateway, times(1)).pronounce(any(), any(), any(), any(), any());

        // Lần đọc tốt hơn nâng điểm tốt nhất; lần kém hơn không hạ.
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", high, null).andExpect(jsonPath("$.best").value(fakeScore(high))).andExpect(jsonPath("$.attempts").value(2));
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", low, null).andExpect(jsonPath("$.score").value(fakeScore(low))).andExpect(jsonPath("$.best").value(fakeScore(high)))
                .andExpect(jsonPath("$.attempts").value(3));
        assertThat(jdbc.queryForObject("SELECT score FROM speaking_scores WHERE item_id = 's1'", Integer.class)).isEqualTo(fakeScore(high));
        assertThat(balance()).isEqualTo(44);

        // Giọng nói không lưu: nhật ký chỉ có câu đọc làm tóm tắt và điểm.
        assertThat(jdbc.queryForList("SELECT DISTINCT summary FROM ai_requests", String.class)).containsExactly("I like cats");
        assertThat(jdbc.queryForObject("SELECT bool_or(result::text LIKE '%UklGR%') FROM ai_requests", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = 'ai_requests' AND data_type = 'bytea'", Long.class)).isZero();
    }

    @Test
    void aRecordingThatCannotBeScoredTellsTheStudentWhatToDoAndRefundsTheDiamonds() throws Exception {
        byte[] audio = wavWithScore(60, 69);
        for (Map.Entry<String, String> error : Map.of("OFF_SCRIPT", "SPEECH_OFF_SCRIPT", "NO_SPEECH", "SPEECH_NOT_HEARD", "AUDIO_UNREADABLE", "SPEECH_UNREADABLE", "INVALID_REQUEST", "SPEECH_RECORD_AGAIN",
                "TEXT_NOT_SUPPORTED", "SPEECH_NOT_SUPPORTED").entrySet()) {
            doThrow(new AiGatewayException(error.getKey(), "hỏng")).when(gateway).pronounce(any(), any(), any(), any(), any());
            pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", audio, null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value(error.getValue()));
        }
        // Gửi lại cùng mã (mất mạng): đúng lỗi lần đầu, không gọi máy chấm lần nữa.
        doThrow(new AiGatewayException("OFF_SCRIPT", "hỏng")).when(gateway).pronounce(any(), any(), any(), any(), any());
        UUID again = UUID.randomUUID();
        pronounce(anna, "a", again, speaking, "s1", audio, null).andExpect(jsonPath("$.code").value("SPEECH_OFF_SCRIPT"));
        int calls = org.mockito.Mockito.mockingDetails(gateway).getInvocations().size();
        pronounce(anna, "a", again, speaking, "s1", audio, null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SPEECH_OFF_SCRIPT"));
        assertThat(org.mockito.Mockito.mockingDetails(gateway).getInvocations().stream().skip(calls).noneMatch(i -> i.getMethod().getName().equals("pronounce"))).isTrue();
        doThrow(new AiGatewayException("BUSY", "hỏng")).when(gateway).pronounce(any(), any(), any(), any(), any());
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", audio, null).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("AI_FAILED"));
        assertThat(balance()).isEqualTo(50);
        assertThat(count("speaking_scores")).isZero();
    }

    @Test
    void aSilentRecordingKeepsTheCooldownButGivesBackTheDailyTurn() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'ai.cooldown_seconds'");
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.daily_cap'");
        byte[] audio = wavWithScore(60, 69);
        doThrow(new AiGatewayException("NO_SPEECH", "hỏng")).when(gateway).pronounce(any(), any(), any(), any(), any());
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", audio, null).andExpect(status().isUnprocessableEntity());
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", audio, null).andExpect(jsonPath("$.code").value("AI_COOLDOWN"));
        verify(gateway, times(1)).pronounce(any(), any(), any(), any(), any());
        assertThat(balance()).isEqualTo(50);
        // Hết chờ thì lượt duy nhất trong ngày vẫn còn.
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.cooldown_seconds'");
        org.mockito.Mockito.doCallRealMethod().when(gateway).pronounce(any(), any(), any(), any(), any());
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", audio, null).andExpect(status().isOk());
    }

    @Test
    void aSentenceWithDigitsNeverPullsTheSpeakingScoreDown() throws Exception {
        UUID digits = activity(lesson, "SPEAKING", "{\"prompt\":[" + TEXT + "],\"sentences\":[{\"id\":\"s1\",\"text\":\"I like cats\"},{\"id\":\"s2\",\"text\":\"I have 3 cats\"}]}", false);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        byte[] audio = wavWithScore(80, 100);
        pronounce(anna, "a", UUID.randomUUID(), digits, "s1", audio, null).andExpect(status().isOk());
        submit(anna, digits, UUID.randomUUID(), "{}").andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(fakeScore(audio) / 100.0)).andExpect(jsonPath("$.feedback.items.length()").value(1));
    }

    @Test
    void theGatesRunBeforeTheUploadIsEverTouched() throws Exception {
        // Thân không phải multipart: nếu controller lấy file trước các cổng thì lỗi sẽ là 400 "phải là multipart", không phải lý do của cổng.
        String prefix = "/api/student/ai/pronunciation?courseId=" + course + "&activityId=" + speaking + "&itemId=s1&requestId=";
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        mvc.perform(post(prefix + UUID.randomUUID()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        mvc.perform(post(prefix + UUID.randomUUID()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("HTTP_400"));
        // Tham số sai bị từ chối trước mọi thứ.
        mvc.perform(post("/api/student/ai/pronunciation?requestId=khong-phai-uuid&courseId=" + course + "&activityId=" + speaking + "&itemId=s1").header("X-Forwarded-Host", host("a"))
                .header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("HTTP_400"));
        mvc.perform(post("/api/student/ai/pronunciation?requestId=" + UUID.randomUUID() + "&courseId=" + course + "&activityId=" + speaking + "&itemId=S%201")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isBadRequest());
        assertThat(balance()).isEqualTo(50);
    }

    @Test
    void badAudioIsRejectedBeforeAnyChargeAndKeepsTheQuota() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '30' WHERE key = 'ai.cooldown_seconds'");
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", "đây không phải âm thanh".getBytes(), null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AUDIO_INVALID"));
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", new byte[0], null).andExpect(status().isBadRequest());
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", wav(20, (byte) 3), null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AUDIO_TOO_LONG"));
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", wav(2, (byte) 3), 16_000).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AUDIO_TOO_LONG"));
        jdbc.update("UPDATE platform_settings SET value = '20000' WHERE key = 'ai.audio_max_bytes'");
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", wav(2, (byte) 3), null).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("AUDIO_TOO_LARGE"));
        jdbc.update("UPDATE platform_settings SET value = '1048576' WHERE key = 'ai.audio_max_bytes'");
        // Lỗi đầu vào không ghi nhật ký, không trừ credit và không ăn lượt chờ: đọc lại đúng ngay.
        assertThat(count("ai_requests")).isZero();
        assertThat(balance()).isEqualTo(50);
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", wav(2, (byte) 3), 2_000).andExpect(status().isOk());
        verify(gateway, times(1)).pronounce(any(), any(), any(), any(), any());
    }

    @Test
    void pronunciationOnlyScoresRealSentencesOfSpeakingActivitiesInTheStudentsCourses() throws Exception {
        byte[] audio = wav(2, (byte) 5);
        pronounce(anna, "a", UUID.randomUUID(), speaking, "zz", audio, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        pronounce(anna, "a", UUID.randomUUID(), plain, "s1", audio, null).andExpect(status().isNotFound());
        // Bài Nói của đề thi chỉ chấm trong lúc thi.
        pronounce(anna, "a", UUID.randomUUID(), examSpeaking, "s1", audio, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_ONLY"));
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", audio, null, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
        // Hết hạn khoá thì không chấm.
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour'");
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", audio, null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        assertThat(count("ai_requests")).isZero();
        assertThat(count("speaking_scores")).isZero();
    }

    // ── Giọng mẫu của câu luyện nói (moov-ai-be#11) ───────────────────────────

    @Test
    void theSampleVoiceIsBuiltOnceStoredForTheCenterAndFreeForStudents() throws Exception {
        String url = body(sample(anna, speaking, "s1", null).andExpect(status().isOk())).get("audioUrl").asText();
        assertThat(url).startsWith("/api/public/read-aloud/");
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "audio/wav"));

        // Bấm lại, và em khác bấm: cùng file, không gọi TTS lần hai. Đã có audio thì AI tắt vẫn nghe được.
        sample(anna, speaking, "s1", null).andExpect(jsonPath("$.audioUrl").value(url));
        StudentFixtures.Browser ben = students.login("student2@example.com", null);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", ben.studentId(), centerA, course);
        setSwitch("ai.enabled", false);
        sample(ben, speaking, "s1", null).andExpect(status().isOk()).andExpect(jsonPath("$.audioUrl").value(url));
        verify(gateway, times(1)).synthesizeSpeech(any(), eq("I like cats"), eq("en"), any());

        assertThat(jdbc.queryForMap("SELECT center_id, source, kind FROM media_assets")).containsEntry("center_id", centerA).containsEntry("source", "TTS").containsEntry("kind", "AUDIO");
        assertThat(balance()).isEqualTo(50);
        assertThat(count("ai_requests")).isZero();
    }

    @Test
    void theSampleVoiceIgnoresTheParentSwitchBecauseNothingOfTheStudentIsSent() throws Exception {
        parentAi(false);
        sample(anna, speaking, "s1", null).andExpect(status().isOk());
    }

    @Test
    void theSampleVoiceIsNotBuiltWhenItIsOffOrTheCenterIsSuspended() throws Exception {
        for (String key : List.of("ai.enabled", "read_aloud.enabled")) {
            setSwitch(key, false);
            sample(anna, speaking, "s1", null).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
            setSwitch(key, true);
        }
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        sample(anna, speaking, "s1", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_EDITABLE"));
        verify(gateway, never()).synthesizeSpeech(any(), any(), any(), any());
        assertThat(count("media_assets")).isZero();
    }

    @Test
    void aFailedSampleVoiceDoesNotUseUpTheDailyCapAndTheCapOnlyCountsNewVoices() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.lookup_speech_daily_cap'");
        try {
            doThrow(new AiGatewayException("UPSTREAM_ERROR", "hỏng")).when(gateway).synthesizeSpeech(any(), any(), any(), any());
            sample(anna, speaking, "s1", null).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("AI_FAILED"));
            doReturn(new AiGateway.SpeechAudio("<html>".getBytes(), "audio/wav")).when(gateway).synthesizeSpeech(any(), any(), any(), any());
            sample(anna, speaking, "s1", null).andExpect(status().isBadGateway());
            assertThat(count("media_assets")).isZero();
            org.mockito.Mockito.doCallRealMethod().when(gateway).synthesizeSpeech(any(), any(), any(), any());
            sample(anna, speaking, "s1", null).andExpect(status().isOk());
            sample(anna, speaking, "s2", null).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("SPEAKING_SAMPLE_DAILY_CAP"));
            // Câu đã có audio thì nghe bao nhiêu lần cũng được.
            sample(anna, speaking, "s1", null).andExpect(status().isOk());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'ai.lookup_speech_daily_cap'");
        }
    }

    @Test
    void theSampleVoiceFollowsTheSameAccessRulesAsScoring() throws Exception {
        sample(anna, speaking, "zz", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        sample(anna, plain, "s1", null).andExpect(status().isNotFound());
        sample(anna, speaking, "S 1", null).andExpect(status().isBadRequest());
        sample(anna, examSpeaking, "s1", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_ONLY"));
        sample(anna, speaking, "s1", UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
        // Em chưa có khoá này thì không nghe được, dù biết id.
        StudentFixtures.Browser ben = students.login("student2@example.com", null);
        sample(ben, speaking, "s1", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour'");
        sample(anna, speaking, "s1", null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        verify(gateway, never()).synthesizeSpeech(any(), any(), any(), any());
    }

    // ── Nộp bài và đề thi đọc điểm đã lưu ────────────────────────────────────

    @Test
    void submittingASpeakingActivityReadsTheStoredScoresAndNeverTheClientAnswer() throws Exception {
        // Chưa đọc câu nào: 0 điểm.
        UUID attemptId = UUID.randomUUID();
        submit(anna, speaking, attemptId, "{}").andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(0.0)).andExpect(jsonPath("$.feedback.items.length()").value(2));
        // Client không gửi điểm được: câu trả lời khác `{}` bị từ chối.
        submit(anna, speaking, UUID.randomUUID(), "{\"score\":100}").andExpect(status().isBadRequest());

        byte[] one = wavWithScore(80, 100);
        byte[] two = wavWithScore(60, 79);
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", one, null).andExpect(status().isOk());
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s2", two, null).andExpect(status().isOk());
        double expected = (fakeScore(one) + fakeScore(two)) / 200.0;
        submit(anna, speaking, UUID.randomUUID(), "{}").andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(expected))
                .andExpect(jsonPath("$.feedback.items[0].score").value(fakeScore(one))).andExpect(jsonPath("$.feedback.items[1].score").value(fakeScore(two)));
        // Gửi lại lần nộp đầu: kết quả cũ (0 điểm), không tính lại theo điểm mới.
        submit(anna, speaking, attemptId, "{}").andExpect(jsonPath("$.replay").value(true)).andExpect(jsonPath("$.fraction").value(0.0));
    }

    @Test
    void anExamSpeakingSectionIsScoredDuringTheExamAndSubmitOnlyReadsStoredScores() throws Exception {
        UUID attempt = UUID.fromString(body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + examLesson + "/exam/start").header("X-Forwarded-Host", host("a"))
                .header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk())).get("attemptId").asText());
        byte[] audio = wavWithScore(90, 100);
        pronounce(anna, "a", UUID.randomUUID(), examSpeaking, "s1", audio, null, attempt).andExpect(status().isOk());
        // Điểm của đề nằm ở ngữ cảnh lần thi, tách khỏi luyện thường.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM speaking_scores WHERE context = ?", Long.class, attempt)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM speaking_scores WHERE context = '00000000-0000-0000-0000-000000000000'", Long.class)).isZero();
        int callsBeforeSubmit = org.mockito.Mockito.mockingDetails(gateway).getInvocations().size();

        JsonNode result = body(mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isOk())).get("result");
        JsonNode activity = result.get("activities").get(0);
        assertThat(activity.get("type").asText()).isEqualTo("SPEAKING");
        assertThat(activity.get("answered").asBoolean()).isTrue();
        assertThat(activity.get("fraction").asDouble()).isEqualTo(fakeScore(audio) / 200.0);
        // Nộp đề không gọi AI (chấm đề không có mạng).
        assertThat(org.mockito.Mockito.mockingDetails(gateway).getInvocations().size()).isEqualTo(callsBeforeSubmit);
        // Đề đã nộp thì không chấm thêm.
        pronounce(anna, "a", UUID.randomUUID(), examSpeaking, "s1", audio, null, attempt).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_SUBMITTED"));
    }

    @Test
    void theSpeakingQuestShowsOnlyWhenAiIsAvailableAndCountsEachSentenceOncePerDay() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        assertThat(quests().findValuesAsText("key")).doesNotContain("speaking-3");
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        assertThat(quests().findValuesAsText("key")).contains("speaking-3");
        // Chấm phát âm tắt (ai-service chưa có endpoint): nhiệm vụ luyện nói ẩn dù công tắc tổng bật.
        setSwitch("ai.pronunciation_enabled", false);
        assertThat(quests().findValuesAsText("key")).doesNotContain("speaking-3");
        setSwitch("ai.pronunciation_enabled", true);
        parentAi(false);
        assertThat(quests().findValuesAsText("key")).doesNotContain("speaking-3");
        parentAi(true);

        byte[] good = wavWithScore(85, 100);
        byte[] weak = wavWithScore(60, 69);
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", weak, null).andExpect(status().isOk());
        assertThat(speakingProgress()).isZero(); // dưới ngưỡng 80
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", good, null).andExpect(status().isOk());
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s1", good, null).andExpect(status().isOk());
        assertThat(speakingProgress()).isEqualTo(1); // cùng một câu chỉ tính một lần mỗi ngày
        pronounce(anna, "a", UUID.randomUUID(), speaking, "s2", good, null).andExpect(status().isOk());
        assertThat(speakingProgress()).isEqualTo(2);
    }

    // ── Nhật ký của phụ huynh, job dọn ───────────────────────────────────────

    @Test
    void theParentLogNeedsTheParentPinAndListsEveryAttemptIncludingBlockedOnes() throws Exception {
        attempt(fill, "{\"answers\":[\"went\"]}");
        hint(anna, "a", fill, UUID.randomUUID(), 1).andExpect(status().isOk());
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        hint(anna, "a", fill, UUID.randomUUID(), 2).andExpect(status().isServiceUnavailable());

        mvc.perform(get("/api/student/parent/ai-log").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        Cookie unlocked = unlocked(anna);
        mvc.perform(get("/api/student/parent/ai-log").header("X-Forwarded-Host", host("a")).cookie(anna.access(), anna.device(), unlocked)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items[0].status").value("BLOCKED")).andExpect(jsonPath("$.items[0].blockReason").value("AI_OFF"))
                .andExpect(jsonPath("$.items[0].credits").value(0)).andExpect(jsonPath("$.items[1].status").value("DONE")).andExpect(jsonPath("$.items[1].feature").value("HINT"))
                .andExpect(jsonPath("$.items[1].credits").value(1)).andExpect(jsonPath("$.items[1].summary").value("Gợi ý: Bài tập"));
    }

    @Test
    void theParentLogRunsAFixedNumberOfQueriesWhateverTheNumberOfRows() throws Exception {
        Cookie unlocked = unlocked(anna);
        insertLogRows(3);
        int few = QueryCounter.count(() -> mvc.perform(get("/api/student/parent/ai-log?size=50").header("X-Forwarded-Host", host("a")).cookie(anna.access(), anna.device(), unlocked))
                .andExpect(status().isOk()));
        insertLogRows(40);
        int many = QueryCounter.count(() -> mvc.perform(get("/api/student/parent/ai-log?size=50").header("X-Forwarded-Host", host("a")).cookie(anna.access(), anna.device(), unlocked))
                .andExpect(status().isOk()));
        assertThat(many).isEqualTo(few);
    }

    @Test
    void theMaintenanceJobRefundsAbandonedPendingRequestsOnceAndPurgesOldLogs() throws Exception {
        UUID stale = UUID.randomUUID();
        UUID fresh = UUID.randomUUID();
        for (UUID request : List.of(stale, fresh)) {
            tx.executeWithoutResult(s -> {
                UUID row = jdbc.queryForObject("INSERT INTO ai_requests (request_id, student_id, center_id, feature, status, credits) VALUES (?, ?, ?, 'HINT', 'PENDING', 2) RETURNING id", UUID.class, request, anna.studentId(), centerA);
                wallets.charge(anna.studentId(), centerA, 2, "ai-use:" + row, "AI_REQUEST", request.toString());
            });
        }
        assertThat(balance()).isEqualTo(46);
        jdbc.update("UPDATE ai_requests SET created_at = now() - interval '11 minutes' WHERE request_id = ?", stale);
        jdbc.update("INSERT INTO ai_requests (request_id, student_id, center_id, feature, status, block_reason, finished_at, created_at) VALUES (gen_random_uuid(), ?, ?, 'HINT', 'BLOCKED', 'AI_OFF', now(), now() - interval '400 days')",
                anna.studentId(), centerA);
        jdbc.update("INSERT INTO ai_ip_blocks (ip_hash, blocked_until) VALUES (repeat('a', 64), now() - interval '1 hour')");

        int[] first = maintenance.runOnce();
        assertThat(first[0]).isEqualTo(1);
        assertThat(first[1]).isEqualTo(2);
        assertThat(balance()).isEqualTo(48);
        assertThat(jdbc.queryForMap("SELECT status, refunded, error_code FROM ai_requests WHERE request_id = ?", stale)).containsEntry("status", "FAILED").containsEntry("refunded", true)
                .containsEntry("error_code", "TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT status FROM ai_requests WHERE request_id = ?", String.class, fresh)).isEqualTo("PENDING");
        // Chạy lại không hoàn lần hai.
        assertThat(maintenance.runOnce()[0]).isZero();
        assertThat(balance()).isEqualTo(48);
        assertThat(count("ai_credit_ledger WHERE entry_type = 'REFUND'")).isEqualTo(1);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private ResultActions aiStatus(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(get("/api/student/ai/status").header("X-Forwarded-Host", host(suffix)).cookie(by.cookies()));
    }

    private ResultActions hint(StudentFixtures.Browser by, String suffix, UUID activityId, UUID requestId, int step) throws Exception {
        return hint(by, suffix, activityId, requestId, step, null);
    }

    private ResultActions hint(StudentFixtures.Browser by, String suffix, UUID activityId, UUID requestId, int step, String ip) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/student/courses/" + course + "/activities/" + activityId + "/hints").header("X-Forwarded-Host", host(suffix))
                .header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + requestId + "\",\"step\":" + step + "}");
        if (ip != null) {
            request.header("X-Client-IP", ip);
        }
        return mvc.perform(request);
    }

    private ResultActions pronounce(StudentFixtures.Browser by, String suffix, UUID requestId, UUID activityId, String itemId, byte[] audio, Integer durationMs) throws Exception {
        return pronounce(by, suffix, requestId, activityId, itemId, audio, durationMs, null);
    }

    private ResultActions pronounce(StudentFixtures.Browser by, String suffix, UUID requestId, UUID activityId, String itemId, byte[] audio, Integer durationMs, UUID examAttempt)
            throws Exception {
        // Tham số nằm ở query string (server đọc tay, không @RequestParam: xem AiStudentController.pronunciation).
        StringBuilder url = new StringBuilder("/api/student/ai/pronunciation?requestId=" + requestId + "&courseId=" + course + "&activityId=" + activityId + "&itemId=" + itemId);
        if (durationMs != null) {
            url.append("&durationMs=").append(durationMs);
        }
        if (examAttempt != null) {
            url.append("&examAttemptId=").append(examAttempt);
        }
        MockHttpServletRequestBuilder request = multipart(url.toString()).file(new MockMultipartFile("audio", "voice.wav", "audio/wav", audio))
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies());
        return mvc.perform(request);
    }

    private ResultActions sample(StudentFixtures.Browser by, UUID activityId, String itemId, UUID examAttempt) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("courseId", course, "activityId", activityId, "itemId", itemId));
        body.put("examAttemptId", examAttempt);
        return mvc.perform(post("/api/student/ai/speaking/sample").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions attempt(UUID activityId, String answerJson) throws Exception {
        return submit(anna, activityId, UUID.randomUUID(), answerJson);
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activityId, UUID attemptId, String answerJson) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + attemptId + "\",\"answer\":" + answerJson + "}"));
    }

    private JsonNode quests() throws Exception {
        return body(mvc.perform(get("/api/student/quests").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk()));
    }

    private int speakingProgress() {
        Integer progress = jdbc.queryForObject("SELECT coalesce(max(progress), 0) FROM quest_progress WHERE quest_key = 'speaking-3'", Integer.class);
        return progress == null ? 0 : progress;
    }

    /** Phiên mở khoá chế độ phụ huynh dựng thẳng trong DB (luồng PIN đã có ParentModeIT). */
    private Cookie unlocked(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }

    private void parentAi(boolean enabled) {
        jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, ?) ON CONFLICT (student_id) DO UPDATE SET ai_enabled = EXCLUDED.ai_enabled", anna.studentId(), enabled);
    }

    private void fund(int credits) {
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, credits, 1_000L * credits, UUID.randomUUID()));
    }

    private int balance() {
        return wallets.balance(anna.studentId());
    }

    private long count(String tableAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndWhere, Long.class);
    }

    private void insertLogRows(int rows) {
        for (int i = 0; i < rows; i++) {
            jdbc.update("INSERT INTO ai_requests (request_id, student_id, center_id, feature, summary, status, block_reason, finished_at) VALUES (gen_random_uuid(), ?, ?, 'HINT', 'x', 'BLOCKED', 'AI_OFF', now())",
                    anna.studentId(), centerA);
        }
    }

    private void setSwitch(String key, boolean on) {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", String.valueOf(on), key);
    }

    private void resetSettings() {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("ai.enabled", "false");
        defaults.put("ai.cooldown_seconds", "5");
        defaults.put("ai.daily_cap", "50");
        defaults.put("ai.cost_hint", "1");
        defaults.put("ai.cost_pronunciation", "2");
        defaults.put("ai.hint_max_steps", "3");
        defaults.put("ai.ip_max_per_minute", "120");
        defaults.put("ai.ip_block_minutes", "30");
        defaults.put("ai.audio_max_bytes", "1048576");
        defaults.put("ai.audio_max_seconds", "15");
        defaults.forEach((key, value) -> jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key));
        // Test chạy với AI bật (cả hai công tắc tính năng: V60 seed chấm phát âm TẮT) và không chờ giữa hai lượt, trừ khi test tự đặt.
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        setSwitch("ai.hint_enabled", true);
        setSwitch("ai.pronunciation_enabled", true);
        setSwitch("ai.project_hint_enabled", false);
        setSwitch("read_aloud.enabled", true);
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.cooldown_seconds'");
    }

    private UUID lesson(UUID module, String title, String kind) throws Exception {
        JsonNode tree = body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        JsonNode lessons = tree.at("/modules/0/lessons");
        return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
    }

    private UUID activity(UUID lessonId, String type, String contentJson, boolean hint) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        if (hint) {
            request.put("hintEnabled", true);
        }
        staff(post(base("/lessons/" + lessonId + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    // ── Âm thanh giả: wav hợp lệ, điểm của FakeAiGateway đoán được từ nội dung ──

    /** wav 16 bit, 8000 Hz, mono, {@code seconds} giây, mọi mẫu là {@code fill}. */
    private static byte[] wav(int seconds, byte fill) {
        int data = seconds * 16_000;
        ByteBuffer b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + data).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(8_000).putInt(16_000)
                .putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(data);
        for (int i = 0; i < data; i++) {
            b.put(fill);
        }
        return b.array();
    }

    /** Cùng công thức của {@code FakeAiGateway}: 60 + (tổng byte) mod 41. */
    private static int fakeScore(byte[] audio) {
        int sum = 0;
        for (byte x : audio) {
            sum += x & 0xFF;
        }
        return 60 + sum % 41;
    }

    private static byte[] wavWithScore(int min, int max) {
        for (int fill = 1; fill < 256; fill++) {
            byte[] audio = wav(1, (byte) fill);
            int score = fakeScore(audio);
            if (score >= min && score <= max) {
                return audio;
            }
        }
        throw new IllegalStateException("Không dựng được wav có điểm " + min + ".." + max);
    }
}
