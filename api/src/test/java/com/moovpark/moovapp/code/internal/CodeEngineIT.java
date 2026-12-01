package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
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

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Code Engine phía trung tâm (plan mục 4.7, case bắt buộc ở mục 7.1): tạo lô trừ credit, thiếu credit, huỷ mã hoàn
 * credit một lần, tranh chấp bằng nhiều thread thật, quyền OWNER/TEACHER, trung tâm A không đụng được dữ liệu của B.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CodeEngineIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String DEFAULT_CREDIT_COST = "{\"OWN\": {\"1\": 1, \"3\": 1, \"6\": 1, \"9\": 1, \"12\": 1}, \"LIBRARY\": {\"1\": 1, \"3\": 1, \"6\": 1, \"9\": 1, \"12\": 1}}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures fixtures;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID courseA;
    UUID courseB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        courseA = createCourse("a", ownerA, "Cambridge Starters");
        courseB = createCourse("b", ownerB, "STEAM 1");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Tạo lô ────────────────────────────────────────────────────────────────

    @Test
    void creatingABatchChargesCreditsInsertsCodesAndLogsTogether() throws Exception {
        fund(centerA, 10);

        JsonNode batch = body(createBatch("a", ownerA, courseA, 4, 12, "ACTIVATION", "Lớp 3A", UUID.randomUUID())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.courseTitle").value("Cambridge Starters"))
                .andExpect(jsonPath("$.label").value("Lớp 3A"))
                .andExpect(jsonPath("$.quantity").value(4))
                .andExpect(jsonPath("$.creditPerCode").value(1))
                .andExpect(jsonPath("$.creditTotal").value(4))
                .andExpect(jsonPath("$.expiresAt").isEmpty())
                .andExpect(jsonPath("$.counts.available").value(4)));
        UUID batchId = UUID.fromString(batch.get("id").asText());

        assertThat(balance(centerA)).isEqualTo(6);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, balance_after, ref_type, ref_id, idempotency_key FROM credit_ledger WHERE entry_type = 'CODE_ISSUE'"))
                .containsEntry("delta", -4).containsEntry("balance_after", 6).containsEntry("ref_type", "code_batch")
                .containsEntry("ref_id", batchId.toString()).containsEntry("idempotency_key", "code-issue:" + batchId);
        List<Map<String, Object>> codes = jdbc.queryForList("SELECT seq, code, status, center_id FROM activation_codes WHERE batch_id = ? ORDER BY seq", batchId);
        assertThat(codes).extracting(r -> r.get("seq")).containsExactly(1, 2, 3, 4);
        assertThat(codes).allSatisfy(r -> {
            assertThat((String) r.get("code")).matches("[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{16}");
            assertThat(r).containsEntry("status", "AVAILABLE").containsEntry("center_id", centerA);
        });
        assertThat(jdbc.queryForMap("SELECT actor_type, center_id, target_id, payload->>'creditTotal' AS total FROM audit_log WHERE action = 'code.batch_create'"))
                .containsEntry("actor_type", "STAFF").containsEntry("center_id", centerA)
                .containsEntry("target_id", batchId.toString()).containsEntry("total", "4");
        assertLedgerConsistent(centerA);
    }

    @Test
    void notEnoughCreditRejectsTheWholeBatchAndChangesNothing() throws Exception {
        fund(centerA, 3);

        createBatch("a", ownerA, courseA, 5, 12, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_CREDIT"));

        assertThat(balance(centerA)).isEqualTo(3);
        assertThat(count("code_batches")).isZero();
        assertThat(count("activation_codes")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credit_ledger WHERE entry_type = 'CODE_ISSUE'", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'code.batch_create'", Long.class)).isZero();
    }

    @Test
    void priceAndBatchLimitComeFromSettingsAndThePriceIsSnapshotted() throws Exception {
        fund(centerA, 100);
        jdbc.update("UPDATE platform_settings SET value = '{\"OWN\": {\"3\": 1, \"6\": 3, \"12\": 5}, \"LIBRARY\": {\"3\": 1, \"6\": 1, \"12\": 1}}' WHERE key = 'code.credit_cost'");
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'code.max_per_batch'");

        createBatch("a", ownerA, courseA, 6, 6, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BATCH_TOO_LARGE"));
        JsonNode batch = body(createBatch("a", ownerA, courseA, 4, 6, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isCreated()).andExpect(jsonPath("$.creditPerCode").value(3)).andExpect(jsonPath("$.creditTotal").value(12)));
        assertThat(balance(centerA)).isEqualTo(88);

        // Moov tăng giá sau khi lô đã tạo: huỷ mã vẫn hoàn đúng 3 credit đã trừ cho mã đó.
        jdbc.update("UPDATE platform_settings SET value = '{\"OWN\": {\"3\": 9, \"6\": 9, \"12\": 9}, \"LIBRARY\": {\"3\": 1, \"6\": 1, \"12\": 1}}' WHERE key = 'code.credit_cost'");
        cancel("a", ownerA, firstCode(batch)).andExpect(status().isOk()).andExpect(jsonPath("$.refundedCredits").value(3));
        assertThat(balance(centerA)).isEqualTo(91);
        assertLedgerConsistent(centerA);
    }

    @Test
    void aFreeBatchWritesNoLedgerLine() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '{\"OWN\": {\"3\": 0, \"6\": 0, \"12\": 0}, \"LIBRARY\": {\"3\": 1, \"6\": 1, \"12\": 1}}' WHERE key = 'code.credit_cost'");

        JsonNode batch = body(createBatch("a", ownerA, courseA, 2, 3, "ACTIVATION", null, UUID.randomUUID()).andExpect(status().isCreated()));
        cancel("a", ownerA, firstCode(batch)).andExpect(status().isOk()).andExpect(jsonPath("$.refundedCredits").value(0));

        assertThat(count("credit_ledger")).isZero();
        assertThat(balance(centerA)).isZero();

        // Miễn phí vẫn không qua được cờ khoá tạo mã.
        jdbc.update("UPDATE centers SET code_issuing_blocked = true WHERE id = ?", centerA);
        createBatch("a", ownerA, courseA, 1, 3, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_ISSUING_BLOCKED"));
    }

    @Test
    void aCenterThatIsNotActiveOrIsBlockedCannotIssueCodes() throws Exception {
        fund(centerA, 10);

        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        createBatch("a", ownerA, courseA, 1, 12, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));
        jdbc.update("UPDATE centers SET status = 'CLOSED' WHERE id = ?", centerA);
        createBatch("a", ownerA, courseA, 1, 12, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));

        jdbc.update("UPDATE centers SET status = 'ACTIVE', code_issuing_blocked = true WHERE id = ?", centerA);
        createBatch("a", ownerA, courseA, 1, 12, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_ISSUING_BLOCKED"));

        assertThat(balance(centerA)).isEqualTo(10);
        assertThat(count("code_batches")).isZero();
    }

    /** C1: thời hạn 1, 3, 6, 9, 12 tháng, mã vẫn 1 credit cho mọi thời hạn. */
    @Test
    void batchesOfOneAndNineMonthsAreAcceptedAndChargeOneCreditPerCode() throws Exception {
        fund(centerA, 10);

        for (int months : new int[] {1, 9}) {
            createBatch("a", ownerA, courseA, 2, months, "ACTIVATION", null, UUID.randomUUID())
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.creditPerCode").value(1)).andExpect(jsonPath("$.creditTotal").value(2));
        }
        assertThat(balance(centerA)).isEqualTo(6);
        assertThat(jdbc.queryForList("SELECT duration_months FROM code_batches ORDER BY duration_months", Integer.class)).containsExactly(1, 9);
        // Hạn tính từ lúc phát: 1 tháng.
        createBatch("a", ownerA, courseA, 1, 1, "ISSUE", null, UUID.randomUUID()).andExpect(status().isCreated()).andExpect(jsonPath("$.expiresAt").isNotEmpty());
        // Không có 2, 7, 10, 11 tháng.
        for (int months : new int[] {2, 5, 7, 10, 11}) {
            createBatch("a", ownerA, courseA, 1, months, "ACTIVATION", null, UUID.randomUUID())
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DURATION"));
        }
        createBatch("a", ownerA, courseA, 1, 0, "ACTIVATION", null, UUID.randomUUID()).andExpect(status().isBadRequest());
        createBatch("a", ownerA, courseA, 1, 13, "ACTIVATION", null, UUID.randomUUID()).andExpect(status().isBadRequest());
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        fund(centerA, 10);

        createBatch("a", ownerA, courseA, 1, 4, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DURATION"));
        createBatch("a", ownerA, courseA, 0, 12, "ACTIVATION", null, UUID.randomUUID()).andExpect(status().isBadRequest());
        createBatch("a", ownerA, courseA, 1, 12, "SOMETIME", null, UUID.randomUUID()).andExpect(status().isBadRequest());
        createBatch("a", ownerA, UUID.randomUUID(), 1, 12, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));

        assertThat(balance(centerA)).isEqualTo(10);
    }

    @Test
    void aBatchCountedFromIssueDateExpiresAndItsUnusedCodesCanStillBeCancelled() throws Exception {
        fund(centerA, 10);
        JsonNode batch = body(createBatch("a", ownerA, courseA, 3, 12, "ISSUE", null, UUID.randomUUID()).andExpect(status().isCreated()));
        UUID batchId = UUID.fromString(batch.get("id").asText());
        Instant expiresAt = Instant.parse(batch.get("expiresAt").asText());
        assertThat(expiresAt).isBetween(OffsetDateTime.now(ZoneOffset.UTC).plusMonths(12).minusMinutes(5).toInstant(),
                OffsetDateTime.now(ZoneOffset.UTC).plusMonths(12).plusMinutes(5).toInstant());

        jdbc.update("UPDATE code_batches SET expires_at = now() - interval '1 day' WHERE id = ?", batchId);

        getAs("a", ownerA, "/api/admin/code-batches/" + batchId).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.available").value(0)).andExpect(jsonPath("$.counts.expired").value(3));
        getAs("a", ownerA, "/api/admin/code-batches/" + batchId + "/codes").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("EXPIRED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activation_codes WHERE status = 'AVAILABLE'", Long.class))
                .as("EXPIRED tính lúc đọc, không ghi vào DB").isEqualTo(3);

        cancel("a", ownerA, firstCode(batch)).andExpect(status().isOk()).andExpect(jsonPath("$.refundedCredits").value(1));
        assertThat(balance(centerA)).isEqualTo(8);
    }

    // ── Gửi lặp và tranh chấp ─────────────────────────────────────────────────

    @Test
    void resendingTheSameRequestReturnsTheSameBatchAndChargesOnce() throws Exception {
        fund(centerA, 10);
        UUID requestId = UUID.randomUUID();

        String first = body(createBatch("a", ownerA, courseA, 3, 12, "ACTIVATION", "3A", requestId).andExpect(status().isCreated())).get("id").asText();
        createBatch("a", ownerA, courseA, 3, 12, "ACTIVATION", "3A", requestId).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(first));
        createBatch("a", ownerA, courseA, 5, 12, "ACTIVATION", "3A", requestId)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        assertThat(balance(centerA)).isEqualTo(7);
        assertThat(count("code_batches")).isEqualTo(1);
        assertThat(count("activation_codes")).isEqualTo(3);
    }

    @Test
    void parallelRequestsWithTheSameRequestIdCreateOneBatch() throws Exception {
        fund(centerA, 100);
        UUID requestId = UUID.randomUUID();

        List<Integer> statuses = inParallel(4, () -> createBatch("a", ownerA, courseA, 5, 12, "ACTIVATION", null, requestId)
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(201, 200).filteredOn(s -> s == 201).hasSize(1);
        assertThat(count("code_batches")).isEqualTo(1);
        assertThat(count("activation_codes")).isEqualTo(5);
        assertThat(balance(centerA)).isEqualTo(95);
        assertLedgerConsistent(centerA);
    }

    @Test
    void parallelBatchesNeverSpendMoreThanTheBalance() throws Exception {
        fund(centerA, 5);

        List<Integer> statuses = inParallel(4, () -> createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())
                .andReturn().getResponse().getStatus());

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(2);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(2);
        assertThat(balance(centerA)).isEqualTo(1);
        assertThat(count("activation_codes")).isEqualTo(4);
        assertLedgerConsistent(centerA);
    }

    // ── Huỷ mã ────────────────────────────────────────────────────────────────

    @Test
    void cancellingTwiceRefundsOnce() throws Exception {
        fund(centerA, 10);
        UUID code = firstCode(body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())));

        cancel("a", ownerA, code).andExpect(status().isOk())
                .andExpect(jsonPath("$.refundedCredits").value(1)).andExpect(jsonPath("$.code.status").value("CANCELLED"));
        cancel("a", ownerA, code).andExpect(status().isOk()).andExpect(jsonPath("$.refundedCredits").value(0));

        assertThat(balance(centerA)).isEqualTo(9);
        assertThat(jdbc.queryForMap("SELECT delta, idempotency_key, ref_id FROM credit_ledger WHERE entry_type = 'CODE_CANCEL_REFUND'"))
                .containsEntry("delta", 1).containsEntry("idempotency_key", "code-cancel:" + code).containsEntry("ref_id", code.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'code.cancel'", Long.class)).isEqualTo(1);
        assertLedgerConsistent(centerA);
    }

    @Test
    void parallelCancelsRefundOnce() throws Exception {
        fund(centerA, 10);
        UUID code = firstCode(body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())));

        List<Integer> refunds = inParallel(4, () -> body(cancel("a", ownerA, code).andExpect(status().isOk())).get("refundedCredits").asInt());

        assertThat(refunds).containsExactlyInAnyOrder(1, 0, 0, 0);
        assertThat(balance(centerA)).isEqualTo(9);
        assertLedgerConsistent(centerA);
    }

    @Test
    void anActivatedCodeCannotBeCancelled() throws Exception {
        fund(centerA, 10);
        UUID code = firstCode(body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())));
        jdbc.update("UPDATE activation_codes SET status = 'ACTIVATED', activated_at = now() WHERE id = ?", code);

        cancel("a", ownerA, code).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_ALREADY_ACTIVATED"));

        assertThat(balance(centerA)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT status FROM activation_codes WHERE id = ?", String.class, code)).isEqualTo("ACTIVATED");
    }

    /** Trung tâm tạm ngưng hay đóng thì sổ credit và trạng thái mã đứng yên (rà soát bảo mật 16/11). */
    @Test
    void cancellingIsRefusedWhileTheCenterIsNotActive() throws Exception {
        fund(centerA, 10);
        UUID code = firstCode(body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())));

        for (String status : new String[] {"SUSPENDED", "CLOSED"}) {
            jdbc.update("UPDATE centers SET status = ? WHERE id = ?", status, centerA);
            cancel("a", ownerA, code).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));
        }

        assertThat(jdbc.queryForObject("SELECT status FROM activation_codes WHERE id = ?", String.class, code)).isEqualTo("AVAILABLE");
        assertThat(balance(centerA)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'code.cancel'", Long.class)).isZero();

        jdbc.update("UPDATE centers SET status = 'ACTIVE' WHERE id = ?", centerA);
        cancel("a", ownerA, code).andExpect(status().isOk()).andExpect(jsonPath("$.refundedCredits").value(1));
        assertThat(balance(centerA)).isEqualTo(9);
    }

    // ── Xem ───────────────────────────────────────────────────────────────────

    @Test
    void batchesCarryTheirNumberAndCreatorAndCanBeFoundByLabelNumberOrCode() throws Exception {
        fund(centerA, 20);
        JsonNode first = body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", "Lớp Movers K12", UUID.randomUUID()));
        JsonNode second = body(createBatch("a", ownerA, courseA, 3, 6, "ACTIVATION", null, UUID.randomUUID()));
        // Số thứ tự theo trung tâm, bắt đầu từ 1; người tạo là người đã nhận lời ở trung tâm này.
        assertThat(first.get("number").asInt()).isEqualTo(1);
        assertThat(second.get("number").asInt()).isEqualTo(2);
        getAs("a", teacherA, "/api/admin/code-batches").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].number").value(2)).andExpect(jsonPath("$.items[1].number").value(1))
                .andExpect(jsonPath("$.items[1].createdByName").isNotEmpty());
        // Tìm theo ghi chú (không phân biệt hoa thường), số lô (có hay không số 0 đứng đầu), hoặc đúng một mã (có hay không gạch).
        getAs("a", teacherA, "/api/admin/code-batches?q=movers").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].number").value(1));
        getAs("a", teacherA, "/api/admin/code-batches?q=0002").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].number").value(2));
        // "2" khớp cả số lô 2 lẫn ghi chú "K12" của lô 1.
        getAs("a", teacherA, "/api/admin/code-batches?q=2").andExpect(jsonPath("$.total").value(2));
        String code = jdbc.queryForObject("SELECT code FROM activation_codes WHERE batch_id = ? ORDER BY seq LIMIT 1", String.class, UUID.fromString(second.get("id").asText()));
        getAs("a", teacherA, "/api/admin/code-batches?q=" + code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8, 12) + "-" + code.substring(12))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].number").value(2));
        getAs("a", teacherA, "/api/admin/code-batches?q=khong-co-lo-nay").andExpect(jsonPath("$.total").value(0));
        // Dấu % và _ trong ô tìm là chữ thường, không phải ký tự đại diện.
        getAs("a", teacherA, "/api/admin/code-batches?q=%25").andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void theCodesOfABatchCanBeFilteredByStatusAndSearchedByCode() throws Exception {
        fund(centerA, 20);
        JsonNode batch = body(createBatch("a", ownerA, courseA, 3, 12, "ACTIVATION", null, UUID.randomUUID()));
        String id = batch.get("id").asText();
        cancel("a", ownerA, firstCode(batch)).andExpect(status().isOk());
        String path = "/api/admin/code-batches/" + id + "/codes";
        // `total` là số mã khớp bộ lọc (phân trang đúng), không phải số mã của lô.
        getAs("a", teacherA, path).andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.items[0].student").doesNotExist());
        getAs("a", teacherA, path + "?status=CANCELLED").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].status").value("CANCELLED"));
        getAs("a", teacherA, path + "?status=AVAILABLE").andExpect(jsonPath("$.total").value(2));
        getAs("a", teacherA, path + "?status=ACTIVATED").andExpect(jsonPath("$.total").value(0));
        getAs("a", teacherA, path + "?status=EXPIRED").andExpect(jsonPath("$.total").value(0));
        getAs("a", teacherA, path + "?status=NONSENSE").andExpect(status().isBadRequest());
        String code = jdbc.queryForObject("SELECT code FROM activation_codes WHERE batch_id = ? ORDER BY seq DESC LIMIT 1", String.class, UUID.fromString(id));
        getAs("a", teacherA, path + "?q=" + code.substring(0, 8) + "-" + code.substring(8)).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].seq").value(3));
        // Lô đã hết hạn (tính từ ngày cấp): mã chưa dùng hiển thị EXPIRED và lọc được theo đó.
        jdbc.update("UPDATE code_batches SET validity_from = 'ISSUE', expires_at = now() - interval '1 day' WHERE id = ?", UUID.fromString(id));
        getAs("a", teacherA, path + "?status=EXPIRED").andExpect(jsonPath("$.total").value(2));
    }

    /**
     * Danh sách mã bản rõ là bí mật như file xuất (rà soát bảo mật 16/11): lần xem đầu của một giáo viên với một lô trong giờ có
     * audit_log và tính một lượt vào hạn mức xuất 30/giờ của trung tâm; các trang sau của cùng lô không tính nữa.
     */
    @Test
    void listingCodesIsAuditedOncePerTeacherAndBatchPerHourAndCountsTowardTheExportCap() throws Exception {
        fund(centerA, 20);
        UUID first = UUID.fromString(body(createBatch("a", ownerA, courseA, 3, 12, "ACTIVATION", null, UUID.randomUUID())).get("id").asText());
        UUID second = UUID.fromString(body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())).get("id").asText());

        getAs("a", teacherA, "/api/admin/code-batches/" + first + "/codes?size=2").andExpect(status().isOk());
        getAs("a", teacherA, "/api/admin/code-batches/" + first + "/codes?page=1&size=2").andExpect(status().isOk());
        assertThat(count("audit_log WHERE action = 'code.list'")).as("hai trang của một lô là một lần xem").isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT target_id, payload->>'codes' AS codes FROM audit_log WHERE action = 'code.list'"))
                .containsEntry("target_id", first.toString()).containsEntry("codes", "3");

        getAs("a", teacherA, "/api/admin/code-batches/" + second + "/codes").andExpect(status().isOk());
        getAs("a", ownerA, "/api/admin/code-batches/" + first + "/codes").andExpect(status().isOk());
        assertThat(count("audit_log WHERE action = 'code.list'")).as("lô khác và người xem khác tính riêng").isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT hits FROM rate_limits WHERE limit_key = ?", Integer.class, "code-export:" + centerA)).isEqualTo(3);
    }

    @Test
    void listingCodesIsRefusedOnceTheCenterUsedItsHourlyViewsAndLeavesNoAuditRow() throws Exception {
        fund(centerA, 10);
        UUID batch = UUID.fromString(body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())).get("id").asText());
        jdbc.update("INSERT INTO rate_limits (limit_key, hits, window_start) VALUES (?, 30, now())", "code-export:" + centerA);

        getAs("a", teacherA, "/api/admin/code-batches/" + batch + "/codes").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        assertThat(count("audit_log WHERE action = 'code.list'")).as("lượt bị từ chối không để lại dòng đã xem").isZero();

        // Lượt bị từ chối trả lại chỗ của mình: hết hạn mức thì xem được ngay, không bị coi là "đã xem trong giờ".
        jdbc.update("DELETE FROM rate_limits WHERE limit_key = ?", "code-export:" + centerA);
        getAs("a", teacherA, "/api/admin/code-batches/" + batch + "/codes").andExpect(status().isOk());
        assertThat(count("audit_log WHERE action = 'code.list'")).isEqualTo(1);
    }

    /**
     * Hai yêu cầu song song không được đẩy nhau thành "đã xem" mà chưa ghi nhật ký hay chưa tính hạn mức (lỗ hổng của lease dựa trên
     * bộ đếm cộng cả khi từ chối): hết hạn mức thì MỌI yêu cầu đều bị từ chối, không ai nhận được mã bản rõ.
     */
    @Test
    void parallelListingsWhenTheQuotaIsUsedUpAreAllRefusedAndNoneLeaksCodes() throws Exception {
        fund(centerA, 10);
        UUID batch = UUID.fromString(body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())).get("id").asText());
        jdbc.update("INSERT INTO rate_limits (limit_key, hits, window_start) VALUES (?, 30, now())", "code-export:" + centerA);

        List<Integer> statuses = inParallel(8, () -> getAs("a", teacherA, "/api/admin/code-batches/" + batch + "/codes").andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(429);
        assertThat(count("audit_log WHERE action = 'code.list'")).isZero();
        // Không để lại trạng thái "đã xem": hết lượt mới là xem được, và lúc đó có nhật ký.
        jdbc.update("DELETE FROM rate_limits WHERE limit_key = ?", "code-export:" + centerA);
        getAs("a", teacherA, "/api/admin/code-batches/" + batch + "/codes").andExpect(status().isOk());
        assertThat(count("audit_log WHERE action = 'code.list'")).isEqualTo(1);
    }

    @Test
    void parallelFirstListingsAreAllServedAndAuditedAtLeastOnce() throws Exception {
        fund(centerA, 10);
        UUID batch = UUID.fromString(body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID())).get("id").asText());

        List<Integer> statuses = inParallel(8, () -> getAs("a", teacherA, "/api/admin/code-batches/" + batch + "/codes").andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(200);
        long audited = count("audit_log WHERE action = 'code.list'");
        assertThat(audited).as("ghi dư khi song song là chấp nhận được, ghi thiếu thì không").isBetween(1L, 8L);
        // Từ đây lease đã giữ: xem tiếp không ghi thêm.
        getAs("a", teacherA, "/api/admin/code-batches/" + batch + "/codes").andExpect(status().isOk());
        assertThat(count("audit_log WHERE action = 'code.list'")).isEqualTo(audited);
    }

    @Test
    void listingTheCodesOfAnUnknownBatchIs404AndCostsNoQuota() throws Exception {
        getAs("a", teacherA, "/api/admin/code-batches/" + UUID.randomUUID() + "/codes").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CODE_BATCH_NOT_FOUND"));

        assertThat(jdbc.queryForList("SELECT hits FROM rate_limits WHERE limit_key = ?", Integer.class, "code-export:" + centerA)).isEmpty();
        assertThat(jdbc.queryForList("SELECT limit_key FROM rate_limits WHERE limit_key LIKE 'code-view:%'", String.class))
                .as("id lô bậy không tạo dòng đếm nào (đọc, không ghi)").isEmpty();
        assertThat(count("audit_log WHERE action = 'code.list'")).isZero();
    }

    @Test
    void codesArePagedInPrintOrderAndShownGroupedByFour() throws Exception {
        fund(centerA, 200);
        UUID batchId = UUID.fromString(body(createBatch("a", ownerA, courseA, 150, 12, "ACTIVATION", null, UUID.randomUUID())).get("id").asText());

        JsonNode page = body(getAs("a", teacherA, "/api/admin/code-batches/" + batchId + "/codes?size=100000").andExpect(status().isOk()));
        assertThat(page.get("total").asLong()).isEqualTo(150);
        assertThat(page.get("items")).hasSize(100);
        assertThat(page.get("items").get(0).get("seq").asInt()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("code").asText()).matches("[2-9A-HJ-NP-Z]{4}(-[2-9A-HJ-NP-Z]{4}){3}");
        getAs("a", teacherA, "/api/admin/code-batches/" + batchId + "/codes?page=1&size=100")
                .andExpect(jsonPath("$.items.length()").value(50)).andExpect(jsonPath("$.items[0].seq").value(101));
    }

    @Test
    void theBatchListShowsCountsByStatusNewestFirst() throws Exception {
        fund(centerA, 20);
        JsonNode older = body(createBatch("a", ownerA, courseA, 3, 12, "ACTIVATION", "cũ", UUID.randomUUID()));
        createBatch("a", ownerA, courseA, 2, 6, "ACTIVATION", "mới", UUID.randomUUID()).andExpect(status().isCreated());
        cancel("a", ownerA, firstCode(older)).andExpect(status().isOk());
        jdbc.update("UPDATE activation_codes SET status = 'ACTIVATED', activated_at = now() WHERE batch_id = ? AND seq = 2",
                UUID.fromString(older.get("id").asText()));

        getAs("a", teacherA, "/api/admin/code-batches").andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].label").value("mới"))
                .andExpect(jsonPath("$.items[1].label").value("cũ"))
                .andExpect(jsonPath("$.items[1].courseTitle").value("Cambridge Starters"))
                .andExpect(jsonPath("$.items[1].counts.available").value(1))
                .andExpect(jsonPath("$.items[1].counts.activated").value(1))
                .andExpect(jsonPath("$.items[1].counts.cancelled").value(1));
    }

    @Test
    void optionsShowBalanceLimitAndPrices() throws Exception {
        fund(centerA, 7);

        getAs("a", ownerA, "/api/admin/code-batches/options").andExpect(status().isOk())
                .andExpect(jsonPath("$.creditBalance").value(7))
                .andExpect(jsonPath("$.maxPerBatch").value(1000))
                .andExpect(jsonPath("$.creditCost.OWN.12").value(1));
    }

    // ── Quyền ─────────────────────────────────────────────────────────────────

    @Test
    void aTeacherSeesCodesAndCreatesCoursesButCannotSpendOrRefundCredits() throws Exception {
        fund(centerA, 10);
        JsonNode batch = body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID()));
        String batchId = batch.get("id").asText();

        getAs("a", teacherA, "/api/admin/code-batches").andExpect(status().isOk());
        getAs("a", teacherA, "/api/admin/code-batches/" + batchId).andExpect(status().isOk());
        getAs("a", teacherA, "/api/admin/code-batches/" + batchId + "/codes").andExpect(status().isOk());
        postAs("a", teacherA, "/api/admin/courses", "{\"title\":\"Do giáo viên tạo\"}").andExpect(status().isCreated());

        createBatch("a", teacherA, courseA, 1, 12, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        cancel("a", teacherA, firstCode(batch)).andExpect(status().isForbidden());
        getAs("a", teacherA, "/api/admin/code-batches/options").andExpect(status().isForbidden());

        assertThat(balance(centerA)).isEqualTo(8);
    }

    @Test
    void centerACannotReadOrChangeCenterBsCodesOrCourses() throws Exception {
        fund(centerA, 10);
        fund(centerB, 10);
        JsonNode batchA = body(createBatch("a", ownerA, courseA, 2, 12, "ACTIVATION", null, UUID.randomUUID()));
        String batchIdA = batchA.get("id").asText();
        UUID codeA = firstCode(batchA);

        // Chủ trung tâm B, trên host của B, dùng id của A: như không tồn tại.
        getAs("b", ownerB, "/api/admin/code-batches").andExpect(jsonPath("$.total").value(0));
        getAs("b", ownerB, "/api/admin/code-batches/" + batchIdA).andExpect(status().isNotFound());
        getAs("b", ownerB, "/api/admin/code-batches/" + batchIdA + "/codes").andExpect(status().isNotFound());
        cancel("b", ownerB, codeA).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_NOT_FOUND"));
        createBatch("b", ownerB, courseA, 1, 12, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        getAs("b", ownerB, "/api/admin/courses").andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(courseB.toString()));

        // Chủ trung tâm B mở host của A: không phải thành viên.
        for (String path : List.of("/api/admin/code-batches", "/api/admin/code-batches/" + batchIdA,
                "/api/admin/code-batches/" + batchIdA + "/codes", "/api/admin/code-batches/options", "/api/admin/courses")) {
            getAs("a", ownerB, path).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        }
        cancel("a", ownerB, codeA).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        createBatch("a", ownerB, courseA, 1, 12, "ACTIVATION", null, UUID.randomUUID())
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        postAs("a", ownerB, "/api/admin/courses", "{\"title\":\"x\"}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));

        assertThat(jdbc.queryForObject("SELECT status FROM activation_codes WHERE id = ?", String.class, codeA)).isEqualTo("AVAILABLE");
        assertThat(balance(centerA)).isEqualTo(8);
        assertThat(balance(centerB)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Long.class, centerA)).isEqualTo(1);
    }

    @Test
    void coursesAreListedNewestFirstAndNeedATitle() throws Exception {
        createCourse("a", teacherA, "Khoá thứ hai");
        postAs("a", ownerA, "/api/admin/courses", "{\"title\":\"   \"}").andExpect(status().isBadRequest());

        getAs("a", teacherA, "/api/admin/courses").andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].title").value("Khoá thứ hai"))
                .andExpect(jsonPath("$.items[0].source").value("OWN"));
    }

    // ── Tiện ích ──────────────────────────────────────────────────────────────

    private static String host(String centerSuffix) {
        return "center-" + centerSuffix + ".app.moovpark.com";
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private UUID createCourse(String centerSuffix, Cookie by, String title) throws Exception {
        return UUID.fromString(body(postAs(centerSuffix, by, "/api/admin/courses", json.writeValueAsString(Map.of("title", title)))
                .andExpect(status().isCreated())).get("id").asText());
    }

    private ResultActions createBatch(String centerSuffix, Cookie by, UUID courseId, int quantity, int months, String validityFrom,
                                      String label, UUID requestId) throws Exception {
        Map<String, Object> request = new java.util.HashMap<>();
        request.put("courseId", courseId);
        request.put("quantity", quantity);
        request.put("durationMonths", months);
        request.put("validityFrom", validityFrom);
        request.put("label", label);
        request.put("requestId", requestId);
        return postAs(centerSuffix, by, "/api/admin/code-batches", json.writeValueAsString(request));
    }

    private ResultActions cancel(String centerSuffix, Cookie by, UUID codeId) throws Exception {
        return postAs(centerSuffix, by, "/api/admin/codes/" + codeId + "/cancel", "");
    }

    private ResultActions postAs(String centerSuffix, Cookie by, String path, String body) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host(centerSuffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions getAs(String centerSuffix, Cookie by, String path) throws Exception {
        return mvc.perform(get(path).header("X-Forwarded-Host", host(centerSuffix)).cookie(by));
    }

    private UUID firstCode(JsonNode batch) {
        return jdbc.queryForObject("SELECT id FROM activation_codes WHERE batch_id = ? AND seq = 1", UUID.class,
                UUID.fromString(batch.get("id").asText()));
    }

    /** Nạp credit theo đúng bất biến của sổ: số dư mới bằng dòng sổ có balance_after. */
    private void fund(UUID centerId, int credits) {
        int after = jdbc.queryForObject("UPDATE centers SET credit_balance = credit_balance + ? WHERE id = ? RETURNING credit_balance",
                Integer.class, credits, centerId);
        jdbc.update("INSERT INTO credit_ledger (center_id, entry_type, delta, balance_after, idempotency_key) VALUES (?, 'TOPUP', ?, ?, ?)",
                centerId, credits, after, "test-topup:" + UUID.randomUUID());
    }

    /** Bất biến của sổ (AGENTS.md, "Sổ credit"): số dư = tổng delta, mỗi balance_after = tổng delta tới dòng đó. */
    private void assertLedgerConsistent(UUID centerId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT delta, balance_after FROM credit_ledger WHERE center_id = ? ORDER BY id", centerId);
        int running = 0;
        for (Map<String, Object> row : rows) {
            running += (Integer) row.get("delta");
            assertThat(row.get("balance_after")).isEqualTo(running);
        }
        assertThat(balance(centerId)).isEqualTo(running);
    }

    private int balance(UUID centerId) {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'code.credit_cost'", DEFAULT_CREDIT_COST);
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'code.max_per_batch'");
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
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
