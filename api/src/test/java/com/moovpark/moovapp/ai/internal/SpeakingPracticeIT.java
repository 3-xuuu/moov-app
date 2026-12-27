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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "AI chấm bài nói" ở câu nói tự do: công tắc riêng, phụ huynh, Kim cương (hoàn khi không chấm được hay lỗi), IELTS và TOEIC cần thêm công tắc, mô tả tranh không tới học sinh,
 * âm thanh không nằm lại trong DB và bản chữ chỉ em đọc lại được.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SpeakingPracticeIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"What do you like doing?\"}";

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
    UUID centerA;
    UUID course;
    UUID module;
    UUID lesson;
    UUID ket;
    UUID ielts;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        // Test này kiểm cách dùng Kim cương ngay: tắt lượt miễn phí (trừ test bật lại).
        set("ai.free_turns_enabled", "false");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "KET")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Speaking")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = UUID.fromString(body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", "Talk", "kind", "STANDARD")).andExpect(status().isCreated())).at("/modules/0/lessons/0/id").asText());
        ket = activity(talk("CAMBRIDGE_A2_KEY", "ANSWER_QUESTION", TEXT, ""));
        ielts = activity(talk("IELTS_ACADEMIC", "IELTS_PART_1", TEXT, ""));
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, course);
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 40, 40_000L, UUID.randomUUID()));
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        set("ai.free_turns_enabled", "true");
    }

    @Test
    void theSwitchStartsOffAndNothingIsUsed() throws Exception {
        state(anna, "a", ket).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false)).andExpect(jsonPath("$.cost").value(8)).andExpect(jsonPath("$.result").doesNotExist());
        grade(anna, ket, UUID.randomUUID()).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        assertThat(balance()).isEqualTo(40);
        verify(gateway, never()).gradeSpeaking(any(), any());
    }

    @Test
    void theStudentGetsAnEstimateOncePaysOnceAndOnlySheReadsHerWords() throws Exception {
        set("ai.speaking_practice_enabled", "true");
        state(anna, "a", ket).andExpect(jsonPath("$.available").value(true));
        UUID request = UUID.randomUUID();
        String graded = grade(anna, ket, request).andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("GRADED")).andExpect(jsonPath("$.result.total").doesNotExist())
                .andExpect(jsonPath("$.result.criteria[2].score").doesNotExist()).andExpect(jsonPath("$.result.criteria[2].reason").isNotEmpty())
                .andExpect(jsonPath("$.result.transcript").value("I like go to the beach.")).andExpect(jsonPath("$.result.rubric").value("CAMBRIDGE_A2_KEY"))
                .andExpect(jsonPath("$.balance").value(32)).andReturn().getResponse().getContentAsString();
        assertThat(graded).doesNotContain("confidence\":\"").doesNotContain("flags");
        grade(anna, ket, request).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(32));
        verify(gateway, times(1)).gradeSpeaking(any(), any());
        state(anna, "a", ket).andExpect(jsonPath("$.result.transcript").value("I like go to the beach."));
        state(bea, "a", ket).andExpect(status().isNotFound());
        ArgumentCaptor<AiGateway.SpeakingInput> input = ArgumentCaptor.forClass(AiGateway.SpeakingInput.class);
        verify(gateway).gradeSpeaking(any(), input.capture());
        assertThat(input.getValue().taskType()).isEqualTo("ANSWER_QUESTION");
        assertThat(input.getValue().promptText()).isEqualTo("What do you like doing?");
        assertThat(input.getValue().visualFacts()).isNull();
        assertThat(input.getValue().audio()).isEqualTo(wav(1));
        assertThat(input.getValue().contentType()).isEqualTo("audio/wav");
        Map<String, Object> row = jdbc.queryForMap("SELECT feature, summary, credits, result::text AS result FROM ai_requests WHERE request_id = ?", request);
        assertThat(row.get("feature")).isEqualTo("SPEAKING_PRACTICE");
        // Nhật ký phụ huynh chỉ có tên bài, không có lời em nói; kết quả lưu không có âm thanh.
        assertThat((String) row.get("summary")).startsWith("Chấm bài nói:").doesNotContain("beach");
        assertThat((String) row.get("result")).doesNotContain("audio").doesNotContain("UklGR");
    }

    @Test
    void anUnratedOrFailedTurnGivesTheGemsBack() throws Exception {
        set("ai.speaking_practice_enabled", "true");
        doReturn(new AiGateway.AiSpeakingGrade("NOT_RATEABLE", "WRONG_LANGUAGE", List.of(), null, null, null, "LOW", List.of(), "xin chào", List.of(), List.of(), null, List.of(), List.of()))
                .when(gateway).gradeSpeaking(any(), any());
        grade(anna, ket, UUID.randomUUID()).andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("NOT_RATEABLE")).andExpect(jsonPath("$.balance").value(40));
        doThrow(new AiGatewayException("NO_SPEECH", "x")).when(gateway).gradeSpeaking(any(), any());
        grade(anna, ket, UUID.randomUUID()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TALK_NOT_HEARD"));
        doThrow(new AiGatewayException("AI_FAILED", "x")).when(gateway).gradeSpeaking(any(), any());
        grade(anna, ket, UUID.randomUUID()).andExpect(status().is5xxServerError());
        assertThat(balance()).isEqualTo(40);
    }

    @Test
    void badAudioIsRefusedBeforeTheAiAndNothingIsUsed() throws Exception {
        set("ai.speaking_practice_enabled", "true");
        send(anna, ket, UUID.randomUUID(), "not audio".getBytes(), "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AUDIO_INVALID"));
        // talkSeconds 30 + 5 giây dư.
        send(anna, ket, UUID.randomUUID(), wav(40), "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AUDIO_TOO_LONG"));
        send(anna, ket, UUID.randomUUID(), wav(1), "&durationMs=36000").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AUDIO_TOO_LONG"));
        byte[] huge = new byte[35 * SpeakingPracticeService.BYTES_PER_SECOND + 100_000];
        send(anna, ket, UUID.randomUUID(), huge, "").andExpect(status().isPayloadTooLarge());
        assertThat(balance()).isEqualTo(40);
        verify(gateway, never()).gradeSpeaking(any(), any());
    }

    @Test
    void enrolmentParentAndExamSystemGatesHold() throws Exception {
        set("ai.speaking_practice_enabled", "true");
        state(anna, "a", ielts).andExpect(jsonPath("$.available").value(false));
        grade(anna, ielts, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        state(bea, "a", ket).andExpect(status().isNotFound());
        grade(bea, ket, UUID.randomUUID()).andExpect(status().isNotFound());
        assertThat(state(anna, "b", ket).andReturn().getResponse().getStatus()).isGreaterThanOrEqualTo(400);
        set("ai.speaking_practice_ielts_toeic_enabled", "true");
        state(anna, "a", ielts).andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.cost").value(12));
        grade(anna, ielts, UUID.randomUUID()).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(28));
        jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, false) ON CONFLICT (student_id) DO UPDATE SET ai_enabled = false", anna.studentId());
        state(anna, "a", ket).andExpect(jsonPath("$.available").value(false));
        grade(anna, ket, UUID.randomUUID()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));
        assertThat(balance()).isEqualTo(28);
    }

    @Test
    void aPictureTaskSendsTheTeachersDescriptionToTheAiOnly() throws Exception {
        UUID picture = activity(talk("CAMBRIDGE_A2_KEY", "DESCRIBE_PICTURE", TEXT + ",{\"type\":\"IMAGE\",\"mediaId\":\"" + image() + "\",\"alt\":\"picture\"}",
                ",\"visualFacts\":\"SECRET-FACTS a dog on a beach\""));
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        set("ai.speaking_practice_enabled", "true");
        String before = state(anna, "a", picture).andExpect(jsonPath("$.available").value(true)).andReturn().getResponse().getContentAsString();
        String after = grade(anna, picture, UUID.randomUUID()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(before + after).doesNotContain("SECRET-").doesNotContain("visualFacts");
        ArgumentCaptor<AiGateway.SpeakingInput> input = ArgumentCaptor.forClass(AiGateway.SpeakingInput.class);
        verify(gateway).gradeSpeaking(any(), input.capture());
        assertThat(input.getValue().visualFacts()).isEqualTo("SECRET-FACTS a dog on a beach");
    }

    @Test
    void onePaidCodeGivesOneFreeTurnThenEveryTurnAsksFirst() throws Exception {
        resetSettings();
        set("ai.speaking_practice_enabled", "true");
        set("ai.free_turns_enabled", "true");
        CodeFixtures.activated(jdbc, anna.studentId(), centerA, course, 250);
        state(anna, "a", ket).andExpect(jsonPath("$.freeLeft").value(1));
        grade(anna, ket, UUID.randomUUID()).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(40)).andExpect(jsonPath("$.freeLeft").value(0));
        grade(anna, ket, UUID.randomUUID()).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("AI_NEEDS_PAYMENT"))
                .andExpect(jsonPath("$.details.reason").value("SPEAKING")).andExpect(jsonPath("$.details.cost").value(8));
        send(anna, ket, UUID.randomUUID(), wav(1), "&acceptedCost=8").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(32));
    }

    @Test
    void aTaskAboutGivenInformationIsOnlyGradedWhenTheAiCanReadIt() throws Exception {
        String schedule = ",\"info\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + image() + "\",\"alt\":\"schedule\"}";
        UUID pictureOnly = activity(talk("TOEIC_SW", "TOEIC_S_RESPOND_WITH_INFO", TEXT, schedule + "]"));
        UUID withText = activity(talk("TOEIC_SW", "TOEIC_S_RESPOND_WITH_INFO", TEXT, schedule + ",{\"type\":\"TEXT\",\"markdown\":\"9:00 Opening\"}]"));
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        set("ai.speaking_practice_enabled", "true");
        set("ai.speaking_practice_ielts_toeic_enabled", "true");
        state(anna, "a", pictureOnly).andExpect(jsonPath("$.available").value(false));
        grade(anna, pictureOnly, UUID.randomUUID()).andExpect(status().isNotFound());
        state(anna, "a", withText).andExpect(jsonPath("$.available").value(true));
        grade(anna, withText, UUID.randomUUID()).andExpect(status().isOk());
        ArgumentCaptor<AiGateway.SpeakingInput> input = ArgumentCaptor.forClass(AiGateway.SpeakingInput.class);
        verify(gateway).gradeSpeaking(any(), input.capture());
        assertThat(input.getValue().promptText()).startsWith("9:00 Opening\n\n");
    }

    @Test
    void theGivenInformationComesFirstAndNeverPushesTheQuestionOut() {
        assertThat(SpeakingPracticeService.promptText("", "")).isEqualTo("Talk about the picture.");
        assertThat(SpeakingPracticeService.promptText("Q?", "")).isEqualTo("Q?");
        assertThat(SpeakingPracticeService.promptText("Q?", "9:00")).isEqualTo("9:00\n\nQ?");
        String long1 = SpeakingPracticeService.promptText("q".repeat(300), "i".repeat(5_000));
        assertThat(long1).hasSize(2_000).startsWith("iii").endsWith("\n\n" + "q".repeat(300));
        String long2 = SpeakingPracticeService.promptText("q".repeat(5_000), "i".repeat(5_000));
        assertThat(long2).hasSize(2_000).endsWith("\n\n" + "q".repeat(1_000));
        assertThat(SpeakingPracticeService.promptText("q".repeat(5_000), "i".repeat(100))).hasSize(2_000).startsWith("i".repeat(100) + "\n\n");
    }

    @Test
    void aMistakeOfOursIsNotCalledBusy() throws Exception {
        set("ai.speaking_practice_enabled", "true");
        doThrow(new AiGatewayException("NOT_CONFIGURED", "x")).when(gateway).gradeSpeaking(any(), any());
        grade(anna, ket, UUID.randomUUID()).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        doThrow(new AiGatewayException("INVALID_REQUEST", "x")).when(gateway).gradeSpeaking(any(), any());
        grade(anna, ket, UUID.randomUUID()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SPEECH_RECORD_AGAIN"));
        assertThat(balance()).isEqualTo(40);
    }

    private static String talk(String rubric, String taskType, String prompt, String extra) {
        return "{\"rubric\":\"" + rubric + "\",\"taskType\":\"" + taskType + "\",\"prompt\":[" + prompt + "],\"prepSeconds\":0,\"talkSeconds\":30" + extra + "}";
    }

    /** wav 16 bit, 8000 Hz, mono, {@code seconds} giây. */
    private static byte[] wav(int seconds) {
        int data = 16_000 * seconds;
        ByteBuffer b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + data).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(8_000).putInt(16_000)
                .putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(data);
        return b.array();
    }

    private UUID image() throws Exception {
        return UUID.fromString(body(mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "dog.png", "image/png", com.moovpark.moovapp.testsupport.TestImages.png(8, 8)))
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isCreated())).get("id").asText());
    }

    private ResultActions state(StudentFixtures.Browser by, String center, UUID activityId) throws Exception {
        return mvc.perform(get("/api/student/courses/" + course + "/activities/" + activityId + "/speaking-grade").header("X-Forwarded-Host", host(center)).cookie(by.cookies()));
    }

    private ResultActions grade(StudentFixtures.Browser by, UUID activityId, UUID requestId) throws Exception {
        return send(by, activityId, requestId, wav(1), "&durationMs=1000&language=vi");
    }

    private ResultActions send(StudentFixtures.Browser by, UUID activityId, UUID requestId, byte[] audio, String query) throws Exception {
        String url = "/api/student/courses/" + course + "/activities/" + activityId + "/speaking-grade?requestId=" + requestId + query;
        return mvc.perform(multipart(url).file(new MockMultipartFile("audio", "speech.wav", "audio/wav", audio)).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()));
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
        defaults.put("ai.speaking_practice_enabled", "false");
        defaults.put("ai.speaking_practice_ielts_toeic_enabled", "false");
        defaults.put("ai.cost_speaking_toeic", "12");
        defaults.put("ai.cost_speaking_cambridge", "8");
        defaults.put("ai.cost_speaking_ielts", "12");
        defaults.put("ai.free_speaking_per_code", "1");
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

    private UUID activity(String contentJson) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", "TALK");
        request.put("title", "Câu nói");
        request.put("content", json.readTree(contentJson));
        staff(post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lesson);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
