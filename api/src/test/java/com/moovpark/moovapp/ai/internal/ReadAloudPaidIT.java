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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Giọng đọc AI trả bằng credit của trung tâm (V147): bật theo khoá, báo giá, xác nhận, kết toán, ký tự dư, đổi giọng. Phần dựng audio và phát ở {@link ReadAloudIT}. */
@SpringBootTest
@AutoConfigureMockMvc
class ReadAloudPaidIT {

    private static final String BASE = "/api/admin/ai/read-aloud/courses/";
    /** 24 ký tự; giá trong test là 10 ký tự một credit (đặt thẳng vào DB, dưới sàn của SettingValidator, để số nhỏ dễ đọc). */
    private static final String TEXT = "Hai con mèo và một cá ạ.";
    private static final int CHARS = TEXT.length();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    StudioJobProcessor processor;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    Cookie owner;
    Cookie teacher;
    Cookie ownerB;
    StudentFixtures.Browser anna;
    UUID course;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'read_aloud.chars_per_credit'");
        reset(gateway);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        fixtures.addMember(centerA, fixtures.createStaff("owner-a@example.com", "NONE"), "OWNER", "ACTIVE");
        fixtures.addMember(centerA, fixtures.createStaff("teacher-a@example.com", "NONE"), "TEACHER", "ACTIVE");
        fixtures.addMember(centerB, fixtures.createStaff("owner-b@example.com", "NONE"), "OWNER", "ACTIVE");
        owner = fixtures.login("owner-a@example.com");
        teacher = fixtures.login("teacher-a@example.com");
        ownerB = fixtures.login("owner-b@example.com");
        jdbc.update("UPDATE centers SET credit_balance = 100");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        course = createCourse("Toán lớp 3", TEXT);
    }

    @AfterEach
    void cleanUp() {
        resetSettings();
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Bật, báo giá, trả tiền ─────────────────────────────────────────────────

    @Test
    void anOrdinaryCourseSpeaksOnlyAfterTheOwnerTurnsItOnAndTheConfirmedPriceIsExactlyWhatIsCharged() throws Exception {
        assertThat(prompt(course).has("speak")).as("chưa bật: khoá thường y như trước").isFalse();
        JsonNode off = state(owner);
        assertThat(off.get("enabled").asBoolean()).isFalse();
        assertThat(off.get("missing").isNull()).isTrue();
        assertThat(off.at("/languages/0/chars").asInt()).as("chủ trung tâm thấy cỡ khoá trước khi bật").isEqualTo(CHARS);

        JsonNode on = enable(course);
        // 24 ký tự, 10 ký tự một credit: 3 credit, dư 6.
        assertThat(on.at("/missing/chars").asInt()).isEqualTo(24);
        assertThat(on.at("/missing/credits").asInt()).isEqualTo(3);
        assertThat(on.at("/missing/leftoverAfter").asInt()).isEqualTo(6);
        assertThat(on.get("balance").asInt()).isEqualTo(100);
        assertThat(count("SELECT count(*) FROM ai_studio_jobs")).as("bật không tạo gì, không mất phí").isZero();
        assertThat(balance()).isEqualTo(100);
        // Bật có tác dụng ngay với bản đã xuất bản; khoá thường không tự đọc, chưa có audio thì máy đọc thay. Khoá không thành "có thay đổi chưa xuất bản".
        assertThat(prompt(course).get("speak").asBoolean()).isTrue();
        assertThat(prompt(course).has("autoplay")).isFalse();
        assertThat(prompt(course).has("audioUrl")).isFalse();

        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        assertThat(balance()).isEqualTo(97);
        assertThat(leftover()).as("phần làm tròn chỉ cộng khi đơn xong").isZero();
        runJobs();
        verify(gateway).synthesizeSpeech(any(), eq(TEXT), eq("en"), argThat(options -> "en-US-Chirp3-HD-Aoede".equals(options.voice())));
        assertThat(prompt(course).get("audioUrl").asText()).startsWith("/api/public/read-aloud/");
        assertThat(jdbc.queryForObject("SELECT voice FROM media_assets WHERE source = 'TTS'", String.class)).isEqualTo("en-US-Chirp3-HD-Aoede");

        JsonNode done = state(owner);
        assertThat(done.get("missing").isNull()).isTrue();
        assertThat(done.get("leftoverChars").asInt()).isEqualTo(6);
        assertThat(done.at("/lastOrder/status").asText()).isEqualTo("DONE");
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, balance_after, ref_type FROM credit_ledger"))
                .containsEntry("entry_type", "AI_VOICE").containsEntry("delta", -3).containsEntry("balance_after", 97).containsEntry("ref_type", "read_aloud_order");
        // Màn Ví hiện được dòng mới: tên khoá và người xác nhận.
        staff(get("/api/admin/wallet/ledger?type=AI_VOICE"), owner, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("AI_VOICE")).andExpect(jsonPath("$.items[0].courseTitle").value("Toán lớp 3")).andExpect(jsonPath("$.items[0].actorName").isNotEmpty());
    }

    @Test
    void aRepeatedConfirmationChargesOnceAndAStalePriceOrAnEmptyWalletChargesNothing() throws Exception {
        enable(course);
        UUID other = createCourse("Khoá khác", "Một câu hoàn toàn khác.");
        enable(other);
        confirm(course, owner, UUID.randomUUID(), 2, false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("READ_ALOUD_PRICE_CHANGED")).andExpect(jsonPath("$.details.credits").value(3));
        jdbc.update("UPDATE centers SET credit_balance = 2 WHERE id = ?", centerA);
        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_CREDIT"));
        assertThat(count("SELECT count(*) FROM read_aloud_orders") + count("SELECT count(*) FROM ai_studio_jobs") + count("SELECT count(*) FROM credit_ledger")).as("từ chối thì không để lại gì").isZero();

        jdbc.update("UPDATE centers SET credit_balance = 100 WHERE id = ?", centerA);
        UUID request = UUID.randomUUID();
        confirm(course, owner, request, 3, false).andExpect(status().isAccepted());
        confirm(course, owner, request, 3, false).andExpect(status().isAccepted());
        confirm(other, owner, request, 3, false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("READ_ALOUD_IN_PROGRESS"));
        runJobs();
        confirm(course, owner, request, 3, false).andExpect(status().isAccepted());
        confirm(course, owner, UUID.randomUUID(), 0, false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("READ_ALOUD_NOTHING_TO_DO"));
        assertThat(balance()).isEqualTo(97);
        assertThat(count("SELECT count(*) FROM read_aloud_orders")).isEqualTo(1);
    }

    @Test
    void parallelConfirmationsNeverChargeTwiceNorOverdrawTheWallet() throws Exception {
        enable(course);
        UUID other = createCourse("Khoá khác", TEXT.replace("mèo", "chó"));
        enable(other);
        jdbc.update("UPDATE centers SET credit_balance = 5 WHERE id = ?", centerA);
        UUID request = UUID.randomUUID();
        // Bốn lần bấm cùng một yêu cầu, và khoá khác xác nhận cùng lúc: số dư chỉ đủ một khoá.
        List<Callable<Integer>> calls = List.of(call(course, request), call(course, request), call(course, request), call(course, request), call(other, UUID.randomUUID()));
        try (var pool = Executors.newFixedThreadPool(calls.size())) {
            for (var result : pool.invokeAll(calls)) {
                assertThat(result.get()).isIn(202, 409);
            }
        }
        assertThat(balance()).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM credit_ledger")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM read_aloud_orders")).isEqualTo(1);
    }

    private Callable<Integer> call(UUID courseId, UUID request) {
        return () -> confirm(courseId, owner, request, 3, false).andReturn().getResponse().getStatus();
    }

    // ── Kết toán ───────────────────────────────────────────────────────────────

    @Test
    void aRunThatCreatesNothingRefundsTheCreditsAndTheLeftoverItUsed() throws Exception {
        jdbc.update("INSERT INTO read_aloud_balances (center_id, leftover_chars) VALUES (?, 4)", centerA);
        doThrow(new AiGatewayException("VOICE_NOT_FOUND", "Giả lập sai tên giọng")).when(gateway).synthesizeSpeech(any(), anyString(), anyString(), any());
        enable(course);
        confirm(course, owner, UUID.randomUUID(), 2, false).andExpect(status().isAccepted());
        assertThat(balance()).isEqualTo(98);
        assertThat(leftover()).isZero();
        runJobs();
        assertThat(balance()).isEqualTo(100);
        assertThat(leftover()).isEqualTo(4);
        JsonNode state = state(owner);
        assertThat(state.get("errorCode").asText()).isEqualTo("VOICE_NOT_FOUND");
        assertThat(state.at("/lastOrder/status").asText()).isEqualTo("REFUNDED");
        assertThat(state.at("/lastOrder/creditsRefunded").asInt()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT delta FROM credit_ledger ORDER BY id", Integer.class)).containsExactly(-2, 2);
        runJobs();
        assertThat(balance()).as("kết toán lại không hoàn lần hai").isEqualTo(100);
    }

    @Test
    void aPartlyFailedRunReturnsTheUnusedCharactersAndTheTeacherFinishesItWithoutNewCredits() throws Exception {
        UUID mixed = createCourse("Lẫn", "Em nghe notaudio nhé.||" + TEXT);
        enable(mixed);
        // 21 + 24 = 45 ký tự: 5 credit, làm tròn dư 5. Chữ hỏng 21 ký tự trả lại: dư 26.
        confirm(mixed, owner, UUID.randomUUID(), 5, false).andExpect(status().isAccepted());
        runJobs();
        assertThat(balance()).isEqualTo(95);
        assertThat(leftover()).isEqualTo(26);
        JsonNode state = state(mixed, teacher);
        assertThat(state.at("/lastOrder/charsCreated").asInt()).isEqualTo(24);
        assertThat(state.at("/missing/credits").asInt()).isZero();
        staff(post(BASE + mixed), teacher, null).andExpect(status().isAccepted());
        runJobs();
        assertThat(balance()).isEqualTo(95);
        assertThat(leftover()).as("lại hỏng: trả lại nguyên phần đã dùng").isEqualTo(26);
    }

    @Test
    void aCancelledOrLostJobIsSettledToo() throws Exception {
        enable(course);
        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        UUID job = jdbc.queryForObject("SELECT id FROM ai_studio_jobs", UUID.class);
        staff(post("/api/admin/ai/jobs/" + job + "/cancel"), owner, null).andExpect(status().is2xxSuccessful());
        runJobs();
        assertThat(balance()).isEqualTo(100);

        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        jdbc.update("DELETE FROM ai_studio_jobs");
        runJobs();
        assertThat(balance()).as("job bị dọn mất: vẫn hoàn").isEqualTo(100);
        assertThat(count("SELECT count(*) FROM read_aloud_orders WHERE status = 'REFUNDED'")).isEqualTo(2);
    }

    @Test
    void anOutageStopsTheRunAfterThreeFailuresInsteadOfCallingForEveryText() throws Exception {
        UUID big = createCourse("Nhiều đoạn", "Đoạn một.||Đoạn hai.||Đoạn ba.||Đoạn bốn.||Đoạn năm.||Đoạn sáu.");
        doThrow(new AiGatewayException("TIMEOUT", "Giả lập quá giờ")).when(gateway).synthesizeSpeech(any(), anyString(), anyString(), any());
        JsonNode quoted = enable(big);
        confirm(big, owner, UUID.randomUUID(), quoted.at("/missing/credits").asInt(), false).andExpect(status().isAccepted());
        runJobs();
        verify(gateway, times(3)).synthesizeSpeech(any(), anyString(), anyString(), any());
        assertThat(jdbc.queryForObject("SELECT status FROM ai_studio_jobs", String.class)).as("hẹn thử lại, chưa hỏng hẳn").isEqualTo("PENDING");
        // Dịch vụ sống lại: lần thử sau làm đủ cả sáu đoạn.
        reset(gateway);
        jdbc.update("UPDATE ai_studio_jobs SET next_attempt_at = now()");
        runJobs();
        assertThat(state(big, owner).get("voiced").asInt()).isEqualTo(6);
        assertThat(state(big, owner).at("/lastOrder/status").asText()).isEqualTo("DONE");
    }

    @Test
    void audioSavedJustBeforeACrashStillCountsForItsOrder() throws Exception {
        enable(course);
        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        runJobs();
        // Dựng lại đúng lúc api chết: audio đã lưu, job mới ghi "sắp gửi" chứ chưa ghi "đã dựng", đơn chưa kết toán.
        String ref = jdbc.queryForObject("SELECT source_ref FROM media_assets WHERE source = 'TTS'", String.class);
        jdbc.update("UPDATE read_aloud_orders SET status = 'PENDING', settled_at = NULL, chars_created = 0, credits_refunded = 0, leftover_returned = 0");
        jdbc.update("UPDATE ai_studio_jobs SET status = 'PENDING', finished_at = NULL, next_attempt_at = now(), result = jsonb_build_object('pending', ?::text, 'chars', 24)", ref);
        runJobs();
        assertThat(state(owner).at("/lastOrder/status").asText()).isEqualTo("DONE");
        assertThat(state(owner).at("/lastOrder/charsCreated").asInt()).isEqualTo(CHARS);
        assertThat(balance()).as("audio đã có thì không hoàn credit").isEqualTo(97);
    }

    @Test
    void textWithABlockNameCodeIsLeftToTheDeviceAndNotPriced() throws Exception {
        UUID blocks = createCourse("Khối", "Kéo khối {{block:motion_movesteps}} vào.||" + TEXT);
        JsonNode state = enable(blocks);
        assertThat(state.get("texts").asInt()).isEqualTo(1);
        assertThat(state.at("/missing/chars").asInt()).isEqualTo(CHARS);
    }

    // ── Xuất bản lại ───────────────────────────────────────────────────────────

    @Test
    void republishingNeverChargesNewTextComesFromTheLeftoverOrWaitsForTheOwner() throws Exception {
        enable(course);
        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        runJobs();
        assertThat(leftover()).isEqualTo(6);
        // 5 ký tự: nằm trong phần dư nên tự tạo.
        addText(course, "Tốt!!");
        publish(course);
        runJobs();
        assertThat(leftover()).isEqualTo(1);
        assertThat(balance()).isEqualTo(97);
        assertThat(state(owner).get("missing").isNull()).isTrue();
        // Vượt phần dư: không tự tạo, Studio báo giá.
        addText(course, "Mười hai kí.");
        publish(course);
        runJobs();
        assertThat(balance()).isEqualTo(97);
        JsonNode state = state(owner);
        assertThat(state.at("/missing/chars").asInt()).isEqualTo(12);
        assertThat(state.at("/missing/leftoverUsed").asInt()).isEqualTo(1);
        assertThat(state.at("/missing/credits").asInt()).isEqualTo(2);
    }

    @Test
    void aVersionPublishedWhileTheJobWaitsIsFilledFromTheLeftoverAfterTheOrderIsSettled() throws Exception {
        enable(course);
        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        addText(course, "Tốt!!");
        publish(course);
        assertThat(count("SELECT count(*) FROM ai_studio_jobs")).as("job đang giữ chỗ").isEqualTo(1);
        runJobs();
        assertThat(count("SELECT count(*) FROM media_assets WHERE source = 'TTS'")).isEqualTo(2);
        assertThat(balance()).isEqualTo(97);
        assertThat(leftover()).isEqualTo(1);
    }

    // ── Đổi giọng ──────────────────────────────────────────────────────────────

    @Test
    void renewingReplacesOnlyOldVoicesAndKeepsTheOldFileWhenTheNewOneFails() throws Exception {
        enable(course);
        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        runJobs();
        assertThat(state(owner).get("renewal").isNull()).as("đang là giọng hiện tại").isTrue();
        // Audio dựng trước V147 không có tên giọng.
        jdbc.update("UPDATE media_assets SET voice = NULL WHERE source = 'TTS'");
        UUID old = jdbc.queryForObject("SELECT id FROM media_assets WHERE source = 'TTS'", UUID.class);
        JsonNode state = state(owner);
        assertThat(state.get("missing").isNull()).as("giọng cũ vẫn dùng được, không tính là thiếu").isTrue();
        assertThat(state.at("/renewal/chars").asInt()).isEqualTo(24);
        int price = state.at("/renewal/credits").asInt();
        assertThat(price).isEqualTo(2);

        doThrow(new AiGatewayException("VOICE_NOT_FOUND", "Giả lập")).when(gateway).synthesizeSpeech(any(), anyString(), anyString(), any());
        confirm(course, owner, UUID.randomUUID(), price, true).andExpect(status().isAccepted());
        runJobs();
        assertThat(prompt(course).get("audioUrl").asText()).endsWith(old.toString());

        reset(gateway);
        confirm(course, owner, UUID.randomUUID(), price, true).andExpect(status().isAccepted());
        runJobs();
        assertThat(count("SELECT count(*) FROM media_assets WHERE source = 'TTS'")).isEqualTo(1);
        assertThat(prompt(course).get("audioUrl").asText()).doesNotContain(old.toString());
        assertThat(jdbc.queryForObject("SELECT voice FROM media_assets WHERE source = 'TTS'", String.class)).isEqualTo("en-US-Chirp3-HD-Aoede");
        assertThat(balance()).isEqualTo(95);
    }

    // ── Quyền, trung tâm A và B, phạm vi ──────────────────────────────────────

    @Test
    void aTeacherSeesThePriceButCannotEnableNorSpendCreditsByAnyRoute() throws Exception {
        staff(put(BASE + course + "/settings"), teacher, Map.of("enabled", true, "languages", List.of("en"))).andExpect(status().isForbidden());
        enable(course);
        JsonNode state = state(teacher);
        assertThat(state.at("/missing/credits").asInt()).isEqualTo(3);
        assertThat(state.get("balance").isNull()).as("số dư chỉ chủ trung tâm thấy").isTrue();
        confirm(course, teacher, UUID.randomUUID(), 3, false).andExpect(status().isForbidden());
        staff(post(BASE + course), teacher, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("READ_ALOUD_PAYMENT_REQUIRED"));
        runJobs();
        assertThat(balance()).isEqualTo(100);
        verify(gateway, never()).synthesizeSpeech(any(), anyString(), anyString(), any());
    }

    @Test
    void centerBCannotSeeEnableOrPayForACourseOfCenterA() throws Exception {
        enable(course);
        staff(get(BASE + course), "b", ownerB, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        staff(put(BASE + course + "/settings"), "b", ownerB, Map.of("enabled", false, "languages", List.of())).andExpect(status().isNotFound());
        staff(post(BASE + course + "/orders"), "b", ownerB, Map.of("requestId", UUID.randomUUID(), "credits", 3, "renew", false)).andExpect(status().isNotFound());
        staff(post(BASE + course), "b", ownerB, null).andExpect(status().isNotFound());
        assertThat(state(owner).get("enabled").asBoolean()).isTrue();
        assertThat(count("SELECT count(*) FROM read_aloud_orders")).isZero();
    }

    @Test
    void onlyLanguagesWithAVoiceCanBeChosenAndConfirmingNeedsTheCourseEnabled() throws Exception {
        confirm(course, owner, UUID.randomUUID(), 3, false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("READ_ALOUD_NOT_ENABLED"));
        for (List<String> bad : List.of(List.<String>of(), List.of("ja"), List.of("en", "vi"))) {
            staff(put(BASE + course + "/settings"), owner, Map.of("enabled", true, "languages", bad)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("READ_ALOUD_LANGUAGE_INVALID"));
        }
        jdbc.update("UPDATE platform_settings SET value = '{\"vi\": \"vi-VN-Chirp3-HD-Despina\"}' WHERE key = 'read_aloud.voices'");
        assertThat(state(owner).at("/languages/0/voice").isNull()).isTrue();
        staff(put(BASE + course + "/settings"), owner, Map.of("enabled", true, "languages", List.of("en"))).andExpect(status().isBadRequest());
    }

    @Test
    void examLessonsAreNeitherPricedNorSpoken() throws Exception {
        UUID module = jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ?", UUID.class, course);
        staff(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), owner, Map.of("title", "Kiểm tra", "kind", "EXAM")).andExpect(status().isCreated());
        UUID exam = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = 'EXAM'", UUID.class, course);
        staff(post("/api/admin/courses/" + course + "/lessons/" + exam + "/activities"), owner, activity("Đọc đoạn văn rồi trả lời.")).andExpect(status().isCreated());
        publish(course);
        assertThat(enable(course).at("/missing/chars").asInt()).isEqualTo(CHARS);
        String started = mvc.perform(post("/api/student/courses/" + course + "/lessons/" + exam + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies()))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(started).contains("Đọc đoạn văn rồi trả lời.").doesNotContain("\"speak\"").doesNotContain("audioUrl");
    }

    // ── Câu luyện nói không có file giáo viên ──────────────────────────────────

    @Test
    void aVietnameseCoursePaysForItsEnglishSentencesAndTheStudentGetsAVoiceUrlWithoutReadAloudFlags() throws Exception {
        UUID viet = createCourse("Tiếng Anh cho bé", TEXT, "vi");
        addSpeaking(viet, "STANDARD", sentence("s1", "I like cats"), sentence("s2", "She goes to school", teacherAudio()), sentence("s3", "We play football"));
        publish(viet);
        int chars = "I like cats".length() + "We play football".length();

        JsonNode off = state(viet, owner);
        assertThat(off.at("/languages/0/code").asText()).isEqualTo("vi");
        assertThat(off.at("/languages/0/sentencesOnly").asBoolean()).isFalse();
        assertThat(off.at("/languages/1/code").asText()).isEqualTo("en");
        assertThat(off.at("/languages/1/sentencesOnly").asBoolean()).isTrue();
        assertThat(off.at("/languages/1/texts").asInt()).isEqualTo(2);
        assertThat(off.at("/languages/1/chars").asInt()).isEqualTo(chars);
        assertThat(sentences(viet).get(0).has("voiceUrl")).as("chưa mua: máy của em đọc").isFalse();

        assertThat(enable(viet).at("/missing/chars").asInt()).isEqualTo(chars);
        confirm(viet, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        runJobs();
        for (String said : List.of("I like cats", "We play football")) {
            verify(gateway).synthesizeSpeech(any(), eq(said), eq("en"), argThat(options -> "en-US-Chirp3-HD-Aoede".equals(options.voice())));
        }
        verify(gateway, times(2)).synthesizeSpeech(any(), anyString(), anyString(), any());
        assertThat(balance()).isEqualTo(97);

        JsonNode delivered = sentences(viet);
        for (int i : new int[]{0, 2}) {
            assertThat(delivered.get(i).get("voiceUrl").asText()).startsWith("/api/public/read-aloud/");
            assertThat(delivered.get(i).has("speak") || delivered.get(i).has("lang") || delivered.get(i).has("autoplay") || delivered.get(i).has("audioUrl")).isFalse();
        }
        assertThat(delivered.get(1).has("audioUrl")).isTrue();
        assertThat(delivered.get(1).has("voiceUrl")).isFalse();
        mvc.perform(get(delivered.get(0).get("voiceUrl").asText())).andExpect(status().isOk());

        // Câu mới ba ký tự nằm trong phần dư: xuất bản lại là tự tạo, không trừ credit.
        addSpeaking(viet, "STANDARD", sentence("s1", "Go!"));
        publish(viet);
        runJobs();
        verify(gateway).synthesizeSpeech(any(), eq("Go!"), eq("en"), any());
        assertThat(leftover()).isZero();
        assertThat(balance()).isEqualTo(97);

        // Thêm tiếng Việt: chỉ còn chữ của đề phải trả.
        JsonNode both = body(staff(put(BASE + viet + "/settings"), owner, Map.of("enabled", true, "languages", List.of("vi", "en"))).andExpect(status().isOk()));
        assertThat(both.at("/missing/chars").asInt()).isEqualTo(CHARS);
        confirm(viet, owner, UUID.randomUUID(), 3, false).andExpect(status().isAccepted());
        runJobs();
        verify(gateway).synthesizeSpeech(any(), eq(TEXT), eq("vi"), argThat(options -> "vi-VN-Chirp3-HD-Despina".equals(options.voice())));
    }

    @Test
    void anEnglishCourseCountsASentenceOnceWhenATextBlockHasTheSameWords() throws Exception {
        UUID english = createCourse("English", "I like cats");
        addSpeaking(english, "STANDARD", sentence("s1", "I like cats"), sentence("s2", "She runs"));
        publish(english);
        JsonNode on = enable(english);
        assertThat(on.get("languages")).hasSize(1);
        assertThat(on.at("/languages/0/code").asText()).isEqualTo("en");
        assertThat(on.at("/languages/0/sentencesOnly").asBoolean()).isFalse();
        assertThat(on.at("/languages/0/texts").asInt()).isEqualTo(2);
        assertThat(on.at("/missing/chars").asInt()).isEqualTo("I like cats".length() + "She runs".length());
        confirm(english, owner, UUID.randomUUID(), 2, false).andExpect(status().isAccepted());
        runJobs();
        verify(gateway).synthesizeSpeech(any(), eq("I like cats"), eq("en"), any());
        verify(gateway, times(2)).synthesizeSpeech(any(), anyString(), anyString(), any());
        assertThat(sentences(english).get(0).get("voiceUrl").asText()).isEqualTo(prompt(english).get("audioUrl").asText());
    }

    @Test
    void aSentenceInsideAnExamIsPricedAndSpokenWhileTheExamTextStaysSilent() throws Exception {
        UUID module = jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ?", UUID.class, course);
        staff(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), owner, Map.of("title", "Kiểm tra", "kind", "EXAM")).andExpect(status().isCreated());
        UUID exam = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = 'EXAM'", UUID.class, course);
        staff(post("/api/admin/courses/" + course + "/lessons/" + exam + "/activities"), owner, activity("Đọc đoạn văn rồi trả lời.")).andExpect(status().isCreated());
        addSpeaking(course, "EXAM", sentence("s1", "I can swim"));
        publish(course);
        assertThat(enable(course).at("/missing/chars").asInt()).isEqualTo(CHARS + "I can swim".length());
        confirm(course, owner, UUID.randomUUID(), 4, false).andExpect(status().isAccepted());
        runJobs();
        verify(gateway).synthesizeSpeech(any(), eq("I can swim"), eq("en"), any());
        verify(gateway, times(2)).synthesizeSpeech(any(), anyString(), anyString(), any());
        String started = mvc.perform(post("/api/student/courses/" + course + "/lessons/" + exam + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies()))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json.readTree(started).findValue("sentences").get(0).get("voiceUrl").asText()).startsWith("/api/public/read-aloud/");
        assertThat(started).contains("Đọc đoạn văn rồi trả lời.").doesNotContain("\"speak\"").doesNotContain("audioUrl");
    }

    @Test
    void audioAlreadyInTheCenterIsUsedBeforeTheCourseIsEnabledAndIsNotPricedAgain() throws Exception {
        addSpeaking(course, "STANDARD", sentence("s1", "I like cats"));
        publish(course);
        enable(course);
        confirm(course, owner, UUID.randomUUID(), 4, false).andExpect(status().isAccepted());
        runJobs();

        UUID other = createCourse("Khoá khác", TEXT);
        addSpeaking(other, "STANDARD", sentence("s1", "I like cats"), sentence("s2", "She runs"));
        publish(other);
        assertThat(state(other, owner).get("enabled").asBoolean()).isFalse();
        JsonNode delivered = sentences(other);
        assertThat(delivered.get(0).get("voiceUrl").asText()).isEqualTo(sentences(course).get(0).get("voiceUrl").asText());
        assertThat(delivered.get(1).has("voiceUrl")).isFalse();
        assertThat(prompt(other).has("speak")).isFalse();
        assertThat(enable(other).at("/missing/chars").asInt()).isEqualTo("She runs".length());
    }

    // ── Giúp việc ──────────────────────────────────────────────────────────────

    private static Map<String, Object> sentence(String id, String text) {
        return Map.of("id", id, "text", text);
    }

    private static Map<String, Object> sentence(String id, String text, UUID audio) {
        return Map.of("id", id, "text", text, "audioMediaId", audio);
    }

    @SafeVarargs
    private void addSpeaking(UUID courseId, String lessonKind, Map<String, Object>... sentences) throws Exception {
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = ?", UUID.class, courseId, lessonKind);
        staff(post("/api/admin/courses/" + courseId + "/lessons/" + lesson + "/activities"), owner, Map.of("type", "SPEAKING", "title", "Đọc to", "content", Map.of("sentences", List.of(sentences))))
                .andExpect(status().isCreated());
    }

    /** File giọng của giáo viên trong thư viện media: chỉ cần đầu file đúng dạng wav. */
    private UUID teacherAudio() throws Exception {
        byte[] wav = "RIFF\0\0\0\0WAVEfmt giong-giao-vien".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        return UUID.fromString(body(mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "s.wav", "audio/wav", wav))
                .header("X-Forwarded-Host", host("a")).header("Origin", StaffFixtures.ORIGIN).cookie(owner)).andExpect(status().is2xxSuccessful())).get("id").asText());
    }

    /** Các câu của bài luyện nói ĐẦU TIÊN trong bài học thường, như em nhận. */
    private JsonNode sentences(UUID courseId) throws Exception {
        return lesson(courseId).findValue("sentences");
    }

    private JsonNode lesson(UUID courseId) throws Exception {
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = 'STANDARD'", UUID.class, courseId);
        return body(mvc.perform(get("/api/student/courses/" + courseId + "/lessons/" + lesson).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk()));
    }

    private UUID createCourse(String title, String text) throws Exception {
        return createCourse(title, text, "en");
    }

    private UUID createCourse(String title, String text, String teachingLanguage) throws Exception {
        UUID id = UUID.fromString(body(staff(post("/api/admin/courses"), owner, Map.of("title", title, "teachingLanguage", teachingLanguage)).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post("/api/admin/courses/" + id + "/modules"), owner, Map.of("title", "Chương 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        staff(post("/api/admin/courses/" + id + "/modules/" + module + "/lessons"), owner, Map.of("title", "Bài học 1", "kind", "STANDARD")).andExpect(status().isCreated());
        for (String part : text.split("\\|\\|")) {
            addText(id, part);
        }
        publish(id);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, id);
        return id;
    }

    private Map<String, Object> activity(String text) {
        return Map.of("type", "MCQ", "title", "Bài", "content", Map.of("prompt", List.of(Map.of("type", "TEXT", "markdown", text)),
                "options", List.of(Map.of("id", "a", "text", "Đúng", "correct", true), Map.of("id", "b", "text", "Sai", "correct", false)), "multiple", false));
    }

    private void addText(UUID courseId, String text) throws Exception {
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE course_id = ? AND kind = 'STANDARD'", UUID.class, courseId);
        staff(post("/api/admin/courses/" + courseId + "/lessons/" + lesson + "/activities"), owner, activity(text)).andExpect(status().isCreated());
    }

    private void publish(UUID courseId) throws Exception {
        staff(post("/api/admin/courses/" + courseId + "/publish"), owner, Map.of()).andExpect(status().isOk());
    }

    private JsonNode enable(UUID courseId) throws Exception {
        return body(staff(put(BASE + courseId + "/settings"), owner, Map.of("enabled", true, "languages", List.of("en"))).andExpect(status().isOk()));
    }

    private ResultActions confirm(UUID courseId, Cookie by, UUID request, int credits, boolean renew) throws Exception {
        return staff(post(BASE + courseId + "/orders"), by, Map.of("requestId", request, "credits", credits, "renew", renew));
    }

    private JsonNode state(Cookie by) throws Exception {
        return state(course, by);
    }

    private JsonNode state(UUID courseId, Cookie by) throws Exception {
        return body(staff(get(BASE + courseId), by, null).andExpect(status().isOk()));
    }

    private JsonNode prompt(UUID courseId) throws Exception {
        return lesson(courseId).at("/activities/0/content/prompt/0");
    }

    private void runJobs() {
        while (processor.runOnce()) {
            // chạy hết hàng đợi
        }
    }

    private int balance() {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA);
    }

    private long leftover() {
        return jdbc.queryForList("SELECT leftover_chars FROM read_aloud_balances WHERE center_id = ?", Long.class, centerA).stream().findFirst().orElse(0L);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, Object body) throws Exception {
        return staff(request, "a", by, body);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        MockHttpServletRequestBuilder built = request.header("X-Forwarded-Host", host(suffix)).header("Origin", StaffFixtures.ORIGIN).cookie(by);
        return mvc.perform(body == null ? built : built.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key IN ('ai.enabled', 'read_aloud.enabled')");
        jdbc.update("UPDATE platform_settings SET value = '3000' WHERE key = 'read_aloud.chars_per_credit'");
        jdbc.update("UPDATE platform_settings SET value = '{\"vi\": \"vi-VN-Chirp3-HD-Despina\", \"en\": \"en-US-Chirp3-HD-Aoede\"}' WHERE key = 'read_aloud.voices'");
        jdbc.update("DELETE FROM rate_limits");
    }
}
