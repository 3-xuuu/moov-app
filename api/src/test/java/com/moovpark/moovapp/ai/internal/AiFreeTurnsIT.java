package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.ai.AiRequestLog;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.testsupport.CodeFixtures;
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

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Lượt AI miễn phí trước, Kim cương sau (V175): lần đọc đầu, lượt ngày và tổng theo mã, hỏi trước khi trừ, và danh sách câu đã đọc. */
@SpringBootTest
@AutoConfigureMockMvc
class AiFreeTurnsIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề bài\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";
    private static final String SPEAKING = "{\"prompt\":[" + TEXT + "],\"sentences\":[{\"id\":\"s1\",\"text\":\"I like cats\"},{\"id\":\"s2\",\"text\":\"She goes to school\"}]}";
    private static final String APP = "{\"prompt\":[" + TEXT + "],\"design\":{\"components\":[{\"id\":\"Nut1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}}]},\"blocks\":[],"
            + "\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[\"Button.Click\"],\"minBlocks\":1},\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"EXPL\"}";
    private static final String EMAIL = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Write an email to Sam.\"}],\"aiGuide\":{\"rubric\":\"CAMBRIDGE_A2_KEY\",\"taskType\":\"EMAIL\",\"contentPoints\":[\"Say when\"]}}";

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
    AiPipeline pipeline;
    @Autowired
    AiMaintenance maintenance;
    @Autowired
    AiRequestLog aiLog;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bea;
    UUID course;
    UUID speaking;
    UUID examLesson;
    UUID examSpeaking;
    UUID mcq;
    UUID project;
    UUID writing;
    final byte[] audio = wav((byte) 3);

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        set("ai.writing_practice_enabled", "true");
        set("ai.buddy_image_enabled", "true");
        set("ai.lookup_enabled", "true");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Movers")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID lesson = lesson(module, "Animals", "STANDARD");
        mcq = activity(lesson, "MCQ", MCQ, true);
        speaking = activity(lesson, "SPEAKING", SPEAKING, false);
        project = activity(lesson, "APP_BUILDER", APP, false);
        writing = activity(lesson, "WRITING", EMAIL, false);
        examLesson = lesson(module, "Mock test", "EXAM");
        examSpeaking = activity(examLesson, "SPEAKING", SPEAKING, false);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);
        code(250);
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 50, 50_000L, UUID.randomUUID()));
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    @Test
    void theStatusShowsTheFreeTurnsAndTheSwitch() throws Exception {
        state().andExpect(jsonPath("$.freeTurnsEnabled").value(true)).andExpect(jsonPath("$.freeDaily").value(10));
        left(10, 10, 250);
        set("ai.free_turns_enabled", "false");
        state().andExpect(jsonPath("$.freeTurnsEnabled").value(false)).andExpect(jsonPath("$.freeDaily").value(10));
        left(0, 0, 250);
    }

    @Test
    void theFirstReadOfASentenceIsFreeAndKeepsTheDailyTurnsButReadingAgainUsesOne() throws Exception {
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
        freeLeft(10);
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
        freeLeft(9);
        assertThat(jdbc.queryForList("SELECT credits || '/' || free_turns FROM ai_requests ORDER BY created_at", String.class)).containsExactly("0/0", "0/1");
        // Không còn lượt nào và không có Kim cương: câu chưa đọc vẫn chấm được.
        set("ai.free_daily", "0");
        pronounce(UUID.randomUUID(), speaking, "s2", null, null).andExpect(status().isOk());
    }

    @Test
    void aRecordingThatGotNoScoreLeavesTheNextReadFree() throws Exception {
        set("ai.free_daily", "0");
        for (String code : List.of("NO_SPEECH", "OFF_SCRIPT", "UPSTREAM_ERROR")) {
            doThrow(new AiGatewayException(code, "hỏng")).when(gateway).pronounce(any(), any(), any(), any(), any());
            assertThat(pronounce(UUID.randomUUID(), speaking, "s1", null, null).andReturn().getResponse().getStatus()).isIn(422, 502);
        }
        doCallRealMethod().when(gateway).pronounce(any(), any(), any(), any(), any());
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
    }

    @Test
    void twoRecordingsOfANewSentenceAtTheSameTimeGetOnlyOneFirstRead() throws Exception {
        set("ai.free_daily", "0");
        CountDownLatch listening = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        doAnswer(invocation -> {
            listening.countDown();
            assertThat(answer.await(30, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(gateway).pronounce(any(), any(), any(), any(), any());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<ResultActions> first = pool.submit(() -> pronounce(UUID.randomUUID(), speaking, "s1", null, null));
            assertThat(listening.await(30, TimeUnit.SECONDS)).isTrue();
            pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("AI_NEEDS_PAYMENT"));
            answer.countDown();
            first.get(30, TimeUnit.SECONDS).andExpect(status().isOk());
        } finally {
            answer.countDown();
            pool.shutdownNow();
        }
        assertThat(count("ai_requests")).isEqualTo(1);
    }

    @Test
    void afterTenFreeTurnsTheAppMustSendTheAcceptedCostAndTheRefusalLeavesNothingBehind() throws Exception {
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk());
        for (int i = 0; i < 9; i++) {
            pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk());
        }
        UUID tenth = UUID.randomUUID();
        pronounce(tenth, speaking, "s1", null, null).andExpect(status().isOk());
        freeLeft(0);
        assertThat(balance()).isEqualTo(50);

        // Cooldown 30 giây và trần ngày còn đúng một lượt: lượt bị từ chối 402 phải trả lại cả hai.
        set("ai.cooldown_seconds", "30");
        jdbc.update("DELETE FROM rate_limits");
        set("ai.daily_cap", "1");
        UUID request = UUID.randomUUID();
        pronounce(request, speaking, "s1", null, null).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("AI_NEEDS_PAYMENT"))
                .andExpect(jsonPath("$.details.cost").value(2)).andExpect(jsonPath("$.details.balance").value(50)).andExpect(jsonPath("$.details.freeDaily").value(10))
                .andExpect(jsonPath("$.details.reason").value("DAILY"));
        assertThat(count("ai_requests")).isEqualTo(11);
        // Đồng ý ít hơn giá (giá vừa tăng) vẫn bị hỏi lại.
        pronounce(request, speaking, "s1", null, 1).andExpect(status().isPaymentRequired());
        pronounce(request, speaking, "s1", null, 2).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(48));
        assertThat(jdbc.queryForMap("SELECT credits, free_turns FROM ai_requests WHERE request_id = ?", request)).containsEntry("credits", 2).containsEntry("free_turns", 0);
        // Gửi lại lượt đã xong: kết quả cũ, không đòi acceptedCost; kể cả lượt miễn phí khi đã hết lượt.
        pronounce(request, speaking, "s1", null, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(48));
        pronounce(tenth, speaking, "s1", null, null).andExpect(status().isOk());
    }

    @Test
    void acceptedCostIsBoundedAndAnEmptyWalletStillGetsTheUsualRefusal() throws Exception {
        set("ai.free_daily", "0");
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk());
        pronounce(UUID.randomUUID(), speaking, "s1", null, 1001).andExpect(status().isBadRequest());
        pronounce(UUID.randomUUID(), speaking, "s1", null, -1).andExpect(status().isBadRequest());
        ask(UUID.randomUUID(), 1001).andExpect(status().isBadRequest());
        set("ai.cost_pronunciation", "60");
        pronounce(UUID.randomUUID(), speaking, "s1", null, 2).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.details.cost").value(60));
        pronounce(UUID.randomUUID(), speaking, "s1", null, 60).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AI_CREDIT_INSUFFICIENT"));
        // Giá 0 thì miễn phí thật, không ăn lượt và không hỏi.
        set("ai.cost_pronunciation", "0");
        set("ai.free_daily", "10");
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk());
        freeLeft(10);
    }

    @Test
    void aBuddyScreenshotThatNeedsMoreTurnsThanAreLeftIsPaidInFull() throws Exception {
        set("ai.free_daily", "2");
        image(UUID.randomUUID(), null).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.details.cost").value(6));
        image(UUID.randomUUID(), 6).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(44));
        freeLeft(2);
        ask(UUID.randomUUID(), null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(44));
        freeLeft(1);
        set("ai.free_daily", "10");
        image(UUID.randomUUID(), null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(44));
        freeLeft(6);
    }

    @Test
    void failedAndUnrateableTurnsAreGivenBack() throws Exception {
        doThrow(new AiGatewayException("UPSTREAM_ERROR", "hỏng")).when(gateway).hint(any(), any());
        hint(UUID.randomUUID(), null).andExpect(status().isBadGateway());
        left(10, 10, 250);
        doReturn(new AiGateway.AiWritingGrade("NOT_RATEABLE", "TOO_SHORT", List.of(), null, null, null, "LOW", List.of(), List.of(), null, List.of(), List.of()))
                .when(gateway).gradeWriting(any(), any());
        UUID unrated = UUID.randomUUID();
        grade(unrated, null).andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("NOT_RATEABLE")).andExpect(jsonPath("$.balance").value(50))
                .andExpect(jsonPath("$.freeLeft").value(1));
        assertThat(jdbc.queryForMap("SELECT status, free_turns, refunded FROM ai_requests WHERE request_id = ?", unrated))
                .containsEntry("status", "DONE").containsEntry("free_turns", 0).containsEntry("refunded", false);
        doCallRealMethod().when(gateway).gradeWriting(any(), any());
        // Bài viết đếm riêng: không ăn lượt ngày hay tổng theo mã.
        grade(UUID.randomUUID(), null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50)).andExpect(jsonPath("$.freeLeft").value(0));
        left(10, 10, 250);
        grade(UUID.randomUUID(), null).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.details.reason").value("WRITING")).andExpect(jsonPath("$.details.cost").value(10));
        grade(UUID.randomUUID(), 10).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(40));
    }

    @Test
    void twoRequestsAtTheSameTimeCannotBothTakeTheLastFreeTurn() throws Exception {
        set("ai.free_daily", "1");
        CyclicBarrier bothPrepared = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<String> outcomes = new ArrayList<>();
        try {
            List<Future<String>> runs = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                runs.add(pool.submit(() -> {
                    try {
                        run(centerA, bothPrepared);
                        return "OK";
                    } catch (ApiException e) {
                        return e.code();
                    }
                }));
            }
            for (Future<String> run : runs) {
                outcomes.add(run.get(30, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(outcomes).containsExactlyInAnyOrder("OK", "AI_NEEDS_PAYMENT");
        assertThat(count("ai_requests")).isEqualTo(1);
    }

    @Test
    void theFreeTurnsAreSharedByEveryCenter() throws Exception {
        set("ai.free_daily", "2");
        run(centerA, null);
        run(centerB, null);
        freeLeft(0);
        hint(UUID.randomUUID(), null).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.details.reason").value("DAILY"));
    }

    // ── Tổng theo mã ──────────────────────────────────────────────────────────

    @Test
    void withoutAPaidCodeThereAreNoFreeTextTurnsButTheFirstReadStaysFree() throws Exception {
        jdbc.update("UPDATE code_batches SET credit_per_code = 0");
        left(0, 10, 0);
        hint(UUID.randomUUID(), null).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.details.reason").value("POOL"));
        grade(UUID.randomUUID(), null).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.details.reason").value("WRITING"));
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
        // Đọc lại chạy máy công ty: chỉ theo lượt ngày.
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
        left(0, 9, 0);
    }

    /** Trung tâm bán lẻ của Moov: lô ghi 0 credit nhưng phụ huynh đã trả tiền; đơn học thử thì không. */
    @Test
    void aCodeBoughtFromTheMoovShopCountsAsPaidButATrialDoesNot() throws Exception {
        jdbc.update("UPDATE code_batches SET credit_per_code = 0, source_ref = 'shop-order:' || id");
        left(10, 10, 250);
        jdbc.update("UPDATE code_batches SET trial = true");
        left(0, 10, 0);
    }

    @Test
    void everyPaidCodeAddsItsShare() throws Exception {
        code(100);
        left(10, 10, 500);
        grade(UUID.randomUUID(), null).andExpect(status().isOk()).andExpect(jsonPath("$.freeLeft").value(1));
        grade(UUID.randomUUID(), null).andExpect(status().isOk()).andExpect(jsonPath("$.freeLeft").value(0)).andExpect(jsonPath("$.balance").value(50));
    }

    @Test
    void anEmptyPoolStopsTextTurnsEvenWithDailyTurnsLeftButRereadingGoesOn() throws Exception {
        set("ai.free_turns_per_code", "1");
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk());
        hint(UUID.randomUUID(), null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
        ask(UUID.randomUUID(), null).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.details.reason").value("POOL"));
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
        left(0, 8, 0);
        ask(UUID.randomUUID(), 2).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(48));
    }

    @Test
    void lookupsAndListeningDrawFromTheSamePoolEvenWithTheSwitchOff() throws Exception {
        set("ai.free_turns_enabled", "false");
        set("ai.free_turns_per_code", "5");
        lookup(UUID.randomUUID(), false).andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(false)).andExpect(jsonPath("$.freeLeft").value(4));
        state().andExpect(jsonPath("$.lookupFreeLeft").value(4)).andExpect(jsonPath("$.freePoolLeft").value(4));
        // 25 ký tự ăn 3 lượt.
        speak("a".repeat(25)).andExpect(status().isOk());
        state().andExpect(jsonPath("$.freePoolLeft").value(1)).andExpect(jsonPath("$.lookupFreeLeft").value(1));
        // Lượt lỗi trả lại.
        speak("please fail").andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("LOOKUP_SPEECH_NO_FREE"));
        speak("notaudio").andExpect(status().isBadGateway());
        state().andExpect(jsonPath("$.freePoolLeft").value(1));
        speak("cat").andExpect(status().isOk());
        state().andExpect(jsonPath("$.freePoolLeft").value(0)).andExpect(jsonPath("$.lookupFreeLeft").value(0));
        speak("cat").andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("LOOKUP_SPEECH_NO_FREE"));
        lookup(UUID.randomUUID(), false).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("LOOKUP_NEEDS_PAYMENT"));
        lookup(UUID.randomUUID(), true).andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true)).andExpect(jsonPath("$.balance").value(49));
        // Lượt nghe không hiện ở nhật ký.
        var history = aiLog.history(anna.studentId(), centerA, Paging.of(null, null));
        assertThat(history.total()).isEqualTo(2);
        assertThat(history.items()).extracting(AiRequestLog.AiLogEntry::feature).containsOnly("LOOKUP");
    }

    @Test
    void thePoolStillCountsTurnsWhoseLogRowWasPurged() throws Exception {
        hint(UUID.randomUUID(), null).andExpect(status().isOk());
        grade(UUID.randomUUID(), null).andExpect(status().isOk());
        jdbc.update("UPDATE ai_requests SET created_at = now() - interval '400 days'");
        maintenance.runOnce();
        assertThat(count("ai_requests")).isZero();
        left(10, 10, 249);
        grade(UUID.randomUUID(), null).andExpect(status().isPaymentRequired());
        // Đợt xoá sau cộng thêm vào số đã giữ.
        hint(UUID.randomUUID(), null).andExpect(status().isOk());
        jdbc.update("UPDATE ai_requests SET created_at = now() - interval '400 days'");
        maintenance.runOnce();
        left(10, 10, 248);
    }

    @Test
    void withTheSwitchOffEveryTurnIsChargedAtOnceAsBefore() throws Exception {
        set("ai.free_turns_enabled", "false");
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(48));
        hint(UUID.randomUUID(), null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(47));
        assertThat(jdbc.queryForObject("SELECT sum(free_turns) FROM ai_requests", Integer.class)).isZero();
    }

    @Test
    void speakingReadsListsTheScoredSentencesOfThatContextOnlyToItsOwner() throws Exception {
        reads(anna, speaking, null).andExpect(status().isOk()).andExpect(jsonPath("$.itemIds.length()").value(0));
        pronounce(UUID.randomUUID(), speaking, "s1", null, null).andExpect(status().isOk());
        reads(anna, speaking, null).andExpect(jsonPath("$.itemIds.length()").value(1)).andExpect(jsonPath("$.itemIds[0]").value("s1"));

        UUID attempt = UUID.fromString(body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + examLesson + "/exam/start").header("X-Forwarded-Host", host("a"))
                .header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk())).get("attemptId").asText());
        reads(anna, examSpeaking, attempt).andExpect(status().isOk()).andExpect(jsonPath("$.itemIds.length()").value(0));
        // Lần thi là ngữ cảnh riêng: đọc lần đầu trong đề vẫn miễn phí.
        pronounce(UUID.randomUUID(), examSpeaking, "s2", attempt, null).andExpect(status().isOk());
        reads(anna, examSpeaking, attempt).andExpect(jsonPath("$.itemIds.length()").value(1)).andExpect(jsonPath("$.itemIds[0]").value("s2"));
        freeLeft(10);
        // Đọc lại trong đề thi cũng không tốn gì: không ăn lượt ngày, hết lượt hay tắt công tắc cũng không đụng tới Kim cương.
        pronounce(UUID.randomUUID(), examSpeaking, "s2", attempt, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
        freeLeft(10);
        set("ai.free_daily", "0");
        pronounce(UUID.randomUUID(), examSpeaking, "s2", attempt, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));
        set("ai.free_turns_enabled", "false");
        pronounce(UUID.randomUUID(), examSpeaking, "s2", attempt, null).andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(50));

        reads(anna, examSpeaking, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_ONLY"));
        reads(anna, mcq, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        reads(anna, speaking, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
        reads(bea, speaking, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        reads(bea, examSpeaking, attempt).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour'");
        reads(anna, speaking, null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    /** Một lượt gợi ý gọi thẳng pipeline, không kèm acceptedCost. {@code prepared}: hẹn hai lượt cùng tới bước tính giá. */
    private void run(UUID center, CyclicBarrier prepared) {
        pipeline.run(new AiPipeline.Ask(anna.studentId(), center, UUID.randomUUID(), "HINT", mcq, "x", 1, "10.0.0.1"), new AiPipeline.Job<Void>() {
            @Override
            public Void prepare() {
                if (prepared != null) {
                    try {
                        prepared.await(30, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
                return null;
            }

            @Override
            public JsonNode call(Void ignored) {
                return json.createObjectNode().put("hint", "ok");
            }
        });
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private ResultActions state() throws Exception {
        return mvc.perform(get("/api/student/ai/status").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk());
    }

    private void freeLeft(int expected) throws Exception {
        state().andExpect(jsonPath("$.freeLeft").value(expected));
    }

    private ResultActions pronounce(UUID requestId, UUID activityId, String itemId, UUID examAttempt, Integer acceptedCost) throws Exception {
        String url = "/api/student/ai/pronunciation?requestId=" + requestId + "&courseId=" + course + "&activityId=" + activityId + "&itemId=" + itemId
                + (examAttempt == null ? "" : "&examAttemptId=" + examAttempt) + (acceptedCost == null ? "" : "&acceptedCost=" + acceptedCost);
        return mvc.perform(multipart(url).file(new MockMultipartFile("audio", "voice.wav", "audio/wav", audio)).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()));
    }

    private ResultActions postJson(String path, ObjectNode content, Integer acceptedCost) throws Exception {
        if (acceptedCost != null) {
            content.put("acceptedCost", acceptedCost);
        }
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + path).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(content.toString()));
    }

    private ResultActions hint(UUID requestId, Integer acceptedCost) throws Exception {
        // Bước gợi ý phải kế tiếp số gợi ý đã nhận của bài (ở trung tâm này).
        int step = (int) count("ai_requests WHERE feature = 'HINT' AND status = 'DONE' AND center_id = '" + centerA + "'") + 1;
        return postJson(mcq + "/hints", json.createObjectNode().put("requestId", requestId.toString()).put("step", step), acceptedCost);
    }

    private ResultActions ask(UUID requestId, Integer acceptedCost) throws Exception {
        return postJson(project + "/buddy", json.createObjectNode().put("requestId", requestId.toString()).put("question", "Làm sao cho nút đổi chữ?"), acceptedCost);
    }

    private ResultActions grade(UUID requestId, Integer acceptedCost) throws Exception {
        return postJson(writing + "/writing-grade", json.createObjectNode().put("requestId", requestId.toString()).put("text", "Hi Sam, see you soon.").put("language", "vi"), acceptedCost);
    }

    private ResultActions image(UUID requestId, Integer acceptedCost) throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB), "png", png);
        String url = "/api/student/courses/" + course + "/activities/" + project + "/buddy/image?requestId=" + requestId + "&question=Sao%20vay"
                + (acceptedCost == null ? "" : "&acceptedCost=" + acceptedCost);
        return mvc.perform(multipart(url).file(new MockMultipartFile("image", "shot.png", "image/png", png.toByteArray())).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(anna.cookies()));
    }

    private ResultActions lookup(UUID requestId, boolean allowPaid) throws Exception {
        return send("/api/student/ai/lookup", json.createObjectNode().put("requestId", requestId.toString()).put("text", "cat").put("mode", "word").put("targetLanguage", "vi").put("allowPaid", allowPaid));
    }

    private ResultActions speak(String text) throws Exception {
        return send("/api/student/ai/lookup/speak", json.createObjectNode().put("text", text).put("language", "en"));
    }

    private ResultActions send(String path, ObjectNode content) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON).content(content.toString()));
    }

    /** Thêm một mã đã kích hoạt cho em. */
    private void code(int creditPerCode) {
        CodeFixtures.activated(jdbc, anna.studentId(), centerA, course, creditPerCode);
    }

    private void left(int free, int reread, int pool) throws Exception {
        state().andExpect(jsonPath("$.freeLeft").value(free)).andExpect(jsonPath("$.rereadFreeLeft").value(reread)).andExpect(jsonPath("$.freePoolLeft").value(pool));
    }

    private ResultActions reads(StudentFixtures.Browser by, UUID activityId, UUID attemptId) throws Exception {
        String url = "/api/student/courses/" + course + "/activities/" + activityId + "/speaking-reads" + (attemptId == null ? "" : "?attemptId=" + attemptId);
        return mvc.perform(get(url).header("X-Forwarded-Host", host("a")).cookie(by.cookies()));
    }

    private int balance() {
        return wallets.balance(anna.studentId());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void set(String key, String value) {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = ?", value, key);
    }

    private void resetSettings() {
        Map<String, String> values = new HashMap<>();
        values.put("ai.enabled", "true");
        values.put("ai.hint_enabled", "true");
        values.put("ai.pronunciation_enabled", "true");
        values.put("ai.buddy_enabled", "true");
        values.put("ai.buddy_image_enabled", "false");
        values.put("ai.writing_practice_enabled", "false");
        values.put("ai.free_turns_enabled", "true");
        values.put("ai.free_daily", "10");
        values.put("ai.cost_hint", "1");
        values.put("ai.cost_pronunciation", "2");
        values.put("ai.cost_buddy", "2");
        values.put("ai.cost_writing_cambridge", "10");
        values.put("ai.free_turns_per_code", "250");
        values.put("ai.free_writing_per_code", "1");
        values.put("ai.lookup_enabled", "false");
        values.put("ai.lookup_free_daily", "5");
        values.put("ai.cost_lookup", "1");
        values.put("ai.buddy_image_uses", "3");
        values.put("ai.cooldown_seconds", "0");
        values.put("ai.daily_cap", "50");
        values.put("ai.ip_max_per_minute", "120");
        values.forEach(this::set);
        jdbc.update("DELETE FROM rate_limits");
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

    /** wav 16 bit, 8000 Hz, mono, 1 giây, mọi mẫu là {@code fill}. */
    private static byte[] wav(byte fill) {
        int data = 16_000;
        ByteBuffer b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + data).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(8_000).putInt(16_000)
                .putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(data);
        for (int i = 0; i < data; i++) {
            b.put(fill);
        }
        return b.array();
    }
}
