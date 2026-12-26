package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.CodeFixtures;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tra từ / dịch chữ em bôi đen (V152): lượt miễn phí, lượt trả tiền, trần ngày, gửi lại, hoàn khi lỗi, không giữ chữ em chọn. */
@SpringBootTest
@AutoConfigureMockMvc
class LookupIT {

    private static final Map<String, String> DEFAULTS = Map.of("ai.enabled", "false", "ai.lookup_enabled", "false", "ai.lookup_free_daily", "30", "ai.lookup_daily_cap", "100", "ai.lookup_speech_daily_cap", "100", "ai.cost_lookup", "1",
            "ai.cooldown_seconds", "5", "ai.daily_cap", "50", "ai.ip_max_per_minute", "120", "ai.lookup_ip_max_per_minute", "600");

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
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    StudentFixtures.Browser anna;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        DEFAULTS.forEach(this::set);
        // Giờ nghỉ và trần ngày chung để RẤT chặt: tra từ không được dính vào chúng.
        set("ai.enabled", "true");
        set("ai.lookup_enabled", "true");
        set("ai.cooldown_seconds", "3600");
        set("ai.daily_cap", "1");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        UUID teacher = fixtures.createStaff("teacher@example.com", "NONE");
        enrol(centerA, teacher);
        enrol(centerB, teacher);
        // Một mã trả tiền: tổng 250 lượt miễn phí, đủ rộng để các test ở đây chỉ chạm trần ngày của tra từ.
        CodeFixtures.activated(jdbc, anna.studentId(), centerA, jdbc.queryForObject("SELECT id FROM courses WHERE center_id = ?", UUID.class, centerA), 250);
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 5, 5_000L, UUID.randomUUID()));
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        DEFAULTS.forEach(this::set);
    }

    @Test
    void freeLookupsRunBackToBackAndReturnTheContractShape() throws Exception {
        lookup("a", UUID.randomUUID(), "beautiful", "word", false).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("word")).andExpect(jsonPath("$.sourceLanguage").value("en"))
                .andExpect(jsonPath("$.word.headword").value("beautiful")).andExpect(jsonPath("$.word.phoneticSystem").value("ipa")).andExpect(jsonPath("$.word.senses[0].partOfSpeech").value("adjective"))
                .andExpect(jsonPath("$.translation").doesNotExist()).andExpect(jsonPath("$.paid").value(false)).andExpect(jsonPath("$.freeLeft").value(29)).andExpect(jsonPath("$.usedToday").value(1))
                .andExpect(jsonPath("$.balance").value(5));
        // Ngay sau đó: không giờ nghỉ, không dính ai.daily_cap = 1.
        lookup("a", UUID.randomUUID(), "I like cats.", "text", false).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("text")).andExpect(jsonPath("$.translation").value("[vi] I like cats."))
                .andExpect(jsonPath("$.freeLeft").value(28));
        aiStatus().andExpect(jsonPath("$.lookupEnabled").value(true)).andExpect(jsonPath("$.lookupFreeDaily").value(30)).andExpect(jsonPath("$.lookupFreeLeft").value(28)).andExpect(jsonPath("$.lookupCost").value(1))
                .andExpect(jsonPath("$.lookupDailyCap").value(100));
    }

    @Test
    void afterTheFreeOnesTheStudentMustAgreeToPayAndTheDailyCapIsHard() throws Exception {
        used(centerA, 20);
        used(centerB, 10); // đếm chung mọi trung tâm
        UUID request = UUID.randomUUID();
        lookup("a", request, "cat", "word", false).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("LOOKUP_NEEDS_PAYMENT")).andExpect(jsonPath("$.details.cost").value(1))
                .andExpect(jsonPath("$.details.balance").value(5)).andExpect(jsonPath("$.details.freeDaily").value(30));
        verify(gateway, never()).lookup(any(), any());
        assertThat(count("request_id = '" + request + "'")).isZero();

        // Em đồng ý: cùng mã vẫn dùng được vì lượt trước chưa được ghi.
        lookup("a", request, "cat", "word", true).andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true)).andExpect(jsonPath("$.freeLeft").value(0)).andExpect(jsonPath("$.usedToday").value(31))
                .andExpect(jsonPath("$.balance").value(4));

        used(centerA, 69);
        lookup("a", UUID.randomUUID(), "cat", "word", true).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("LOOKUP_DAILY_CAP")).andExpect(jsonPath("$.details.dailyCap").value(100));
        assertThat(wallets.balance(anna.studentId())).isEqualTo(4);
    }

    @Test
    void payingWithoutEnoughDiamondsIsRefusedBeforeTheAiIsCalled() throws Exception {
        set("ai.lookup_free_daily", "0");
        set("ai.cost_lookup", "6");
        lookup("a", UUID.randomUUID(), "cat", "word", true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AI_CREDIT_INSUFFICIENT"));
        verify(gateway, never()).lookup(any(), any());
        assertThat(wallets.balance(anna.studentId())).isEqualTo(5);
    }

    @Test
    void aFailedLookupIsRefundedAndNotCounted() throws Exception {
        lookup("a", UUID.randomUUID(), "fake-fail", "word", false).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("AI_FAILED"));
        aiStatus().andExpect(jsonPath("$.lookupFreeLeft").value(30));

        set("ai.lookup_free_daily", "0");
        lookup("a", UUID.randomUUID(), "fake-fail", "word", true).andExpect(status().isBadGateway());
        assertThat(wallets.balance(anna.studentId())).isEqualTo(5);
        assertThat(count("feature = 'LOOKUP' AND status = 'FAILED' AND refunded")).isEqualTo(1);
    }

    @Test
    void resendingTheSameRequestNeitherCountsNorChargesTwice() throws Exception {
        set("ai.lookup_free_daily", "0");
        UUID request = UUID.randomUUID();
        JsonNode first = body(lookup("a", request, "cat", "word", true).andExpect(status().isOk()));
        assertThat(body(lookup("a", request, "cat", "word", true).andExpect(status().isOk()))).isEqualTo(first);
        verify(gateway, times(1)).lookup(any(), any());
        assertThat(wallets.balance(anna.studentId())).isEqualTo(4);
        lookup("a", request, "a different text", "text", true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_ID_REUSED"));
    }

    @Test
    void twoLookupsAtOnceCannotShareTheLastFreeOne() throws Exception {
        used(centerA, 29);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Integer>> results = java.util.stream.IntStream.range(0, 4).mapToObj(i -> pool.submit(() -> {
                start.await();
                return lookup(i % 2 == 0 ? "a" : "b", UUID.randomUUID(), "cat", "word", false).andReturn().getResponse().getStatus();
            })).toList();
            start.countDown();
            List<Integer> codes = new java.util.ArrayList<>();
            for (Future<Integer> result : results) {
                codes.add(result.get());
            }
            assertThat(codes).containsExactlyInAnyOrder(200, 402, 402, 402);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void theSelectedTextNeverReachesTheParentLogAndIsWipedAfterAFewMinutes() throws Exception {
        UUID request = UUID.randomUUID();
        lookup("a", request, "beautiful", "word", false).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT summary FROM ai_requests WHERE request_id = ?", String.class, request)).isEqualTo("Tra từ/dịch");

        maintenance.runOnce();
        lookup("a", request, "beautiful", "word", false).andExpect(status().isOk());
        jdbc.update("UPDATE ai_requests SET finished_at = now() - interval '11 minutes' WHERE request_id = ?", request);
        maintenance.runOnce();
        JsonNode kept = json.readTree(jdbc.queryForObject("SELECT result::text FROM ai_requests WHERE request_id = ?", String.class, request));
        assertThat(kept).isEqualTo(json.readTree("{\"mode\":\"word\",\"targetLanguage\":\"vi\",\"chars\":9,\"paid\":false}"));
        lookup("a", request, "beautiful", "word", false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOOKUP_EXPIRED"));
        aiStatus().andExpect(jsonPath("$.lookupFreeLeft").value(29));
    }

    @Test
    void switchesParentsAndBadInputStopTheLookup() throws Exception {
        for (String text : List.of("123", "!!!", "😀")) {
            lookup("a", UUID.randomUUID(), text, "text", false).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        lookup("a", UUID.randomUUID(), "a".repeat(2_001), "text", false).andExpect(status().isBadRequest());
        lookup("a", UUID.randomUUID(), "cat", "sentence", false).andExpect(status().isBadRequest());

        jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, false) ON CONFLICT (student_id) DO UPDATE SET ai_enabled = false", anna.studentId());
        lookup("a", UUID.randomUUID(), "cat", "word", false).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));
        aiStatus().andExpect(jsonPath("$.lookupEnabled").value(false));
        jdbc.update("UPDATE student_parent_settings SET ai_enabled = true WHERE student_id = ?", anna.studentId());

        set("ai.lookup_enabled", "false");
        lookup("a", UUID.randomUUID(), "cat", "word", false).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        aiStatus().andExpect(jsonPath("$.lookupEnabled").value(false));
        verify(gateway, never()).lookup(any(), any());
    }

    @Test
    void onlyStudentsWithAnActiveCourseCanLookUp() throws Exception {
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour' WHERE center_id = ?", centerA);
        lookup("a", UUID.randomUUID(), "cat", "word", false).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        verify(gateway, never()).lookup(any(), any());
        lookup("b", UUID.randomUUID(), "cat", "word", false).andExpect(status().isOk());
    }

    @Test
    void aPriceAboveTheOneTheStudentAcceptedIsAskedAgain() throws Exception {
        set("ai.lookup_free_daily", "0");
        set("ai.cost_lookup", "3");
        UUID request = UUID.randomUUID();
        lookup("a", request, "cat", "word", true, 1).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("LOOKUP_NEEDS_PAYMENT")).andExpect(jsonPath("$.details.cost").value(3));
        assertThat(wallets.balance(anna.studentId())).isEqualTo(5);
        lookup("a", request, "cat", "word", true, 3).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(2));
    }

    @Test
    void textAlreadyInTheTargetLanguageCostsNoDiamonds() throws Exception {
        set("ai.lookup_free_daily", "0");
        doReturn(new AiGateway.LookupResult("same_language", "vi", "con mèo", null, null, "vi")).when(gateway).lookup(any(), any());
        UUID request = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            lookup("a", request, "con mèo", "text", true, 1).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("same_language")).andExpect(jsonPath("$.paid").value(false))
                    .andExpect(jsonPath("$.usedToday").value(1)).andExpect(jsonPath("$.balance").value(5));
        }
        assertThat(count("feature = 'LOOKUP' AND status = 'DONE' AND refunded")).isEqualTo(1);
    }

    @Test
    void textAlreadyInTheTargetLanguageIsTranslatedToTheFallbackAsOneOrdinaryLookup() throws Exception {
        set("ai.lookup_free_daily", "0");
        Map<String, Object> body = new HashMap<>(Map.of("requestId", UUID.randomUUID(), "text", "I like cats.", "mode", "text", "targetLanguage", "en", "fallbackLanguage", "vi", "allowPaid", true));
        for (int i = 0; i < 2; i++) {
            send("a", "/api/student/ai/lookup", body).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("text")).andExpect(jsonPath("$.translation").value("[vi] I like cats."))
                    .andExpect(jsonPath("$.targetLanguage").value("vi")).andExpect(jsonPath("$.paid").value(true)).andExpect(jsonPath("$.usedToday").value(1)).andExpect(jsonPath("$.balance").value(4));
        }
        lookup("a", UUID.randomUUID(), "I like cats.", "text", true).andExpect(status().isOk()).andExpect(jsonPath("$.targetLanguage").value("vi"));
        body.putAll(Map.of("requestId", UUID.randomUUID(), "fallbackLanguage", "xx"));
        send("a", "/api/student/ai/lookup", body).andExpect(status().isBadRequest());
    }

    @Test
    void listeningReturnsTheAudioForFreeAndKeepsNoText() throws Exception {
        byte[] audio = speak("a", "beautiful", "en").andExpect(status().isOk()).andExpect(header().string("Content-Type", "audio/wav")).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(SpeechFiles.sniff(audio)).isEqualTo("audio/wav");
        verify(gateway).synthesizeSpeech(any(), eq("beautiful"), eq("en"), eq(AiGateway.SpeechOptions.DEFAULT));
        // Chỉ một dòng đếm lượt: không chữ, không Kim cương.
        assertThat(jdbc.queryForList("SELECT feature || '|' || coalesce(summary, '-') || '|' || result::text || '|' || credits || '|' || free_turns FROM ai_requests", String.class))
                .containsExactly("LOOKUP_SPEECH|-|{}|0|1");
        aiStatus().andExpect(jsonPath("$.lookupFreeLeft").value(30)).andExpect(jsonPath("$.balance").value(5));
    }

    @Test
    void listeningHasItsOwnDailyCapSharedByAllCentersAndFailuresDoNotCount() throws Exception {
        set("ai.lookup_speech_daily_cap", "2");
        for (String broken : List.of("please fail", "notaudio")) {
            speak("a", broken, "en").andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("AI_FAILED"));
        }
        speak("a", "cat", "en").andExpect(status().isOk());
        speak("b", "cat", "en").andExpect(status().isOk());
        speak("a", "cat", "en").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("LOOKUP_SPEECH_DAILY_CAP")).andExpect(jsonPath("$.details.dailyCap").value(2));
        // Lượt bị từ chối không bị đếm, và lượt nghe không ăn vào lượt tra.
        set("ai.lookup_speech_daily_cap", "3");
        speak("a", "cat", "en").andExpect(status().isOk());
        lookup("a", UUID.randomUUID(), "cat", "word", false).andExpect(status().isOk()).andExpect(jsonPath("$.usedToday").value(1));
    }

    @Test
    void listeningObeysTheSameSwitchesAndRefusesWhatItCannotRead() throws Exception {
        speak("a", "a".repeat(41), "en").andExpect(status().isBadRequest());
        speak("a", "Hallo", "de").andExpect(status().isBadRequest());
        speak("a", "?!", "en").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        jdbc.update("INSERT INTO student_parent_settings (student_id, ai_enabled) VALUES (?, false) ON CONFLICT (student_id) DO UPDATE SET ai_enabled = false", anna.studentId());
        speak("a", "cat", "en").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AI_NOT_ALLOWED"));
        jdbc.update("UPDATE student_parent_settings SET ai_enabled = true WHERE student_id = ?", anna.studentId());

        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour' WHERE center_id = ?", centerA);
        speak("a", "cat", "en").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));

        set("ai.lookup_enabled", "false");
        speak("b", "cat", "en").andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        mvc.perform(post("/api/student/ai/lookup/speak").header("X-Forwarded-Host", host("a")).header("Origin", StaffFixtures.ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"cat\",\"language\":\"en\"}")).andExpect(status().isUnauthorized());
        verify(gateway, never()).synthesizeSpeech(any(), any(), any(), any());
    }

    @Test
    void aBusyClassroomDoesNotBlockTheOtherAiFeatures() throws Exception {
        set("ai.ip_max_per_minute", "1");
        set("ai.lookup_ip_max_per_minute", "5");
        for (int i = 0; i < 5; i++) {
            lookup("a", UUID.randomUUID(), "cat", "word", false).andExpect(status().isOk());
        }
        lookup("a", UUID.randomUUID(), "cat", "word", false).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_IP_BLOCKED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_ip_blocks", Long.class)).isZero();
    }

    private void enrol(UUID center, UUID teacher) {
        UUID course = jdbc.queryForObject("INSERT INTO courses (center_id, title, created_by) VALUES (?, 'Movers', ?) RETURNING id", UUID.class, center, teacher);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), center, course);
    }

    private ResultActions lookup(String suffix, UUID requestId, String text, String mode, boolean allowPaid) throws Exception {
        return lookup(suffix, requestId, text, mode, allowPaid, null);
    }

    private ResultActions lookup(String suffix, UUID requestId, String text, String mode, boolean allowPaid, Integer acceptedCost) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("requestId", requestId, "text", text, "mode", mode, "targetLanguage", "vi", "allowPaid", allowPaid));
        body.put("acceptedCost", acceptedCost);
        return send(suffix, "/api/student/ai/lookup", body);
    }

    private ResultActions speak(String suffix, String text, String language) throws Exception {
        return send(suffix, "/api/student/ai/lookup/speak", Map.of("text", text, "language", language));
    }

    private ResultActions send(String suffix, String path, Map<String, Object> body) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions aiStatus() throws Exception {
        return mvc.perform(get("/api/student/ai/status").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk());
    }

    private void used(UUID center, int times) {
        jdbc.update("INSERT INTO ai_requests (request_id, student_id, center_id, feature, status, credits, result, finished_at) SELECT gen_random_uuid(), ?, ?, 'LOOKUP', 'DONE', 0, '{}', now() FROM generate_series(1, ?)",
                anna.studentId(), center, times);
    }

    private long count(String where) {
        return jdbc.queryForObject("SELECT count(*) FROM ai_requests WHERE " + where, Long.class);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void set(String key, String value) {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }
}
