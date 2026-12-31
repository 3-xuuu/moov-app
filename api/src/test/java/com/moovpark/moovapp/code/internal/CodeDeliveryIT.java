package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.CourseTranslations;
import com.moovpark.moovapp.testsupport.QueryCounter;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gửi mã kích hoạt cho phụ huynh qua email (B7, plan mục 4.10): chỉ gửi mã còn dùng được, mã nằm mã hoá trong hàng đợi,
 * không lộ địa chỉ phụ huynh ở nhật ký, hạn mức và thời gian chờ, kết quả từng dòng khi dán danh sách, tranh chấp bằng
 * nhiều thread thật, trung tâm A không đụng được dữ liệu của B. Cùng nhóm test EXPIRED theo {@code access_end}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CodeDeliveryIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    StudentFixtures students;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID courseA;
    UUID batchA;
    UUID batchB;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        staff = new StaffFixtures(mvc, jdbc, encoder);
        students = new StudentFixtures(mvc, jdbc, outbox);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        jdbc.update("UPDATE centers SET credit_balance = 1000 WHERE id IN (?, ?)", centerA, centerB);
        courseA = createCourse("a", ownerA, "Cambridge Starters");
        UUID courseB = createCourse("b", ownerB, "STEAM 1");
        batchA = createBatch("a", ownerA, courseA, 5, "ACTIVATION");
        batchB = createBatch("b", ownerB, courseB, 2, "ACTIVATION");
    }

    @AfterEach
    void cleanUp() {
        clean();
    }

    private void clean() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'code.send_max_per_request'");
        jdbc.update("UPDATE platform_settings SET value = '300' WHERE key = 'code.sends_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'code.sends_per_recipient_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '60' WHERE key = 'code.send_cooldown_seconds'");
    }

    // ── Gửi một mã ────────────────────────────────────────────────────────────

    @Test
    void sendingACodeQueuesAnEncryptedEmailAndRemembersItWithoutStoringTheAddress() throws Exception {
        UUID code = codeId(batchA, 1);
        String plain = jdbc.queryForObject("SELECT code FROM activation_codes WHERE id = ?", String.class, code);

        sendOne("a", ownerA, code, "  Parent@Example.com ").andExpect(status().isOk())
                .andExpect(jsonPath("$.seq").value(1)).andExpect(jsonPath("$.result").value("SENT"));

        Map<String, Object> row = jdbc.queryForMap("SELECT to_email, template, locale, payload::text AS payload FROM email_outbox");
        assertThat(row).containsEntry("to_email", "parent@example.com").containsEntry("template", "activation-code")
                .containsEntry("locale", "vi");
        String payload = (String) row.get("payload");
        // Mã là bí mật: không nằm bản rõ trong payload, cả ở trường code lẫn trong link.
        assertThat(payload).contains("\"code\": \"enc:").doesNotContain(plain).doesNotContain(CodeFormat.display(plain))
                .contains("center-a").contains("/activate\"").doesNotContain("?code=")
                .contains("\"courseTitle\": \"Cambridge Starters\"");

        assertThat(jdbc.queryForMap("SELECT sent_count, sent_at IS NOT NULL AS has_time FROM activation_codes WHERE id = ?", code))
                .containsEntry("sent_count", 1).containsEntry("has_time", true);
        // Nhật ký chỉ ghi số lượng, không có email phụ huynh.
        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT actor_type, center_id, target_type, target_id, payload::text AS payload FROM audit_log WHERE action = 'code.send'");
        assertThat(audit).containsEntry("center_id", centerA).containsEntry("target_type", "activation_code")
                .containsEntry("target_id", code.toString());
        assertThat((String) audit.get("payload")).doesNotContain("example.com").contains("\"sent\": 1");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activation_codes WHERE center_id = ? AND sent_count > 0 AND code <> ?",
                Long.class, centerA, plain)).isZero();
    }

    @Test
    void theEmailUsesTheCenterLocale() throws Exception {
        jdbc.update("UPDATE centers SET locale = 'en' WHERE id = ?", centerA);

        sendOne("a", ownerA, codeId(batchA, 1), "parent@example.com").andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT locale FROM email_outbox", String.class)).isEqualTo("en");
    }

    @Test
    void theEmailNamesTheCourseInTheEmailsLanguage() throws Exception {
        CourseTranslations.publish(jdbc, courseA, Map.of("fr", "Débutants", "en", "Beginners"));
        // Ba thư tới ba tiếng: tiếng có bản dịch, tiếng chưa có (lấy tiếng Anh) và tiếng gốc.
        String[][] expected = {{"fr", "Débutants"}, {"es", "Beginners"}, {"vi", "Cambridge Starters"}};
        for (int i = 0; i < expected.length; i++) {
            jdbc.update("UPDATE centers SET locale = ? WHERE id = ?", expected[i][0], centerA);
            sendOne("a", ownerA, codeId(batchA, i + 1), "parent" + i + "@example.com").andExpect(status().isOk());
            assertThat(jdbc.queryForObject("SELECT payload ->> 'courseTitle' FROM email_outbox WHERE locale = ?", String.class, expected[i][0])).isEqualTo(expected[i][1]);
        }
    }

    @Test
    void aTeacherCanSendButAnOutsiderCannot() throws Exception {
        sendOne("a", teacherA, codeId(batchA, 1), "parent@example.com").andExpect(status().isOk());

        mvc.perform(post("/api/admin/codes/" + codeId(batchA, 2) + "/send").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"p@example.com\"}"))
                .andExpect(status().isUnauthorized());
        // Chủ trung tâm B đăng nhập ở host của A: không phải thành viên.
        sendOne("a", ownerB, codeId(batchA, 2), "parent@example.com").andExpect(status().isForbidden());
        assertThat(count("email_outbox")).isEqualTo(1);
    }

    @Test
    void centerBCannotSendCodesOfCenterA() throws Exception {
        // Mã của A gửi qua host của B: 404 như không tồn tại, không gửi gì, không đánh dấu.
        sendOne("b", ownerB, codeId(batchA, 1), "parent@example.com")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_NOT_FOUND"));
        sendBatch("b", ownerB, batchA, List.of(Map.of("seq", 1, "email", "parent@example.com")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_BATCH_NOT_FOUND"));

        assertThat(count("email_outbox")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activation_codes WHERE sent_count > 0", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'code.send'", Long.class)).isZero();

        // Và ngược lại, seq của lô B không tra ra mã của lô A.
        sendBatch("a", ownerA, batchB, List.of(Map.of("seq", 1, "email", "parent@example.com"))).andExpect(status().isNotFound());
    }

    @Test
    void onlyAvailableCodesOfALiveBatchCanBeSent() throws Exception {
        UUID cancelled = codeId(batchA, 1);
        postAs("a", ownerA, "/api/admin/codes/" + cancelled + "/cancel", "").andExpect(status().isOk());
        sendOne("a", ownerA, cancelled, "parent@example.com")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_NOT_SENDABLE"));

        UUID used = codeId(batchA, 2);
        activate("a", students.login("student1@example.com", null), used, true).andExpect(status().isOk());
        sendOne("a", ownerA, used, "parent@example.com")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_NOT_SENDABLE"));

        // Lô "tính từ ngày cấp" quá hạn: mã vẫn AVAILABLE trong DB nhưng hiển thị EXPIRED, không gửi được.
        jdbc.update("UPDATE code_batches SET validity_from = 'ISSUE', expires_at = now() - interval '1 day' WHERE id = ?", batchA);
        sendOne("a", ownerA, codeId(batchA, 3), "parent@example.com")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_NOT_SENDABLE"));

        assertThat(count("email_outbox")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activation_codes WHERE sent_count > 0", Long.class)).isZero();
    }

    @Test
    void invalidAddressesAreRejected() throws Exception {
        for (String bad : List.of("not-an-email", "a@b", "a b@example.com", "a@example.com\r\nBcc: x@example.com", "<a@example.com>", "@example.com")) {
            sendOne("a", ownerA, codeId(batchA, 1), bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EMAIL"));
        }
        sendOne("a", ownerA, codeId(batchA, 1), " ").andExpect(status().isBadRequest());
        assertThat(count("email_outbox")).isZero();
        assertThat(jdbc.queryForObject("SELECT sent_count FROM activation_codes WHERE id = ?", Integer.class, codeId(batchA, 1))).isZero();
    }

    @Test
    void aCodeJustSentWaitsForTheCooldownAndResendCountsEachTime() throws Exception {
        UUID code = codeId(batchA, 1);
        sendOne("a", ownerA, code, "parent@example.com").andExpect(status().isOk());
        sendOne("a", ownerA, code, "parent@example.com")
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("SEND_COOLDOWN"));
        assertThat(count("email_outbox")).isEqualTo(1);

        jdbc.update("UPDATE activation_codes SET sent_at = now() - interval '2 minutes' WHERE id = ?", code);
        sendOne("a", ownerA, code, "other-parent@example.com").andExpect(status().isOk());
        assertThat(count("email_outbox")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT sent_count FROM activation_codes WHERE id = ?", Integer.class, code)).isEqualTo(2);

        // Cooldown đọc từ setting.
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'code.send_cooldown_seconds'");
        sendOne("a", ownerA, code, "parent@example.com").andExpect(status().isOk());
    }

    @Test
    void twoParallelSendsOfTheSameCodeQueueOneEmail() throws Exception {
        UUID code = codeId(batchA, 1);
        List<Integer> statuses = inParallel(6, i -> sendOne("a", ownerA, code, "parent" + i + "@example.com")
                .andReturn().getResponse().getStatus());

        assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 429).hasSize(5);
        assertThat(count("email_outbox")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT sent_count FROM activation_codes WHERE id = ?", Integer.class, code)).isEqualTo(1);
    }

    // ── Hạn mức ──────────────────────────────────────────────────────────────

    @Test
    void oneAddressGetsAtMostTheDailyLimitAcrossCodesAndRefusedAttemptsAreNotCharged() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'code.sends_per_recipient_per_day'");

        sendOne("a", ownerA, codeId(batchA, 1), "parent@example.com").andExpect(status().isOk());
        sendOne("a", ownerA, codeId(batchA, 2), "parent@example.com").andExpect(status().isOk());
        sendOne("a", ownerA, codeId(batchA, 3), "Parent@Example.com")
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        assertThat(jdbc.queryForObject("SELECT sent_count FROM activation_codes WHERE id = ?", Integer.class, codeId(batchA, 3))).isZero();

        // Lần bị từ chối (mã đã huỷ) không tốn lượt của người nhận: địa chỉ khác vẫn gửi được, và lượt hợp lệ đếm đúng 2.
        postAs("a", ownerA, "/api/admin/codes/" + codeId(batchA, 4) + "/cancel", "").andExpect(status().isOk());
        sendOne("a", ownerA, codeId(batchA, 4), "new-parent@example.com").andExpect(status().isConflict());
        sendOne("a", ownerA, codeId(batchA, 5), "new-parent@example.com").andExpect(status().isOk());
        assertThat(count("email_outbox")).isEqualTo(3);
    }

    @Test
    void aCenterHasAnHourlyLimitAndTheRestOfAListIsMarkedRateLimited() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'code.sends_per_hour'");

        JsonNode result = body(sendBatch("a", ownerA, batchA, List.of(
                Map.of("seq", 1, "email", "p1@example.com"), Map.of("seq", 2, "email", "p2@example.com"),
                Map.of("seq", 3, "email", "p3@example.com"))).andExpect(status().isOk()));

        assertThat(statuses(result)).containsExactly("SENT", "SENT", "RATE_LIMITED");
        assertThat(count("email_outbox")).isEqualTo(2);
        // Trung tâm B có hạn mức riêng.
        sendOne("b", ownerB, codeId(batchB, 1), "p9@example.com").andExpect(status().isOk());
    }

    // ── Dán danh sách ─────────────────────────────────────────────────────────

    @Test
    void aListReportsEachRowAndOneBadRowDoesNotStopTheOthers() throws Exception {
        postAs("a", ownerA, "/api/admin/codes/" + codeId(batchA, 4) + "/cancel", "").andExpect(status().isOk());

        JsonNode result = body(sendBatch("a", ownerA, batchA, List.of(
                Map.of("seq", 1, "email", "p1@example.com"),
                Map.of("seq", 2, "email", "oops"),
                Map.of("seq", 99, "email", "p3@example.com"),
                Map.of("seq", 4, "email", "p4@example.com"),
                Map.of("seq", 5, "email", "p5@example.com"))).andExpect(status().isOk()));

        assertThat(statuses(result)).containsExactly("SENT", "INVALID_EMAIL", "NOT_FOUND", "NOT_AVAILABLE", "SENT");
        assertThat(result.get("results").get(0).get("seq").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox ORDER BY to_email", String.class))
                .containsExactly("p1@example.com", "p5@example.com");
        assertThat(jdbc.queryForObject("SELECT payload->>'sent' FROM audit_log WHERE action = 'code.send'", String.class)).isEqualTo("2");
    }

    @Test
    void listSizeIsCappedBySettingAndBadRowsOnlyFailThemselves() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'code.send_max_per_request'");

        sendBatch("a", ownerA, batchA, List.of(Map.of("seq", 1, "email", "a@example.com"), Map.of("seq", 2, "email", "b@example.com"),
                Map.of("seq", 3, "email", "c@example.com"), Map.of("seq", 4, "email", "d@example.com"), Map.of("seq", 5, "email", "e@example.com"),
                Map.of("seq", 1, "email", "f@example.com")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TOO_MANY_RECIPIENTS"));
        sendBatch("a", ownerA, batchA, List.of()).andExpect(status().isBadRequest());
        assertThat(count("email_outbox")).isZero();

        // Dòng rỗng, quá dài, số mã không có (0): chỉ hỏng dòng đó, không làm 400 cả danh sách. Mã xuất hiện hai lần (gửi cho
        // cả mẹ và bố): dòng đầu đi, dòng sau ALREADY_SENT (danh sách chỉ phát mã chưa gửi).
        JsonNode result = body(sendBatch("a", ownerA, batchA, List.of(
                Map.of("seq", 1, "email", ""),
                Map.of("seq", 2, "email", "x".repeat(300) + "@example.com"),
                Map.of("seq", 0, "email", "zero@example.com"),
                Map.of("seq", 3, "email", "mother@example.com"),
                Map.of("seq", 3, "email", "father@example.com"))).andExpect(status().isOk()));
        assertThat(statuses(result)).containsExactly("INVALID_EMAIL", "INVALID_EMAIL", "NOT_FOUND", "SENT", "ALREADY_SENT");
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox", String.class)).containsExactly("mother@example.com");
    }

    @Test
    void plusTagsAndGmailDotsOfOneMailboxShareOneDailyBucket() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'code.sends_per_recipient_per_day'");

        // Cùng một hộp thư Gmail: đổi nhãn +n hay thêm dấu chấm không lách được hạn mức theo người nhận.
        JsonNode result = body(sendBatch("a", ownerA, batchA, List.of(
                Map.of("seq", 1, "email", "victim+1@gmail.com"), Map.of("seq", 2, "email", "vic.tim+2@gmail.com"),
                Map.of("seq", 3, "email", "v.ictim@gmail.com"), Map.of("seq", 4, "email", "victim@googlemail.com"))).andExpect(status().isOk()));
        assertThat(statuses(result)).containsExactly("SENT", "SENT", "RATE_LIMITED", "RATE_LIMITED");

        // Miền khác không gộp dấu chấm, nhưng nhãn + thì gộp ở mọi miền; thư vẫn gửi tới địa chỉ nguyên bản.
        assertThat(jdbc.queryForList("SELECT to_email FROM email_outbox ORDER BY to_email", String.class))
                .containsExactlyInAnyOrder("vic.tim+2@gmail.com", "victim+1@gmail.com");
        JsonNode other = body(sendBatch("a", ownerA, batchA, List.of(Map.of("seq", 5, "email", "a.b@example.com"))).andExpect(status().isOk()));
        assertThat(statuses(other)).containsExactly("SENT");
        assertThat(CodeDeliveryService.recipientBucket("a.b+x@example.com")).isEqualTo("a.b@example.com");
    }

    @Test
    void twoCentersPastingTheSameAddressesInOppositeOrderNeverDeadlock() throws Exception {
        // Khoá đếm người nhận được giữ tới lúc commit; xử lý theo thứ tự khoá nên không khoá chéo giữa hai trung tâm.
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'code.send_cooldown_seconds'");
        jdbc.update("UPDATE platform_settings SET value = '100000' WHERE key IN ('code.sends_per_hour', 'code.sends_per_recipient_per_day')");

        for (int round = 0; round < 15; round++) {
            List<Integer> statuses = inParallel(2, i -> {
                List<Map<String, Object>> items = i == 0
                        ? List.of(Map.of("seq", 1, "email", "x@example.com"), Map.of("seq", 2, "email", "y@example.com"))
                        : List.of(Map.of("seq", 1, "email", "y@example.com"), Map.of("seq", 2, "email", "x@example.com"));
                return (i == 0 ? sendBatch("a", ownerA, batchA, items) : sendBatch("b", ownerB, batchB, items))
                        .andReturn().getResponse().getStatus();
            });
            assertThat(statuses).containsOnly(200);
        }
    }

    @Test
    void aCenterThatIsNotActiveCannotSend() throws Exception {
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);

        sendOne("a", ownerA, codeId(batchA, 1), "parent@example.com")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));
        assertThat(count("email_outbox")).isZero();
    }

    // ── Danh sách mã: đã gửi, EXPIRED ────────────────────────────────────────

    @Test
    void theCodeListShowsWhenACodeWasSentWithoutTheAddress() throws Exception {
        sendOne("a", ownerA, codeId(batchA, 1), "parent@example.com").andExpect(status().isOk());

        String list = getAs("a", teacherA, "/api/admin/code-batches/" + batchA + "/codes").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sentCount").value(1)).andExpect(jsonPath("$.items[0].sentAt").isNotEmpty())
                .andExpect(jsonPath("$.items[1].sentCount").value(0)).andExpect(jsonPath("$.items[1].sentAt").isEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain("example.com");
    }

    // ── Gửi theo danh sách: chỉ mã chưa gửi (A3) ──────────────────────────────

    @Test
    void theSendPlanOffersOnlyLiveCodesNoParentHasReceivedYet() throws Exception {
        // Màn gửi mã chỉ gán mã chưa gửi lần nào: mã đã gửi cho nhà này mà gửi tiếp cho nhà khác thì hai nhà cầm một mã.
        sendOne("a", ownerA, codeId(batchA, 1), "parent@example.com").andExpect(status().isOk());
        postAs("a", ownerA, "/api/admin/codes/" + codeId(batchA, 2) + "/cancel", "{}").andExpect(status().isOk());
        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        activate("a", mai, codeId(batchA, 3), true).andExpect(status().isOk());

        String code4 = jdbc.queryForObject("SELECT code FROM activation_codes WHERE id = ?", String.class, codeId(batchA, 4));
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA + "/send-plan").andExpect(status().isOk())
                .andExpect(jsonPath("$.limit").value(100)).andExpect(jsonPath("$.remaining").value(2))
                .andExpect(jsonPath("$.codes[*].seq", contains(4, 5)))
                .andExpect(jsonPath("$.codes[0].code").value(CodeFormat.display(code4)))
                .andExpect(jsonPath("$.exportedAt").isEmpty());
        // Số mã chưa gửi cũng có ở lô (link "Gửi mã cho phụ huynh" chỉ hiện khi còn).
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA).andExpect(jsonPath("$.counts.unsent").value(2))
                .andExpect(jsonPath("$.counts.available").value(3));

        // Trần mỗi lần gửi là setting.
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'code.send_max_per_request'");
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA + "/send-plan")
                .andExpect(jsonPath("$.limit").value(1)).andExpect(jsonPath("$.remaining").value(2)).andExpect(jsonPath("$.codes[*].seq", contains(4)));

        // Đã tải Excel: mã có thể đã phát tay, màn gửi cảnh báo.
        getAs("a", ownerA, "/api/admin/code-batches/" + batchA + "/export.xlsx").andExpect(status().isOk());
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA + "/send-plan").andExpect(jsonPath("$.exportedAt").isNotEmpty());
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA).andExpect(jsonPath("$.exportedAt").isNotEmpty());

        // Khoá bị Moov admin gỡ: kích hoạt sẽ thất bại, nên không còn mã nào để gửi.
        jdbc.update("UPDATE courses SET removed_at = now() WHERE id = ?", courseA);
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA + "/send-plan").andExpect(jsonPath("$.remaining").value(0))
                .andExpect(jsonPath("$.codes").isEmpty());
        jdbc.update("UPDATE courses SET removed_at = NULL WHERE id = ?", courseA);

        // Lô tính từ ngày cấp đã quá hạn: cũng không còn mã.
        jdbc.update("UPDATE code_batches SET validity_from = 'ISSUE', expires_at = now() - interval '1 day' WHERE id = ?", batchA);
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA + "/send-plan").andExpect(jsonPath("$.remaining").value(0));
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA).andExpect(jsonPath("$.counts.unsent").value(0));

        // Lô của trung tâm khác: 404 như không có.
        getAs("a", teacherA, "/api/admin/code-batches/" + batchB + "/send-plan").andExpect(status().isNotFound());
    }

    @Test
    void aListOnlySendsCodesNoParentHasReceivedSoARepeatNeverSendsASecondCode() throws Exception {
        // Mất phản hồi rồi gửi lại đúng danh sách: mã đã đi không gửi lần hai, kể cả hết thời gian chờ.
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'code.send_cooldown_seconds'");
        List<Map<String, Object>> items = List.of(Map.of("seq", 1, "email", "p1@example.com"), Map.of("seq", 2, "email", "p2@example.com"));
        assertThat(statuses(body(sendBatch("a", teacherA, batchA, items).andExpect(status().isOk())))).containsExactly("SENT", "SENT");
        assertThat(statuses(body(sendBatch("a", teacherA, batchA, items).andExpect(status().isOk())))).containsExactly("ALREADY_SENT", "ALREADY_SENT");
        // Mã đã gửi cho nhà khác (người khác vừa gửi) cũng vậy.
        assertThat(statuses(body(sendBatch("a", teacherA, batchA, List.of(Map.of("seq", 1, "email", "other@example.com"))).andExpect(status().isOk()))))
                .containsExactly("ALREADY_SENT");
        assertThat(count("email_outbox")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT sent_count FROM activation_codes WHERE id = ?", Integer.class, codeId(batchA, 1))).isEqualTo(1);
        // Gửi lại cho đúng người là lệnh gửi một mã.
        sendOne("a", teacherA, codeId(batchA, 1), "p1@example.com").andExpect(status().isOk());
        assertThat(count("email_outbox")).isEqualTo(3);
    }

    @Test
    void theSendPlanRunsAFixedNumberOfQueries() throws Exception {
        int few = QueryCounter.count(() -> getAs("a", teacherA, "/api/admin/code-batches/" + batchA + "/send-plan").andExpect(status().isOk()));
        UUID big = createBatch("a", ownerA, courseA, 40, "ACTIVATION");
        int many = QueryCounter.count(() -> getAs("a", teacherA, "/api/admin/code-batches/" + big + "/send-plan").andExpect(status().isOk()));
        assertThat(few).isPositive();
        assertThat(many).isEqualTo(few);
    }

    @Test
    void anActivatedCodeShowsExpiredOnceTheStudentsAccessHasEnded() throws Exception {
        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        activate("a", mai, codeId(batchA, 1), true).andExpect(status().isOk());
        // Khoá sắp hết hạn: mã thứ hai là gia hạn, cần xác nhận.
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '3 days'");
        activate("a", mai, codeId(batchA, 2), false, true).andExpect(status().isOk());

        getAs("a", teacherA, "/api/admin/code-batches/" + batchA).andExpect(jsonPath("$.counts.activated").value(2))
                .andExpect(jsonPath("$.counts.expired").value(0)).andExpect(jsonPath("$.counts.available").value(3));

        // Hạn quyền học qua; mã vẫn ACTIVATED trong DB (không có job), nhưng hiển thị EXPIRED.
        jdbc.update("UPDATE enrollments SET access_start = now() - interval '3 days', access_end = now() - interval '1 day'");
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA).andExpect(jsonPath("$.counts.activated").value(0))
                .andExpect(jsonPath("$.counts.expired").value(2)).andExpect(jsonPath("$.counts.available").value(3));
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA + "/codes").andExpect(jsonPath("$.items[0].status").value("EXPIRED"))
                .andExpect(jsonPath("$.items[1].status").value("EXPIRED")).andExpect(jsonPath("$.items[2].status").value("AVAILABLE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activation_codes WHERE status = 'ACTIVATED'", Long.class)).isEqualTo(2);

        // Gia hạn: access_end lùi lại phía trước thì mã hết EXPIRED.
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '30 days'");
        getAs("a", teacherA, "/api/admin/code-batches/" + batchA).andExpect(jsonPath("$.counts.activated").value(2))
                .andExpect(jsonPath("$.counts.expired").value(0));
    }

    // ── Hỗ trợ ───────────────────────────────────────────────────────────────

    private ResultActions sendOne(String suffix, Cookie by, UUID codeId, String email) throws Exception {
        return postAs(suffix, by, "/api/admin/codes/" + codeId + "/send", json.writeValueAsString(Map.of("email", email)));
    }

    private ResultActions sendBatch(String suffix, Cookie by, UUID batchId, List<Map<String, Object>> items) throws Exception {
        return postAs(suffix, by, "/api/admin/code-batches/" + batchId + "/send", json.writeValueAsString(Map.of("items", items)));
    }

    private ResultActions activate(String suffix, StudentFixtures.Browser by, UUID codeId, boolean acceptTerms) throws Exception {
        return activate(suffix, by, codeId, acceptTerms, false);
    }

    private ResultActions activate(String suffix, StudentFixtures.Browser by, UUID codeId, boolean acceptTerms, boolean confirmRenew) throws Exception {
        String code = jdbc.queryForObject("SELECT code FROM activation_codes WHERE id = ?", String.class, codeId);
        return mvc.perform(post("/api/student/activate").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", code, "acceptTerms", acceptTerms, "confirmRenew", confirmRenew))));
    }

    private static List<String> statuses(JsonNode result) {
        List<String> out = new ArrayList<>();
        result.get("results").forEach(r -> out.add(r.get("result").asText()));
        return out;
    }

    private UUID codeId(UUID batchId, int seq) {
        return jdbc.queryForObject("SELECT id FROM activation_codes WHERE batch_id = ? AND seq = ?", UUID.class, batchId, seq);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, role, "ACTIVE");
        return staff.login(email);
    }

    private UUID createCourse(String suffix, Cookie by, String title) throws Exception {
        return UUID.fromString(body(postAs(suffix, by, "/api/admin/courses", json.writeValueAsString(Map.of("title", title)))
                .andExpect(status().isCreated())).get("id").asText());
    }

    private UUID createBatch(String suffix, Cookie by, UUID courseId, int quantity, String validityFrom) throws Exception {
        Map<String, Object> request = Map.of("courseId", courseId, "quantity", quantity, "durationMonths", 12,
                "validityFrom", validityFrom, "requestId", UUID.randomUUID());
        return UUID.fromString(body(postAs(suffix, by, "/api/admin/code-batches", json.writeValueAsString(request))
                .andExpect(status().isCreated())).get("id").asText());
    }

    private ResultActions postAs(String suffix, Cookie by, String path, String body) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions getAs(String suffix, Cookie by, String path) throws Exception {
        return mvc.perform(get(path).header("X-Forwarded-Host", host(suffix)).cookie(by));
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private interface Task<T> {
        T run(int index) throws Exception;
    }

    private <T> List<T> inParallel(int threads, Task<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.run(index);
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdown();
        }
    }
}
