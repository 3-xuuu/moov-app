package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.ListeningScripts;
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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bài nghe (V177): âm thanh AI trả bằng gói Giọng đọc AI, chặn xuất bản khi thiếu file, không lộ lời băng cho học sinh, bản dịch và lượt nghe của đề thi. */
@SpringBootTest
@AutoConfigureMockMvc
class ListeningIT {

    private static final String AUDIO = "/api/admin/ai/listening-audio";
    /** Lời băng mẫu: chuỗi riêng để dò xem có lọt ra đường nào của học sinh không. */
    private static final String SECRET_LINE = "Zebra crossing secret line.";
    private static final String SECRET_EXPLANATION = "Vi giai thich bi mat.";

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
    Cookie owner;
    Cookie teacher;
    Cookie ownerB;
    StudentFixtures.Browser anna;
    UUID course;
    UUID module;
    UUID lesson;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        reset(gateway);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        fixtures.addMember(centerA, fixtures.createStaff("owner-a@example.com", "NONE"), "OWNER", "ACTIVE");
        fixtures.addMember(centerA, fixtures.createStaff("teacher-a@example.com", "NONE"), "TEACHER", "ACTIVE");
        fixtures.addMember(centerB, fixtures.createStaff("owner-b@example.com", "NONE"), "OWNER", "ACTIVE");
        owner = fixtures.login("owner-a@example.com");
        teacher = fixtures.login("teacher-a@example.com");
        ownerB = fixtures.login("owner-b@example.com");
        jdbc.update("UPDATE centers SET credit_balance = 100");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        course = UUID.fromString(body(staff(post("/api/admin/courses"), owner, Map.of("title", "Nghe", "teachingLanguage", "en")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(staff(post(courses("/modules")), owner, Map.of("title", "Chương 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = lesson("Bài nghe 1", "STANDARD");
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, course);
    }

    @AfterEach
    void cleanUp() {
        resetSettings();
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Tiền ───────────────────────────────────────────────────────────────────

    @Test
    void theDefaultVoicePriceKeepsTheVoiceCostUnderTenPercent() {
        int charsPerCredit = jdbc.queryForObject("SELECT (value #>> '{}')::int FROM platform_settings WHERE key = 'read_aloud.chars_per_credit'", Integer.class);
        // Giọng Google khoảng 0,78đ một ký tự, một code 25.000đ.
        assertThat(charsPerCredit * 0.78).isLessThanOrEqualTo(25_000 * 0.10);
    }

    @Test
    void theOwnerPaysOnceTheSameScriptIsReusedAndTeachersOnlySpendLeftoverCharacters() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'read_aloud.chars_per_credit'");
        String text = "Hai con mèo và một cá ạ.";
        int chars = text.length();
        staff(get(AUDIO + "/quote?chars=" + chars), teacher, null).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.credits").value(3))
                .andExpect(jsonPath("$.canPay").value(false)).andExpect(jsonPath("$.centerCredits").doesNotExist());
        staff(get(AUDIO + "/quote?chars=" + chars), owner, null).andExpect(status().isOk()).andExpect(jsonPath("$.centerCredits").value(100)).andExpect(jsonPath("$.canPay").value(true));

        create(teacher, "a", UUID.randomUUID(), text, 3).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OWNER_REQUIRED")).andExpect(jsonPath("$.details.credits").value(3));
        create(owner, "a", UUID.randomUUID(), text, 0).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("READ_ALOUD_NEEDS_PAYMENT")).andExpect(jsonPath("$.details.leftoverChars").value(0));
        verify(gateway, never()).synthesizeLines(any(), any(), anyString(), anyInt(), anyInt());

        UUID request = UUID.randomUUID();
        JsonNode made = body(create(owner, "a", request, text, 3).andExpect(status().isOk()));
        assertThat(made.get("creditsUsed").asInt()).isEqualTo(3);
        assertThat(made.get("chars").asInt()).isEqualTo(chars);
        assertThat(made.get("leftoverChars").asInt()).isEqualTo(30 - chars);
        assertThat(made.get("reused").asBoolean()).isFalse();
        assertThat(made.get("url").asText()).isNotBlank();
        assertThat(made.get("scriptHash").asText()).isEqualTo(ListeningScripts.hash(List.of(new ListeningScripts.Line("female", text))));
        assertThat(balance()).isEqualTo(97);
        assertThat(jdbc.queryForMap("SELECT source, kind FROM media_assets")).containsEntry("source", "AI").containsEntry("kind", "AUDIO");
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, ref_type FROM credit_ledger")).containsEntry("entry_type", "AI_VOICE").containsEntry("delta", -3).containsEntry("ref_type", "listening_audio_order");

        // Gửi lại cùng mã: y kết quả cũ. Mã mới, lời băng y hệt: dùng lại file, không tính tiền.
        assertThat(body(create(owner, "a", request, text, 3).andExpect(status().isOk())).get("mediaId")).isEqualTo(made.get("mediaId"));
        JsonNode again = body(create(teacher, "a", UUID.randomUUID(), "  " + text + " ", 0).andExpect(status().isOk()));
        assertThat(again.get("reused").asBoolean()).isTrue();
        assertThat(again.get("creditsUsed").asInt()).isZero();
        assertThat(again.get("mediaId")).isEqualTo(made.get("mediaId"));
        create(owner, "a", request, "Một lời khác.", 3).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        verify(gateway, times(1)).synthesizeLines(any(), any(), anyString(), anyInt(), anyInt());
        assertThat(balance()).isEqualTo(97);

        // Ký tự dư 6: giáo viên tạo được đoạn 6 ký tự, không mất code.
        JsonNode small = body(create(teacher, "a", UUID.randomUUID(), "Con bò", 0).andExpect(status().isOk()));
        assertThat(small.get("creditsUsed").asInt()).isZero();
        assertThat(small.get("leftoverChars").asInt()).isZero();
        assertThat(balance()).isEqualTo(97);
    }

    @Test
    void aFailedReadingCostsNothingAndTheSameRequestCanBeRetried() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'read_aloud.chars_per_credit'");
        jdbc.update("INSERT INTO read_aloud_balances (center_id, leftover_chars) VALUES (?, 4)", centerA);
        UUID request = UUID.randomUUID();
        for (String text : List.of("This will fail now", "This is notaudio")) {
            create(owner, "a", request, text, 5).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("AI_FAILED"));
            assertThat(balance()).isEqualTo(100);
            assertThat(leftover()).isEqualTo(4);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM listening_audio_orders WHERE status = 'REFUNDED' AND request_id IS NULL", Long.class)).isEqualTo(2);
        create(owner, "a", request, "Good words", 5).andExpect(status().isOk()).andExpect(jsonPath("$.creditsUsed").value(1));
        assertThat(balance()).isEqualTo(99);

        // Đơn bỏ dở (api chết giữa chừng) được hoàn ở lần hỏi giá sau.
        jdbc.update("UPDATE listening_audio_orders SET status = 'PENDING', settled_at = NULL, created_at = now() - interval '11 minutes' WHERE status = 'DONE'");
        staff(get(AUDIO + "/quote?chars=1"), owner, null).andExpect(status().isOk());
        assertThat(balance()).isEqualTo(100);

        jdbc.update("UPDATE centers SET credit_balance = 0 WHERE id = ?", centerA);
        create(owner, "a", UUID.randomUUID(), "Another long sentence here", 50).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_CREDIT"));
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'read_aloud.enabled'");
        create(owner, "a", UUID.randomUUID(), "Ab", 1).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("READ_ALOUD_OFF"));
    }

    @Test
    void anotherCenterNeitherReusesNorUsesTheFile() throws Exception {
        String text = "Good morning.";
        JsonNode a = body(create(owner, "a", UUID.randomUUID(), text, 1).andExpect(status().isOk()));
        JsonNode b = body(create(ownerB, "b", UUID.randomUUID(), text, 1).andExpect(status().isOk()));
        assertThat(b.get("reused").asBoolean()).isFalse();
        assertThat(b.get("mediaId")).isNotEqualTo(a.get("mediaId"));
        create(owner, "b", UUID.randomUUID(), text, 1).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        staff(get(AUDIO + "/quote?chars=5"), "b", owner, null).andExpect(status().isForbidden());

        UUID courseB = UUID.fromString(body(staff(post("/api/admin/courses"), "b", ownerB, Map.of("title", "B", "teachingLanguage", "en")).andExpect(status().isCreated())).get("id").asText());
        UUID moduleB = UUID.fromString(body(staff(post("/api/admin/courses/" + courseB + "/modules"), "b", ownerB, Map.of("title", "C")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID lessonB = UUID.fromString(body(staff(post("/api/admin/courses/" + courseB + "/modules/" + moduleB + "/lessons"), "b", ownerB, Map.of("title", "L", "kind", "STANDARD"))
                .andExpect(status().isCreated())).at("/modules/0/lessons/0/id").asText());
        staff(post("/api/admin/courses/" + courseB + "/lessons/" + lessonB + "/activities"), "b", ownerB,
                Map.of("type", "LISTENING", "title", "Nghe", "content", content(text, UUID.fromString(a.get("mediaId").asText()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
    }

    // ── Xuất bản, học sinh ────────────────────────────────────────────────────

    @Test
    void aLessonWithoutAudioCannotBePublishedAndStudentsNeverSeeTheScriptBeforeSubmitting() throws Exception {
        UUID activity = activity(lesson, content(SECRET_LINE, null));
        staff(post(courses("/publish")), owner, Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LISTENING_AUDIO_MISSING"))
                .andExpect(jsonPath("$.details.lessons[0].lessonId").value(lesson.toString())).andExpect(jsonPath("$.details.lessons[0].title").value("Bài nghe 1"));
        UUID media = audio(SECRET_LINE);
        update(activity, content(SECRET_LINE, media));
        publish();

        String lessonText = student(get("/api/student/courses/" + course + "/lessons/" + lesson)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(lessonText).doesNotContain("Zebra", "secret", SECRET_EXPLANATION, "audioScriptHash", "script", "correct", "\"answers\"");
        JsonNode content = json.readTree(lessonText).at("/activities/0/content");
        assertThat(content.get("audioUrl").asText()).isNotBlank();
        assertThat(content.get("maxPlays").asInt()).isEqualTo(2);
        assertThat(content.at("/questions").size()).isEqualTo(2);
        assertThat(student(get("/api/student/courses/" + course)).andReturn().getResponse().getContentAsString()).doesNotContain("Zebra", SECRET_EXPLANATION);
        student(get("/api/student/courses/" + course + "/lessons/" + lesson + "/review")).andExpect(status().isOk()).andExpect(jsonPath("$.activities[0].attempted").value(false)).andExpect(jsonPath("$.activities[0].feedback").isEmpty());

        JsonNode result = body(student(post("/api/student/courses/" + course + "/activities/" + activity + "/attempts"),
                Map.of("clientAttemptId", UUID.randomUUID(), "answer", Map.of("answers", Map.of("q1", Map.of("optionIds", List.of("b")), "q2", Map.of("text", "wrong"))))).andExpect(status().isOk()));
        assertThat(result.get("fraction").asDouble()).isEqualTo(0.5);
        assertThat(result.at("/feedback/script/0/text").asText()).isEqualTo(SECRET_LINE);
        assertThat(result.at("/feedback/script/0/speaker").asText()).isEqualTo("Mai");
        assertThat(result.at("/feedback/explanation").asText()).isEqualTo(SECRET_EXPLANATION);
        assertThat(result.at("/feedback/audioUrl").asText()).isNotBlank();
        student(get("/api/student/courses/" + course + "/lessons/" + lesson + "/review")).andExpect(jsonPath("$.activities[0].feedback.script[0].text").value(SECRET_LINE))
                .andExpect(jsonPath("$.activities[0].feedback.audioUrl").isNotEmpty()).andExpect(jsonPath("$.activities[0].feedback.audioMediaId").doesNotExist());
        // URL ký không được lưu: DB chỉ có id file.
        assertThat(jdbc.queryForObject("SELECT string_agg(result::text, ' ') FROM activity_attempts", String.class)).contains("audioMediaId").doesNotContain("audioUrl", "sig=");
    }

    @Test
    void theScriptRulesAreChecked() throws Exception {
        Map<String, Object> sameVoice = content("One.", null);
        sameVoice.put("script", List.of(line("l1", "A", "female", "One."), line("l2", "B", "female", "Two.")));
        Map<String, Object> twoVoices = content("One.", null);
        twoVoices.put("script", List.of(line("l1", "A", "female", "One."), line("l2", "A", "male", "Two.")));
        Map<String, Object> three = content("One.", null);
        three.put("script", List.of(line("l1", "A", "female", "One."), line("l2", "B", "male", "Two."), line("l3", "C", "male", "Three.")));
        Map<String, Object> tooLong = content("a".repeat(1501), null);
        Map<String, Object> plays = content("One.", null);
        plays.put("maxPlays", 4);
        for (Map<String, Object> bad : List.of(sameVoice, twoVoices, three, tooLong, plays)) {
            staff(post(courses("/lessons/" + lesson + "/activities")), owner, Map.of("type", "LISTENING", "title", "Nghe", "content", bad)).andExpect(status().isBadRequest());
        }
        // Giáo viên tải file riêng: lời băng được để trống.
        Map<String, Object> noScript = content("One.", null);
        noScript.put("script", List.of());
        activity(lesson, noScript);
    }

    @Test
    void aTranslationKeepsTheAudioOnlyWhileItsScriptMatches() throws Exception {
        UUID media = audio(SECRET_LINE);
        UUID activity = activity(lesson, content(SECRET_LINE, media));
        staff(post(courses("/languages")), owner, Map.of("language", "vi")).andExpect(status().isCreated());

        // Lời băng giữ nguyên, bỏ trống file: dùng file của bài gốc.
        staff(put(courses("/activities/" + activity + "/texts/vi")), owner, Map.of("title", "Nghe", "content", content(SECRET_LINE, null))).andExpect(status().isOk());
        assertThat(variant(activity).get("audioMediaId").asText()).isEqualTo(media.toString());

        // Dịch lời băng mà còn trỏ file gốc: bỏ file, bản dịch đó chưa vào bản xuất bản.
        staff(put(courses("/activities/" + activity + "/texts/vi")), owner, Map.of("title", "Nghe", "content", content("Loi bang tieng Viet.", media))).andExpect(status().isOk());
        assertThat(variant(activity).get("audioMediaId").isNull()).isTrue();
        publish();
        String snapshot = jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ? ORDER BY version DESC LIMIT 1", String.class, course);
        assertThat(snapshot).doesNotContain("Loi bang tieng Viet.");

        // Bản dịch có file riêng: vào bản xuất bản và em nghe được file đó.
        UUID own = audio("Loi bang tieng Viet.");
        staff(put(courses("/activities/" + activity + "/texts/vi")), owner, Map.of("title", "Nghe", "content", content("Loi bang tieng Viet.", own))).andExpect(status().isOk());
        publish();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_version_media WHERE media_id = ?", Long.class, own)).isEqualTo(1);
        JsonNode vi = body(student(get("/api/student/courses/" + course + "/lessons/" + lesson + "?language=vi")).andExpect(status().isOk()));
        assertThat(vi.at("/activities/0/content/audioUrl").asText()).isNotBlank();
        assertThat(vi.toString()).doesNotContain("Loi bang", "Zebra");
    }

    @Test
    void translatingTheCourseNeverSendsTheScriptHashAndLeavesTheAudioEmpty() throws Exception {
        assertThat(StudioJobService.TRANSLATE_TYPES).contains("LISTENING");
        JsonNode source = json.valueToTree(content(SECRET_LINE, UUID.randomUUID()));
        ((com.fasterxml.jackson.databind.node.ObjectNode) source).remove("audioScriptHash");
        JsonNode translated = gateway.translateActivity(UUID.randomUUID(), "vi", "en", "LISTENING", "Nghe", source).content();
        assertThat(translated.get("audioMediaId").isNull()).isTrue();
    }

    // ── Đề thi ─────────────────────────────────────────────────────────────────

    @Test
    void theServerCountsListeningPlaysInExamsAndAReloadCannotAddPlays() throws Exception {
        activity(lesson, content("Lesson words.", audio("Lesson words.")));
        UUID exam = lesson("Đề nghe", "EXAM");
        UUID limited = activity(exam, content(SECRET_LINE, audio(SECRET_LINE)));
        Map<String, Object> free = content("Free words.", audio("Free words."));
        free.put("maxPlays", 0);
        UUID unlimited = activity(exam, free);
        publish();
        String started = student(post("/api/student/courses/" + course + "/lessons/" + exam + "/exam/start")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(started).doesNotContain("Zebra", SECRET_EXPLANATION, "audioScriptHash", "script");
        JsonNode state = json.readTree(started);
        UUID attempt = UUID.fromString(state.get("attemptId").asText());
        assertThat(state.at("/plays/" + limited).asInt(-1)).isZero();
        assertThat(state.at("/plays").has(unlimited.toString())).isFalse();

        UUID first = UUID.randomUUID();
        play(attempt, limited, first, true).andExpect(status().isOk()).andExpect(jsonPath("$.used").value(0)).andExpect(jsonPath("$.max").value(2));
        // Tải lại ngay (rớt mạng): chưa mất lượt.
        assertThat(examState(attempt).at("/plays/" + limited).asInt()).isZero();
        play(attempt, limited, first, false).andExpect(jsonPath("$.used").value(1));
        play(attempt, limited, first, false).andExpect(jsonPath("$.used").value(1));
        play(attempt, limited, first, true).andExpect(jsonPath("$.used").value(1));

        // Lượt mở quá 60 giây mà không báo nghe hết: tính một lượt khi tải lại. Mở lượt mới không dời giờ.
        play(attempt, limited, UUID.randomUUID(), true).andExpect(jsonPath("$.used").value(1));
        ageOpenPlay(attempt, limited);
        play(attempt, limited, UUID.randomUUID(), true).andExpect(jsonPath("$.used").value(2));
        assertThat(examState(attempt).at("/plays/" + limited).asInt()).isEqualTo(2);
        play(attempt, limited, UUID.randomUUID(), false).andExpect(jsonPath("$.used").value(2));
        play(attempt, unlimited, UUID.randomUUID(), false).andExpect(jsonPath("$.used").value(0)).andExpect(jsonPath("$.max").value(0));
        play(attempt, UUID.randomUUID(), UUID.randomUUID(), false).andExpect(status().isNotFound());

        JsonNode submitted = body(student(post("/api/student/exams/" + attempt + "/submit")).andExpect(status().isOk()));
        // Đề không đặt luật: xem được đáp án, kể cả bài chưa trả lời cũng nghe lại được.
        for (JsonNode state1 : List.of(submitted, examState(attempt))) {
            assertThat(state1.at("/result/activities/0/feedback/script/0/text").asText()).isEqualTo(SECRET_LINE);
            assertThat(state1.at("/result/activities/0/feedback/audioUrl").asText()).isNotBlank();
            assertThat(state1.toString()).doesNotContain("audioMediaId");
        }
        assertThat(jdbc.queryForObject("SELECT result::text FROM exam_attempts WHERE id = ?", String.class, attempt)).doesNotContain("audioUrl", "sig=");
        play(attempt, limited, UUID.randomUUID(), false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_SUBMITTED"));
    }

    @Test
    void anExamThatHidesAnswersHidesTheScriptAndTheAudioInItsResult() throws Exception {
        activity(lesson, content("Lesson words.", audio("Lesson words.")));
        UUID exam = lesson("Đề giấu đáp án", "EXAM");
        UUID listening = activity(exam, content(SECRET_LINE, audio(SECRET_LINE)));
        staff(put(courses("/lessons/" + exam + "/exam-config")), owner, Map.of("sections", List.of(), "scoreScale", "NONE",
                "rules", Map.of("passScore", 70, "waitHours", 0, "requiresMock", false, "showAnswers", "NEVER"))).andExpect(status().isOk());
        publish();
        JsonNode started = body(student(post("/api/student/courses/" + course + "/lessons/" + exam + "/exam/start")).andExpect(status().isOk()));
        UUID attempt = UUID.fromString(started.get("attemptId").asText());
        // Mỗi GET khi đang thi ký URL mới.
        String first = started.at("/sections/0/activities/0/content/audioUrl").asText();
        Thread.sleep(1_100);
        assertThat(examState(attempt).at("/sections/0/activities/0/content/audioUrl").asText()).isNotEqualTo(first);
        student(put("/api/student/exams/" + attempt + "/answers/" + listening), Map.of("answer", Map.of("answers", Map.of("q1", Map.of("optionIds", List.of("b")))))).andExpect(status().isNoContent());

        String submitted = student(post("/api/student/exams/" + attempt + "/submit")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (String text : List.of(submitted, examState(attempt).toString())) {
            assertThat(text).doesNotContain("Zebra", "audioUrl", "audioMediaId", SECRET_EXPLANATION, "\"feedback\"");
        }
    }

    @Test
    void theListeningUrlOfALongExamLivesUntilTheAttemptEndsAndOtherUrlsKeepOneHour() throws Exception {
        activity(lesson, content("Lesson words.", audio("Lesson words.")));
        UUID exam = lesson("Đề dài", "EXAM");
        activity(exam, content(SECRET_LINE, audio(SECRET_LINE)));
        jdbc.update("UPDATE lessons SET time_limit_minutes = 200 WHERE id = ?", exam);
        publish();
        JsonNode started = body(student(post("/api/student/courses/" + course + "/lessons/" + exam + "/exam/start")).andExpect(status().isOk()));
        long deadline = java.time.Instant.parse(started.get("deadlineAt").asText()).getEpochSecond();
        assertThat(expiry(started.at("/sections/0/activities/0/content/audioUrl").asText())).isGreaterThanOrEqualTo(deadline);
        assertThat(expiry(examState(UUID.fromString(started.get("attemptId").asText())).at("/sections/0/activities/0/content/audioUrl").asText())).isGreaterThanOrEqualTo(deadline);
        // Bài học thường vẫn 1 giờ.
        String lessonUrl = body(student(get("/api/student/courses/" + course + "/lessons/" + this.lesson)).andExpect(status().isOk())).at("/activities/0/content/audioUrl").asText();
        assertThat(expiry(lessonUrl)).isLessThan(deadline);
    }

    private static long expiry(String url) {
        return Long.parseLong(url.substring(url.indexOf("exp=") + 4, url.indexOf('&')));
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private void ageOpenPlay(UUID attempt, UUID activity) {
        jdbc.update("UPDATE exam_attempts SET listening_plays = jsonb_set(listening_plays, ARRAY[?, 'since'], to_jsonb(to_char((now() - interval '61 seconds') AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"'))) WHERE id = ?",
                activity.toString(), attempt);
    }

    private ResultActions play(UUID attempt, UUID activity, UUID playId, boolean started) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("playId", playId);
        if (started) {
            request.put("started", true);
        }
        return student(post("/api/student/exams/" + attempt + "/plays/" + activity), request);
    }

    private JsonNode examState(UUID attempt) throws Exception {
        return body(student(get("/api/student/exams/" + attempt)).andExpect(status().isOk()));
    }

    private ResultActions student(MockHttpServletRequestBuilder request) throws Exception {
        return student(request, null);
    }

    private ResultActions student(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder built = request.header("X-Forwarded-Host", host("a")).header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies());
        return mvc.perform(body == null ? built : built.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, Object body) throws Exception {
        return staff(request, "a", by, body);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        MockHttpServletRequestBuilder built = request.header("X-Forwarded-Host", host(suffix)).header("Origin", StaffFixtures.ORIGIN).cookie(by);
        return mvc.perform(body == null ? built : built.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions create(Cookie by, String suffix, UUID request, String text, int accepted) throws Exception {
        return staff(post(AUDIO), suffix, by, Map.of("requestId", request, "language", "en", "lines", List.of(Map.of("voice", "female", "text", text)), "acceptedCredits", accepted));
    }

    private UUID audio(String text) throws Exception {
        clearInvocations(gateway);
        return UUID.fromString(body(create(owner, "a", UUID.randomUUID(), text, 100).andExpect(status().isOk())).get("mediaId").asText());
    }

    private static Map<String, Object> line(String id, String speaker, String voice, String text) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("id", id);
        line.put("speaker", speaker);
        line.put("voice", voice);
        line.put("text", text);
        return line;
    }

    private Map<String, Object> content(String text, UUID media) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("script", List.of(line("l1", "Mai", "female", text)));
        content.put("audioMediaId", media);
        content.put("maxPlays", 2);
        content.put("questions", List.of(
                Map.of("id", "q1", "kind", "MCQ", "prompt", "Which one?", "options", List.of(Map.of("id", "a", "text", "A", "correct", false), Map.of("id", "b", "text", "B", "correct", true))),
                Map.of("id", "q2", "kind", "FILL", "prompt", "The word is ___.", "answers", List.of("zz"))));
        content.put("explanation", SECRET_EXPLANATION);
        content.put("audioScriptHash", media == null ? null : ListeningScripts.hash(List.of(new ListeningScripts.Line("female", text))));
        return content;
    }

    private UUID lesson(String title, String kind) throws Exception {
        staff(post(courses("/modules/" + module + "/lessons")), owner, Map.of("title", title, "kind", kind)).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? AND title = ?", UUID.class, module, title);
    }

    private UUID activity(UUID lessonId, Map<String, Object> content) throws Exception {
        staff(post(courses("/lessons/" + lessonId + "/activities")), owner, Map.of("type", "LISTENING", "title", "Nghe", "content", content)).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private void update(UUID activity, Map<String, Object> content) throws Exception {
        staff(put(courses("/activities/" + activity)), owner, Map.of("type", "LISTENING", "title", "Nghe", "content", content)).andExpect(status().isOk());
    }

    private JsonNode variant(UUID activity) throws Exception {
        return json.readTree(jdbc.queryForObject("SELECT content::text FROM activity_texts WHERE activity_id = ? AND lang = 'vi'", String.class, activity));
    }

    private void publish() throws Exception {
        staff(post(courses("/publish")), owner, Map.of()).andExpect(status().isOk());
    }

    private String courses(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private int balance() {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA);
    }

    private long leftover() {
        return jdbc.queryForObject("SELECT leftover_chars FROM read_aloud_balances WHERE center_id = ?", Long.class, centerA);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key IN ('ai.enabled', 'read_aloud.enabled')");
        jdbc.update("UPDATE platform_settings SET value = '3000' WHERE key = 'read_aloud.chars_per_credit'");
        jdbc.update("DELETE FROM rate_limits");
    }
}
