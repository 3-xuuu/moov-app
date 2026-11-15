package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import com.moovpark.moovapp.testsupport.QueryCounter;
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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ví &amp; Thanh toán của trung tâm (A4, Figma V5-02): số dư, nạp và dùng trong tháng, mức nạp tối thiểu, sổ credit ghép chi
 * tiết (lô, số thứ tự mã, đơn nạp, lý do Moov) mà không lộ nhân sự Moov; chỉ OWNER; trung tâm A không đọc được ví của B.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WalletIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String CREDIT_COST = "{\"OWN\": {\"3\": 1, \"6\": 1, \"12\": 1}, \"LIBRARY\": {\"3\": 1, \"6\": 1, \"12\": 1}}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures fixtures;
    String originalMinTopup;
    String originalCreditCost;
    UUID centerA;
    UUID centerB;
    UUID ownerAId;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        originalMinTopup = jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'min_topup'", String.class);
        originalCreditCost = jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'code.credit_cost'", String.class);
        jdbc.update("UPDATE platform_settings SET value = '{\"period\": \"MONTH\", \"credits\": 50, \"grace_days\": 30}' WHERE key = 'min_topup'");
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'code.credit_cost'", CREDIT_COST);
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerAId = fixtures.createStaff("owner-a@example.com", "NONE");
        jdbc.update("UPDATE staff_users SET full_name = 'Hoàng Thảo' WHERE id = ?", ownerAId);
        fixtures.addMember(centerA, ownerAId, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'min_topup'", originalMinTopup);
        jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb) WHERE key = 'code.credit_cost'", originalCreditCost);
    }

    @Test
    void theWalletShowsTheBalanceThisMonthAndTheNextMinimumTopUp() throws Exception {
        topUp(centerA, 200, ownerAId);
        UUID course = createCourse("a", ownerA, "Cambridge Movers");
        createBatch("a", ownerA, course, 10, "Lớp 3A").andExpect(status().isCreated());

        LocalDate created = jdbc.queryForObject("SELECT created_at FROM centers WHERE id = ?", java.sql.Timestamp.class, centerA)
                .toInstant().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
        getAs("a", ownerA, "/api/admin/wallet").andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(190))
                .andExpect(jsonPath("$.toppedUpThisMonth").value(200))
                .andExpect(jsonPath("$.spentThisMonth").value(10))
                .andExpect(jsonPath("$.codeIssuingBlocked").value(false))
                .andExpect(jsonPath("$.minTopup.periodCredits").value(50))
                .andExpect(jsonPath("$.minTopup.period").value("MONTH"))
                .andExpect(jsonPath("$.minTopup.toppedUp").value(200))
                // Kỳ đầu kết thúc sau 1 tháng, hạn thêm 30 ngày; đã nạp trước đủ nên không thiếu.
                .andExpect(jsonPath("$.minTopup.shortfall").value(0))
                .andExpect(jsonPath("$.minTopup.overdue").value(false))
                .andExpect(jsonPath("$.minTopup.deadline").value(created.plusMonths(1).plusDays(30).toString()));
    }

    @Test
    void anOverdueMinimumIsReportedWithTheShortfallAndTheBlockReachesTheBatchForm() throws Exception {
        jdbc.update("UPDATE centers SET created_at = now() - interval '70 days' WHERE id = ?", centerA);
        topUp(centerA, 20, ownerAId);
        // Cờ do job đặt (job tắt trong test): giả lập trạng thái đã khoá.
        jdbc.update("UPDATE centers SET code_issuing_blocked = true, code_issuing_blocked_reason = 'MIN_TOPUP' WHERE id = ?", centerA);

        getAs("a", ownerA, "/api/admin/wallet").andExpect(status().isOk())
                .andExpect(jsonPath("$.codeIssuingBlocked").value(true))
                .andExpect(jsonPath("$.blockedReason").value("MIN_TOPUP"))
                .andExpect(jsonPath("$.minTopup.overdue").value(true))
                .andExpect(jsonPath("$.minTopup.shortfall").value(30));
        getAs("a", ownerA, "/api/admin/code-batches/options").andExpect(status().isOk())
                .andExpect(jsonPath("$.creditBalance").value(20))
                .andExpect(jsonPath("$.codeIssuingBlocked").value(true))
                .andExpect(jsonPath("$.blockedReason").value("MIN_TOPUP"));
        getAs("b", ownerB, "/api/admin/code-batches/options").andExpect(jsonPath("$.codeIssuingBlocked").value(false));

        // Được miễn thì không còn thiếu gì, kể cả khi cờ cũ chưa được gỡ.
        jdbc.update("UPDATE centers SET min_topup_exempt = true WHERE id = ?", centerA);
        getAs("a", ownerA, "/api/admin/wallet").andExpect(jsonPath("$.minTopup.exempt").value(true))
                .andExpect(jsonPath("$.minTopup.shortfall").value(0)).andExpect(jsonPath("$.minTopup.deadline").isEmpty());
        // Quy định tắt.
        jdbc.update("UPDATE platform_settings SET value = '{\"period\": \"MONTH\", \"credits\": 0, \"grace_days\": 30}' WHERE key = 'min_topup'");
        getAs("a", ownerA, "/api/admin/wallet").andExpect(jsonPath("$.minTopup.periodCredits").value(0));
    }

    @Test
    void theLedgerJoinsDetailsAndNeverNamesMoovStaff() throws Exception {
        UUID order = topUp(centerA, 100, ownerAId);
        UUID course = createCourse("a", ownerA, "Cambridge Movers");
        JsonNode batch = body(createBatch("a", ownerA, course, 3, "Lớp 3A").andExpect(status().isCreated()));
        UUID batchId = UUID.fromString(batch.get("id").asText());
        UUID secondCode = jdbc.queryForObject("SELECT id FROM activation_codes WHERE batch_id = ? AND seq = 2", UUID.class, batchId);
        postAs("a", ownerA, "/api/admin/codes/" + secondCode + "/cancel").andExpect(status().isOk());
        StaffFixtures.Admin moov = fixtures.newAdmin();
        jdbc.update("UPDATE staff_users SET full_name = 'Nhân sự Moov' WHERE id = ?", moov.id());
        manualAdjust(centerA, 5, moov.id(), "Tặng pilot tháng 11");

        JsonNode page = body(getAs("a", ownerA, "/api/admin/wallet/ledger").andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4)).andExpect(jsonPath("$.items.length()").value(4)));
        JsonNode adjust = page.at("/items/0");
        assertThat(adjust.get("type").asText()).isEqualTo("MANUAL_ADJUST");
        assertThat(adjust.get("byMoov").asBoolean()).isTrue();
        assertThat(adjust.get("note").asText()).isEqualTo("Tặng pilot tháng 11");
        assertThat(adjust.get("actorName").isNull()).isTrue();
        assertThat(page.toString()).doesNotContain("Nhân sự Moov").doesNotContain(moov.id().toString());

        JsonNode refund = page.at("/items/1");
        assertThat(refund.get("type").asText()).isEqualTo("CODE_CANCEL_REFUND");
        assertThat(refund.get("delta").asInt()).isEqualTo(1);
        assertThat(refund.get("codeSeq").asInt()).isEqualTo(2);
        assertThat(refund.get("batchId").asText()).isEqualTo(batchId.toString());
        assertThat(refund.get("batchLabel").asText()).isEqualTo("Lớp 3A");
        assertThat(refund.get("actorName").asText()).isEqualTo("Hoàng Thảo");
        // Không bao giờ trả chính mã, dù đã huỷ.
        String code = jdbc.queryForObject("SELECT code FROM activation_codes WHERE id = ?", String.class, secondCode);
        assertThat(page.toString()).doesNotContain(code);

        JsonNode issue = page.at("/items/2");
        assertThat(issue.get("type").asText()).isEqualTo("CODE_ISSUE");
        assertThat(issue.get("delta").asInt()).isEqualTo(-3);
        assertThat(issue.get("quantity").asInt()).isEqualTo(3);
        assertThat(issue.get("courseTitle").asText()).isEqualTo("Cambridge Movers");
        assertThat(issue.get("actorName").asText()).isEqualTo("Hoàng Thảo");

        JsonNode topup = page.at("/items/3");
        assertThat(topup.get("type").asText()).isEqualTo("TOPUP");
        assertThat(topup.get("orderId").asText()).isEqualTo(order.toString());
        assertThat(topup.get("actorName").asText()).isEqualTo("Hoàng Thảo");
        assertThat(topup.get("balanceAfter").asInt()).isEqualTo(100);

        getAs("a", ownerA, "/api/admin/wallet/ledger?type=CODE_ISSUE").andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].type").value("CODE_ISSUE"));
        getAs("a", ownerA, "/api/admin/wallet/ledger?size=2&page=1").andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.items[0].type").value("CODE_ISSUE"));
        getAs("a", ownerA, "/api/admin/wallet/ledger?type=REFUND").andExpect(status().isBadRequest());
    }

    @Test
    void theLedgerPageRunsTheSameNumberOfQueriesHowEverManyRowsItHas() throws Exception {
        StaffFixtures.Admin moov = fixtures.newAdmin();
        // Mỗi loại dòng một lần, để lần đếm đầu đã chạy đủ mọi câu ghép (lô, mã, đơn nạp, tên).
        everyKindOfEntry("Lớp 3A", moov.id());
        int few = QueryCounter.count(() -> getAs("a", ownerA, "/api/admin/wallet/ledger").andExpect(status().isOk()));

        everyKindOfEntry("Lớp 4B", moov.id());
        everyKindOfEntry("Lớp 5C", moov.id());
        int many = QueryCounter.count(() -> getAs("a", ownerA, "/api/admin/wallet/ledger")
                .andExpect(jsonPath("$.items.length()").value(12)));

        assertThat(few).as("bộ đếm câu SQL có chạy").isPositive();
        assertThat(many).isEqualTo(few);
    }

    /** Một dòng mỗi loại: nạp, tạo lô, hoàn huỷ mã, Moov cộng tay. */
    private void everyKindOfEntry(String label, UUID moovStaff) throws Exception {
        topUp(centerA, 100, ownerAId);
        UUID course = createCourse("a", ownerA, "Khoá " + label);
        JsonNode batch = body(createBatch("a", ownerA, course, 2, label).andExpect(status().isCreated()));
        UUID code = jdbc.queryForObject("SELECT id FROM activation_codes WHERE batch_id = ? AND seq = 1", UUID.class,
                UUID.fromString(batch.get("id").asText()));
        postAs("a", ownerA, "/api/admin/codes/" + code + "/cancel").andExpect(status().isOk());
        manualAdjust(centerA, 5, moovStaff, "Tặng " + label);
    }

    @Test
    void onlyTheOwnerOfTheCenterOnTheHostSeesItsWallet() throws Exception {
        topUp(centerA, 100, ownerAId);

        getAs("a", teacherA, "/api/admin/wallet").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        getAs("a", teacherA, "/api/admin/wallet/ledger").andExpect(status().isForbidden());
        // Chủ trung tâm B gọi trên host của A.
        getAs("a", ownerB, "/api/admin/wallet").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        getAs("a", ownerB, "/api/admin/wallet/ledger").andExpect(status().isForbidden());
        // Trên host của mình, B chỉ thấy ví của B.
        getAs("b", ownerB, "/api/admin/wallet").andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(0));
        getAs("b", ownerB, "/api/admin/wallet/ledger").andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/wallet").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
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

    /** Đơn nạp đã trả và dòng sổ TOPUP của nó, giữ đúng bất biến của sổ (số dư = balance_after của dòng mới nhất). */
    private UUID topUp(UUID centerId, int credits, UUID by) {
        UUID order = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, status, created_by, expires_at, paid_at)
                VALUES (?, ?, ?, ?, ?, 'PAID', ?, now() + interval '15 minutes', now())""",
                order, centerId, UUID.randomUUID(), credits, credits * 1000L, by);
        int after = jdbc.queryForObject("UPDATE centers SET credit_balance = credit_balance + ? WHERE id = ? RETURNING credit_balance",
                Integer.class, credits, centerId);
        jdbc.update("""
                INSERT INTO credit_ledger (center_id, entry_type, delta, balance_after, ref_type, ref_id, idempotency_key)
                VALUES (?, 'TOPUP', ?, ?, 'topup_order', ?, ?)""", centerId, credits, after, order.toString(), "topup:" + order);
        return order;
    }

    private void manualAdjust(UUID centerId, int delta, UUID actor, String note) {
        int after = jdbc.queryForObject("UPDATE centers SET credit_balance = credit_balance + ? WHERE id = ? RETURNING credit_balance",
                Integer.class, delta, centerId);
        jdbc.update("""
                INSERT INTO credit_ledger (center_id, entry_type, delta, balance_after, idempotency_key, actor_staff_id, note)
                VALUES (?, 'MANUAL_ADJUST', ?, ?, ?, ?, ?)""", centerId, delta, after, "manual:" + UUID.randomUUID(), actor, note);
    }

    private UUID createCourse(String centerSuffix, Cookie by, String title) throws Exception {
        return UUID.fromString(body(mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", host(centerSuffix))
                        .header("Origin", ORIGIN).cookie(by).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isCreated())).get("id").asText());
    }

    private ResultActions createBatch(String centerSuffix, Cookie by, UUID courseId, int quantity, String label) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("courseId", courseId);
        request.put("quantity", quantity);
        request.put("durationMonths", 12);
        request.put("validityFrom", "ACTIVATION");
        request.put("label", label);
        request.put("requestId", UUID.randomUUID());
        return mvc.perform(post("/api/admin/code-batches").header("X-Forwarded-Host", host(centerSuffix)).header("Origin", ORIGIN)
                .cookie(by).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private ResultActions postAs(String centerSuffix, Cookie by, String path) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host(centerSuffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(""));
    }

    private ResultActions getAs(String centerSuffix, Cookie by, String path) throws Exception {
        return mvc.perform(get(path).header("X-Forwarded-Host", host(centerSuffix)).cookie(by));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
