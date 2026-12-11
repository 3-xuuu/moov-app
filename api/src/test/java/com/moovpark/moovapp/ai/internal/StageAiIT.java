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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proxy đọc to và dịch cho Sân khấu Khối và Xưởng App (K9): công tắc (mặc định tắt), khoá còn hạn, phụ huynh, lọc chữ trẻ em, trần theo phút, ngày và IP (tách khỏi hạn mức gợi ý), hoàn lượt khi AI
 * lỗi, không dữ liệu cá nhân nào tới cổng AI, không ghi nhật ký AI hay trừ credit, và tách theo trung tâm A/B. Cổng AI là {@code FakeAiGateway} bọc spy.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StageAiIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    StudentFixtures.Browser anna;
    UUID course;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        reset(gateway);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        Cookie ownerA = fixtures.login("owner-a@example.com");
        course = UUID.fromString(json.readTree(mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Phim hoạt hình\"}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, course);
        jdbc.update("DELETE FROM rate_limits");
    }

    @AfterEach
    void cleanUp() {
        resetSettings();
        TestDb.resetStaffAndCenters(jdbc);
    }

    private void on() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key IN ('ai.stage_speech_enabled', 'ai.stage_translate_enabled')");
    }

    // ── Công tắc ───────────────────────────────────────────────────────────────

    @Test
    void bothFeaturesAreOffUntilMoovTurnsThemOnAndNothingReachesTheGateway() throws Exception {
        aiStatus("a").andExpect(status().isOk()).andExpect(jsonPath("$.speechEnabled").value(false)).andExpect(jsonPath("$.translateEnabled").value(false)).andExpect(jsonPath("$.parentAllowed").value(true))
                .andExpect(jsonPath("$.maxChars").value(200)).andExpect(jsonPath("$.perMinute").value(12)).andExpect(jsonPath("$.languages.length()").value(5));
        translate("a", "Hello", "vi", null).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("STAGE_AI_UNAVAILABLE"));
        speech("a", "Hello", "en", null).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("STAGE_AI_UNAVAILABLE"));
        verify(gateway, never()).translateTexts(any(), anyString(), any());
        verify(gateway, never()).synthesizeSpeech(any(), anyString(), anyString(), any());
        // Công tắc tổng cũng tắt được từng tính năng; mỗi tính năng có công tắc riêng.
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.stage_translate_enabled'");
        aiStatus("a").andExpect(jsonPath("$.translateEnabled").value(true)).andExpect(jsonPath("$.speechEnabled").value(false));
        translate("a", "Hello", "vi", null).andExpect(status().isOk());
        speech("a", "Hello", "en", null).andExpect(status().isServiceUnavailable());
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        aiStatus("a").andExpect(jsonPath("$.translateEnabled").value(false));
        translate("a", "Hello", "vi", null).andExpect(status().isServiceUnavailable());
    }

    @Test
    void aSignedOutVisitorGetsNothing() throws Exception {
        on();
        mvc.perform(post("/api/student/stage/translate").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Hi\",\"language\":\"vi\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/student/stage/ai-status").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        verify(gateway, never()).translateTexts(any(), anyString(), any());
    }

    // ── Dịch và đọc ────────────────────────────────────────────────────────────

    @Test
    void translatingAndSpeakingReturnTheTextAndAnAudioFileWithoutCreditOrAnAiLog() throws Exception {
        on();
        long wallet = jdbc.queryForObject("SELECT count(*) FROM ai_credit_ledger", Long.class);
        translate("a", "  Hello\nmy friend  ", "vi", null).andExpect(status().isOk()).andExpect(jsonPath("$.text").value("[vi] Hello my friend")).andExpect(jsonPath("$.language").value("vi"));
        // Mã vùng được rút gọn về ngôn ngữ chính.
        translate("a", "Xin chào", "EN-us", null).andExpect(status().isOk()).andExpect(jsonPath("$.text").value("[en] Xin chào")).andExpect(jsonPath("$.language").value("en"));
        byte[] audio = speech("a", "Xin chào các bạn", "vi", null).andExpect(status().isOk()).andExpect(header().string("Content-Type", "audio/wav")).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff")).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(audio, 0, 4)).isEqualTo("RIFF");
        // Miễn phí cho em và không đi qua nhật ký AI của phụ huynh.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_requests", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_credit_ledger", Long.class)).isEqualTo(wallet);
        // Không bị giờ nghỉ của gợi ý: hai lượt liền nhau (ai.cooldown_seconds = 5) vẫn qua, và không ăn bộ đếm gợi ý.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE limit_key LIKE 'ai-cd:%' OR limit_key LIKE 'ai-day:%'", Long.class)).isZero();
    }

    @Test
    void aFakeEngineAnswerThatIsNotAudioOrFailsIsABadGatewayAndNeverReachesTheStudent() throws Exception {
        on();
        speech("a", "this is notaudio", "en", null).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("STAGE_AI_FAILED"));
        speech("a", "this will fail", "en", null).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("STAGE_AI_FAILED"));
        translate("a", "this will fail", "vi", null).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("STAGE_AI_FAILED"));
    }

    // ── Cổng: khoá còn hạn, phụ huynh, trung tâm ───────────────────────────────

    @Test
    void anExpiredEnrollmentAndAParentWhoSwitchedAiOffAreRefusedBeforeAnyCall() throws Exception {
        on();
        jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, false)", anna.studentId());
        aiStatus("a").andExpect(jsonPath("$.parentAllowed").value(false));
        translate("a", "Hello", "vi", null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));
        speech("a", "Hello", "en", null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));
        jdbc.update("UPDATE student_parent_settings SET ai_enabled = true WHERE student_id = ?", anna.studentId());
        translate("a", "Hello", "vi", null).andExpect(status().isOk());
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 minute'");
        translate("a", "Hello", "vi", null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        verify(gateway, times(1)).translateTexts(any(), anyString(), any());
        verify(gateway, never()).synthesizeSpeech(any(), anyString(), anyString(), any());
    }

    @Test
    void anotherCenterSeesNoEnrollmentOfTheStudentAndTheCapsAreCountedPerStudent() throws Exception {
        on();
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'stage_ai.per_minute'");
        // Ở trung tâm B em không có khoá nào: bị từ chối, không gọi AI, và không ăn lượt của em ở A.
        translate("b", "Hello", "vi", null).andExpect(status().is4xxClientError());
        translate("a", "Hello", "vi", null).andExpect(status().isOk());
        translate("a", "Hello", "vi", null).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("STAGE_AI_RATE_LIMITED"));
        verify(gateway, times(1)).translateTexts(any(), anyString(), any());
        // Bộ đếm theo HỌC SINH, chung mọi trung tâm (V114): khoá chỉ có id học sinh.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE limit_key LIKE 'stage-ai-min:%'", Long.class)).isEqualTo(1);
    }

    // ── Lọc chữ ────────────────────────────────────────────────────────────────

    @Test
    void textThatCouldCarryAContactOrIsTooLongOrEmptyIsRefusedBeforeAnyLimitOrCall() throws Exception {
        on();
        for (String bad : List.of("Gọi cho mình số 0912345678 nhé", "gửi mail a@b.com", "vào https://evil.example", "xem bit.ly/abc", "kết bạn discord.gg/abc")) {
            translate("a", bad, "vi", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_TEXT_NOT_ALLOWED"));
            speech("a", bad, "vi", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_TEXT_NOT_ALLOWED"));
        }
        translate("a", "a".repeat(201), "vi", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_TEXT_TOO_LONG"));
        translate("a", "   \n ", "vi", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_TEXT_INVALID"));
        translate("a", "!!! ???", "vi", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_TEXT_NOT_ALLOWED"));
        translate("a", "hello‮world", "vi", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_TEXT_NOT_ALLOWED"));
        translate("a", "Hello", "xx", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_LANGUAGE_INVALID"));
        translate("a", "Hello", "", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_LANGUAGE_INVALID"));
        // Trần đọc từ setting, không hằng số.
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'stage_ai.max_chars'");
        translate("a", "a".repeat(21), "vi", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_TEXT_TOO_LONG"));
        jdbc.update("UPDATE platform_settings SET value = '\"vi,en\"' WHERE key = 'stage_ai.languages'");
        translate("a", "Hello", "ja", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_LANGUAGE_INVALID"));
        verify(gateway, never()).translateTexts(any(), anyString(), any());
        verify(gateway, never()).synthesizeSpeech(any(), anyString(), anyString(), any());
        // Lượt sai đầu vào không tốn hạn mức.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE limit_key LIKE 'stage-ai%'", Long.class)).isZero();
    }

    // ── Hạn mức ────────────────────────────────────────────────────────────────

    @Test
    void theMinuteAndDayCapsAreSettingsAndAFailedCallGivesTheTurnBack() throws Exception {
        on();
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'stage_ai.per_minute'");
        translate("a", "One", "vi", null).andExpect(status().isOk());
        speech("a", "Two", "vi", null).andExpect(status().isOk());
        translate("a", "Three", "vi", null).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("STAGE_AI_RATE_LIMITED"));
        speech("a", "Three", "vi", null).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("STAGE_AI_RATE_LIMITED"));

        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'stage_ai.per_minute'");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'stage_ai.per_day'");
        translate("a", "One", "vi", null).andExpect(status().isOk());
        translate("a", "Two", "vi", null).andExpect(status().isOk());
        translate("a", "Three", "vi", null).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("STAGE_AI_DAILY_CAP"));
        // Lượt bị chặn bởi trần ngày trả lại lượt của phút (không ăn hạn mức phút).
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'stage_ai.per_day'");
        translate("a", "Three", "vi", null).andExpect(status().isOk());

        // AI lỗi: lượt của em được trả lại (per_day = 1 mà vẫn dịch được sau một lượt lỗi).
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'stage_ai.per_day'");
        translate("a", "this will fail", "vi", null).andExpect(status().isBadGateway());
        translate("a", "Fine", "vi", null).andExpect(status().isOk());
        translate("a", "Again", "vi", null).andExpect(status().isTooManyRequests());
    }

    @Test
    void theIpCapIsItsOwnCounterKeyedByAKeyedHashAndNeverBlocksTheHintGate() throws Exception {
        on();
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'stage_ai.ip_per_minute'");
        translate("a", "One", "vi", "203.0.113.9").andExpect(status().isOk());
        translate("a", "Two", "vi", "203.0.113.9").andExpect(status().isOk());
        translate("a", "Three", "vi", "203.0.113.9").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("STAGE_AI_IP_LIMITED"));
        translate("a", "Three", "vi", "198.51.100.7").andExpect(status().isOk());
        // Không ghi khoá IP của gợi ý (ai_ip_blocks) và khoá hạn mức không chứa IP rõ hay SHA-256 trần của nó.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_ip_blocks", Long.class)).isZero();
        String plainSha = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest("203.0.113.9".getBytes()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE limit_key LIKE '%203.0.113.9%' OR limit_key LIKE '%' || ? || '%'", Long.class, plainSha)).isZero();
    }

    @Test
    void anUpstreamErrorIsMappedToAClearCodeAndTheTurnIsGivenBack() throws Exception {
        on();
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'stage_ai.per_minute'");
        doThrow(new AiGatewayException("LANGUAGE_NOT_SUPPORTED", "x")).when(gateway).translateTexts(any(), anyString(), any());
        translate("a", "Hello", "ja", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAGE_LANGUAGE_INVALID"));
        doThrow(new AiGatewayException("NO_CREDIT", "x")).when(gateway).translateTexts(any(), anyString(), any());
        translate("a", "Hello", "vi", null).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("STAGE_AI_UNAVAILABLE"));
        doThrow(new AiGatewayException("UPSTREAM_ERROR", "x")).when(gateway).translateTexts(any(), anyString(), any());
        translate("a", "Hello", "vi", null).andExpect(status().isBadGateway());
        reset(gateway);
        // per_minute = 1 và ba lượt lỗi liền không làm hết lượt của em.
        translate("a", "Hello", "vi", null).andExpect(status().isOk());
    }

    // ── Không dữ liệu cá nhân ──────────────────────────────────────────────────

    @Test
    void onlyTheFilteredTextTheLanguageAndAnOpaqueRequestIdReachTheGateway() throws Exception {
        on();
        translate("a", "Hello my friend", "vi", "203.0.113.9").andExpect(status().isOk());
        speech("a", "Xin chào", "vi", "203.0.113.9").andExpect(status().isOk());
        ArgumentCaptor<UUID> translateId = ArgumentCaptor.forClass(UUID.class);
        ArgumentCaptor<List<AiGateway.TextItem>> items = ArgumentCaptor.forClass(List.class);
        verify(gateway).translateTexts(translateId.capture(), anyString(), items.capture());
        ArgumentCaptor<UUID> speechId = ArgumentCaptor.forClass(UUID.class);
        ArgumentCaptor<String> speechText = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<AiGateway.SpeechOptions> options = ArgumentCaptor.forClass(AiGateway.SpeechOptions.class);
        verify(gateway).synthesizeSpeech(speechId.capture(), speechText.capture(), anyString(), options.capture());
        String everything = items.getValue() + " " + speechText.getValue() + " " + options.getValue();
        for (String secret : List.of(anna.studentId().toString(), centerA.toString(), "student1@example.com", "center-a", "203.0.113.9", course.toString())) {
            assertThat(everything).as("không gửi " + secret).doesNotContain(secret);
        }
        assertThat(items.getValue()).hasSize(1);
        assertThat(items.getValue().getFirst().text()).isEqualTo("Hello my friend");
        // requestId là uuid ngẫu nhiên của lượt: không phải id em, trung tâm hay khoá.
        assertThat(List.of(translateId.getValue(), speechId.getValue())).doesNotContain(anna.studentId(), centerA, course).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_requests", Long.class)).isZero();
    }

    // ── Dùng chung ─────────────────────────────────────────────────────────────

    private ResultActions aiStatus(String suffix) throws Exception {
        return mvc.perform(get("/api/student/stage/ai-status").header("X-Forwarded-Host", host(suffix)).cookie(anna.cookies()));
    }

    private ResultActions translate(String suffix, String text, String language, String ip) throws Exception {
        return call("/api/student/stage/translate", suffix, text, language, ip);
    }

    private ResultActions speech(String suffix, String text, String language, String ip) throws Exception {
        return call("/api/student/stage/speech", suffix, text, language, ip);
    }

    private ResultActions call(String path, String suffix, String text, String language, String ip) throws Exception {
        var request = post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("text", text, "language", language)));
        if (ip != null) {
            request.header("X-Client-IP", ip);
        }
        return mvc.perform(request);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key IN ('ai.stage_speech_enabled', 'ai.stage_translate_enabled')");
        jdbc.update("UPDATE platform_settings SET value = '12' WHERE key = 'stage_ai.per_minute'");
        jdbc.update("UPDATE platform_settings SET value = '150' WHERE key = 'stage_ai.per_day'");
        jdbc.update("UPDATE platform_settings SET value = '120' WHERE key = 'stage_ai.ip_per_minute'");
        jdbc.update("UPDATE platform_settings SET value = '200' WHERE key = 'stage_ai.max_chars'");
        jdbc.update("UPDATE platform_settings SET value = '\"vi,en,ja,ko,zh\"' WHERE key = 'stage_ai.languages'");
        jdbc.update("DELETE FROM student_parent_settings");
        jdbc.update("DELETE FROM rate_limits");
    }
}
