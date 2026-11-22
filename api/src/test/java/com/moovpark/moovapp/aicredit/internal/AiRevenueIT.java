package com.moovpark.moovapp.aicredit.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiRevenue;
import com.moovpark.moovapp.testsupport.QueryCounter;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Doanh thu AI của trung tâm và chi trả (plan GĐ2 B17): đổi sang credit và xin rút trừ đúng một lần (kể cả gửi lặp và song song), không âm, thông tin ngân hàng mã
 * hoá và chỉ Moov admin thấy đầy đủ, Moov đánh dấu đã trả hay từ chối (hoàn lại sổ) đúng một lần, quyền theo vai trò và theo trung tâm.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiRevenueIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String HOST_A = "center-a.app.moovpark.com";
    private static final String HOST_B = "center-b.app.moovpark.com";
    private static final String BANK = "\"bankName\":\"Vietcombank\",\"accountNumber\":\"0123456789\",\"accountName\":\"NGUYEN VAN A\"";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    AiRevenue revenue;
    @Autowired
    TransactionTemplate tx;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    Cookie teacherA;
    StaffFixtures.Admin admin;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        UUID a = staff.createStaff("owner-a@example.com", "NONE");
        staff.addMember(centerA, a, "OWNER", "ACTIVE");
        UUID b = staff.createStaff("owner-b@example.com", "NONE");
        staff.addMember(centerB, b, "OWNER", "ACTIVE");
        UUID t = staff.createStaff("teacher-a@example.com", "NONE");
        staff.addMember(centerA, t, "TEACHER", "ACTIVE");
        ownerA = staff.login("owner-a@example.com");
        ownerB = staff.login("owner-b@example.com");
        teacherA = staff.login("teacher-a@example.com");
        admin = staff.newAdmin();
        share(centerA, 100_000);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'topup.vnd_per_credit'");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'ai.revenue_actions_per_hour'");
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    @Test
    void theOwnerSeesTheBalanceTheEarnedTotalTheConversionNumbersAndTheLedger() throws Exception {
        owner(get("/api/admin/ai-revenue"), ownerA, HOST_A).andExpect(status().isOk()).andExpect(jsonPath("$.balanceVnd").value(100_000)).andExpect(jsonPath("$.earnedVnd").value(100_000))
                .andExpect(jsonPath("$.pendingPayoutVnd").value(0)).andExpect(jsonPath("$.minPayoutVnd").value(500_000)).andExpect(jsonPath("$.vndPerCredit").value(1000))
                .andExpect(jsonPath("$.sharePercent").value(20)).andExpect(jsonPath("$.ledger.total").value(1)).andExpect(jsonPath("$.ledger.items[0].type").value("SHARE"))
                .andExpect(jsonPath("$.ledger.items[0].deltaVnd").value(100_000)).andExpect(jsonPath("$.ledger.items[0].balanceAfter").value(100_000));
        owner(get("/api/admin/ai-revenue"), ownerB, HOST_B).andExpect(jsonPath("$.balanceVnd").value(0)).andExpect(jsonPath("$.ledger.total").value(0));
    }

    @Test
    void onlyTheOwnerOfThatCenterAndNotTeachersOrStrangersCanUseIt() throws Exception {
        owner(get("/api/admin/ai-revenue"), teacherA, HOST_A).andExpect(status().isForbidden());
        owner(get("/api/admin/ai-revenue"), ownerB, HOST_A).andExpect(status().isForbidden()); // chủ trung tâm khác
        mvc.perform(get("/api/admin/ai-revenue").header("X-Forwarded-Host", HOST_A)).andExpect(status().isUnauthorized());
        post("/api/admin/ai-revenue/convert", ownerB, HOST_A, "{\"credits\":10,\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isForbidden());
        post("/api/admin/ai-revenue/payouts", teacherA, HOST_A, payoutBody(500_000, UUID.randomUUID())).andExpect(status().isForbidden());
        owner(get("/api/admin/ai-revenue/payouts"), teacherA, HOST_A).andExpect(status().isForbidden());
        assertThat(balance(centerA)).isEqualTo(100_000);
    }

    // ── Đổi sang credit ───────────────────────────────────────────────────────

    @Test
    void convertingSpendsRevenueAtThePriceOfACreditAndAddsCenterCreditsOutsideTheMinimumTopup() throws Exception {
        jdbc.update("UPDATE centers SET code_issuing_blocked = true, code_issuing_blocked_reason = 'MIN_TOPUP' WHERE id = ?", centerA);
        UUID request = UUID.randomUUID();
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":40,\"requestId\":\"" + request + "\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.credits").value(40)).andExpect(jsonPath("$.spentVnd").value(40_000)).andExpect(jsonPath("$.created").value(true));
        assertThat(balance(centerA)).isEqualTo(60_000);
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(40);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, balance_after, idempotency_key, actor_staff_id FROM credit_ledger")).containsEntry("entry_type", "AI_REVENUE").containsEntry("delta", 40)
                .containsEntry("balance_after", 40).containsEntry("idempotency_key", "ai-convert:" + request).containsEntry("actor_staff_id", null);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta_vnd, balance_after FROM center_ai_revenue_ledger WHERE entry_type = 'CONVERT'")).containsEntry("delta_vnd", -40_000L).containsEntry("balance_after", 60_000L);
        // Credit đổi ra KHÔNG gỡ khoá mức nạp tối thiểu (chỉ TOPUP qua cổng mới tính).
        assertThat(jdbc.queryForObject("SELECT code_issuing_blocked FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
        assertThat(jdbc.queryForObject("SELECT payload->>'credits' FROM audit_log WHERE action = 'ai_revenue.convert'", String.class)).isEqualTo("40");
        // Ví credit của trung tâm hiện dòng đổi.
        owner(get("/api/admin/wallet/ledger"), ownerA, HOST_A).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].type").value("AI_REVENUE")).andExpect(jsonPath("$.items[0].delta").value(40));
    }

    @Test
    void theConversionRateIsTheTopupPriceSetting() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2000' WHERE key = 'topup.vnd_per_credit'");
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":10,\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(jsonPath("$.spentVnd").value(20_000));
        assertThat(balance(centerA)).isEqualTo(80_000);
    }

    @Test
    void aRepeatedConvertWithTheSameRequestIdIsOneConversionAndADifferentBodyIsRefused() throws Exception {
        UUID request = UUID.randomUUID();
        String body = "{\"credits\":10,\"requestId\":\"" + request + "\"}";
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, body).andExpect(status().isCreated());
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, body).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false));
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":11,\"requestId\":\"" + request + "\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(balance(centerA)).isEqualTo(90_000);
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(10);
    }

    @Test
    void aRetryStillCountsAsTheSameRequestAfterMoovChangesThePriceAndReportsTheAmountActuallySpent() throws Exception {
        UUID request = UUID.randomUUID();
        String body = "{\"credits\":40,\"requestId\":\"" + request + "\"}";
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, body).andExpect(status().isCreated()).andExpect(jsonPath("$.spentVnd").value(40_000));
        jdbc.update("UPDATE platform_settings SET value = '3000' WHERE key = 'topup.vnd_per_credit'"); // phản hồi lần đầu bị mất, Moov đổi giá, giao diện gửi lại
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, body).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.spentVnd").value(40_000))
                .andExpect(jsonPath("$.credits").value(40));
        assertThat(balance(centerA)).isEqualTo(60_000);
        assertThat(jdbc.queryForObject("SELECT credits FROM center_ai_revenue_ledger WHERE entry_type = 'CONVERT'", Integer.class)).isEqualTo(40);
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":41,\"requestId\":\"" + request + "\"}").andExpect(status().isConflict());
    }

    @Test
    void aRequestIdAlreadyUsedByAnotherCenterIsA409NotA500() throws Exception {
        share(centerB, 900_000); // B có đúng 900.000: thử dùng requestId của A không được trừ gì
        share(centerA, 900_000);
        UUID request = UUID.randomUUID();
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":10,\"requestId\":\"" + request + "\"}").andExpect(status().isCreated());
        post("/api/admin/ai-revenue/convert", ownerB, HOST_B, "{\"credits\":10,\"requestId\":\"" + request + "\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(500_000, request)).andExpect(status().isCreated());
        post("/api/admin/ai-revenue/payouts", ownerB, HOST_B, payoutBody(500_000, request)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(balance(centerB)).isEqualTo(900_000);
        assertThat(count("ai_payout_requests")).isEqualTo(1);
    }

    @Test
    void theConvertedCreditsColumnIsOnlyForConversions() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("INSERT INTO center_ai_revenue_ledger (center_id, entry_type, delta_vnd, balance_after, idempotency_key, credits) VALUES (?, 'SHARE', 5, 5, 'c1', 3)", centerA))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("INSERT INTO center_ai_revenue_ledger (center_id, entry_type, delta_vnd, balance_after, idempotency_key) VALUES (?, 'CONVERT', -5, 0, 'c2')", centerA))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void youCannotConvertMoreThanYouHaveAndNothingChangesWhenYouTry() throws Exception {
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":101,\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_AI_REVENUE"));
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":0,\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isBadRequest());
        assertThat(balance(centerA)).isEqualTo(100_000);
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isZero();
        assertThat(count("credit_ledger")).isZero();
    }

    @Test
    void parallelConversionsNeverSpendMoreThanTheBalanceAndTheBooksStayBalanced() throws Exception {
        List<Integer> statuses = inParallel(10, i -> post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":20,\"requestId\":\"" + UUID.randomUUID() + "\"}").andReturn().getResponse().getStatus());
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(5); // 100.000 / 20.000
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(5);
        assertThat(balance(centerA)).isZero();
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(100);
        assertRevenueLedgerMatches(centerA);
    }

    @Test
    void theSameRequestIdInParallelConvertsOnce() throws Exception {
        UUID request = UUID.randomUUID();
        List<Integer> statuses = inParallel(6, i -> post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":10,\"requestId\":\"" + request + "\"}").andReturn().getResponse().getStatus());
        assertThat(statuses).allMatch(s -> s == 200 || s == 201);
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(balance(centerA)).isEqualTo(90_000);
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(10);
    }

    // ── Xin rút ───────────────────────────────────────────────────────────────

    @Test
    void aPayoutIsDeductedAtOnceKeptEncryptedAndShownMaskedToTheCenter() throws Exception {
        share(centerA, 900_000);
        UUID request = UUID.randomUUID();
        JsonNode created = body(post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(600_000, request)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amountVnd").value(600_000)).andExpect(jsonPath("$.bank.accountNumber").value("••••••6789")).andExpect(jsonPath("$.bank.bankName").value("Vietcombank")));
        assertThat(balance(centerA)).isEqualTo(400_000);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta_vnd, balance_after, idempotency_key FROM center_ai_revenue_ledger WHERE entry_type = 'PAYOUT'")).containsEntry("delta_vnd", -600_000L)
                .containsEntry("balance_after", 400_000L).containsEntry("idempotency_key", "ai-payout:" + request);
        // Thông tin ngân hàng không nằm trong DB dạng đọc được.
        assertThat(jdbc.queryForObject("SELECT encode(bank_info, 'escape') FROM ai_payout_requests", String.class)).doesNotContain("0123456789").doesNotContain("Vietcombank").doesNotContain("NGUYEN");
        owner(get("/api/admin/ai-revenue"), ownerA, HOST_A).andExpect(jsonPath("$.pendingPayoutVnd").value(600_000)).andExpect(jsonPath("$.balanceVnd").value(400_000));
        owner(get("/api/admin/ai-revenue/payouts"), ownerA, HOST_A).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(created.get("id").asText()))
                .andExpect(jsonPath("$.items[0].bank.accountNumber").value("••••••6789"));
        owner(get("/api/admin/ai-revenue/payouts"), ownerB, HOST_B).andExpect(jsonPath("$.total").value(0));
        // Gửi lặp: một yêu cầu, một lần trừ.
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(600_000, request)).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(created.get("id").asText()));
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(700_000, request)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(balance(centerA)).isEqualTo(400_000);
        assertThat(count("ai_payout_requests")).isEqualTo(1);
    }

    @Test
    void thePayoutRulesMinimumBalanceAndBankFields() throws Exception {
        share(centerA, 900_000); // 1.000.000
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(499_999, UUID.randomUUID())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAYOUT_TOO_SMALL"));
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(1_000_001, UUID.randomUUID())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_AI_REVENUE"));
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, "{\"amountVnd\":500000,\"bankName\":\"V\",\"accountNumber\":\"0123456789\",\"accountName\":\"A B\",\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isBadRequest());
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, "{\"amountVnd\":500000,\"bankName\":\"Vietcombank\",\"accountNumber\":\"12 34\",\"accountName\":\"NGUYEN VAN A\",\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isBadRequest());
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, "{\"amountVnd\":500000,\"bankName\":\"Vietcombank\",\"accountNumber\":\"0123456789\",\"accountName\":\"<script>\",\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isBadRequest());
        assertThat(balance(centerA)).isEqualTo(1_000_000);
        assertThat(count("ai_payout_requests")).isZero();
    }

    @Test
    void parallelPayoutRequestsNeverSpendMoreThanTheBalance() throws Exception {
        share(centerA, 900_000); // 1.000.000
        List<Integer> statuses = inParallel(6, i -> post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(500_000, UUID.randomUUID())).andReturn().getResponse().getStatus());
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(2);
        assertThat(balance(centerA)).isZero();
        assertThat(count("ai_payout_requests")).isEqualTo(2);
        assertRevenueLedgerMatches(centerA);
    }

    @Test
    void aSuspendedCenterCannotConvertOrWithdraw() throws Exception {
        share(centerA, 900_000);
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":10,\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isConflict());
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(500_000, UUID.randomUUID())).andExpect(status().isConflict());
        assertThat(balance(centerA)).isEqualTo(1_000_000);
    }

    @Test
    void convertingAndWithdrawingShareAnHourlyLimit() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.revenue_actions_per_hour'");
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":1,\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isCreated());
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":1,\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isCreated());
        post("/api/admin/ai-revenue/convert", ownerA, HOST_A, "{\"credits\":1,\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isTooManyRequests());
    }

    // ── Moov admin ────────────────────────────────────────────────────────────

    @Test
    void theMoovAdminSeesEveryRequestWithTheFullBankDetailsAndTheCenterName() throws Exception {
        share(centerA, 900_000);
        share(centerB, 600_000);
        UUID pendingA = payoutId(post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(600_000, UUID.randomUUID())));
        post("/api/admin/ai-revenue/payouts", ownerB, HOST_B, payoutBody(500_000, UUID.randomUUID())).andExpect(status().isCreated());
        mvc.perform(get("/api/moov-admin/ai-payouts").cookie(admin.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].payout.bank.accountNumber").value("0123456789")).andExpect(jsonPath("$.items[0].payout.bank.accountName").value("NGUYEN VAN A"))
                .andExpect(jsonPath("$.items[0].centerSlug").value("center-a")).andExpect(jsonPath("$.items[0].centerName").isNotEmpty()).andExpect(jsonPath("$.items[0].payout.id").value(pendingA.toString()));
        mvc.perform(get("/api/moov-admin/ai-payouts?status=PAID").cookie(admin.cookie())).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/moov-admin/ai-payouts?status=nope").cookie(admin.cookie())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/moov-admin/ai-payouts").cookie(ownerA)).andExpect(status().isForbidden());
        mvc.perform(get("/api/moov-admin/ai-payouts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/moov-admin/ai-revenue").cookie(ownerA)).andExpect(status().isForbidden());
    }

    @Test
    void markingPaidClosesTheRequestOnceAndKeepsTheBalanceDeducted() throws Exception {
        share(centerA, 900_000);
        UUID payout = payoutId(post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(600_000, UUID.randomUUID())));
        postMoov("/api/moov-admin/ai-payouts/" + payout + "/paid", "{\"note\":\"CK 22/11\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.note").value("CK 22/11"))
                .andExpect(jsonPath("$.resolvedAt").exists());
        postMoov("/api/moov-admin/ai-payouts/" + payout + "/paid", "{}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYOUT_NOT_PENDING"));
        postMoov("/api/moov-admin/ai-payouts/" + payout + "/reject", "{\"reason\":\"sai tài khoản\"}").andExpect(status().isConflict());
        postMoov("/api/moov-admin/ai-payouts/" + UUID.randomUUID() + "/paid", "{}").andExpect(status().isNotFound());
        assertThat(balance(centerA)).isEqualTo(400_000);
        assertThat(jdbc.queryForMap("SELECT actor_type, actor_id, center_id FROM audit_log WHERE action = 'ai_revenue.payout_paid'")).containsEntry("actor_id", admin.id()).containsEntry("center_id", centerA);
        owner(get("/api/admin/ai-revenue/payouts"), ownerA, HOST_A).andExpect(jsonPath("$.items[0].status").value("PAID")).andExpect(jsonPath("$.items[0].resolvedAt").exists());
        postMoov("/api/moov-admin/ai-payouts/" + payout + "/paid", "{}").andExpect(status().isConflict());
        // Chủ trung tâm không tự duyệt được.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/moov-admin/ai-payouts/" + payout + "/paid").header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }

    @Test
    void rejectingRefundsTheLedgerOnceAndTheCenterSeesTheReason() throws Exception {
        share(centerA, 900_000);
        UUID payout = payoutId(post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(600_000, UUID.randomUUID())));
        postMoov("/api/moov-admin/ai-payouts/" + payout + "/reject", "{\"reason\":\"  \"}").andExpect(status().isBadRequest()); // lý do bắt buộc
        postMoov("/api/moov-admin/ai-payouts/" + payout + "/reject", "{\"reason\":\"Sai số tài khoản\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.note").value("Sai số tài khoản"));
        assertThat(balance(centerA)).isEqualTo(1_000_000);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta_vnd, balance_after, idempotency_key, note FROM center_ai_revenue_ledger WHERE entry_type = 'PAYOUT_REFUND'")).containsEntry("delta_vnd", 600_000L)
                .containsEntry("idempotency_key", "ai-payout-refund:" + payout).containsEntry("note", "Sai số tài khoản");
        postMoov("/api/moov-admin/ai-payouts/" + payout + "/reject", "{\"reason\":\"lần hai\"}").andExpect(status().isConflict());
        assertThat(balance(centerA)).isEqualTo(1_000_000);
        owner(get("/api/admin/ai-revenue/payouts"), ownerA, HOST_A).andExpect(jsonPath("$.items[0].status").value("REJECTED")).andExpect(jsonPath("$.items[0].note").value("Sai số tài khoản"));
        owner(get("/api/admin/ai-revenue"), ownerA, HOST_A).andExpect(jsonPath("$.pendingPayoutVnd").value(0)).andExpect(jsonPath("$.earnedVnd").value(1_000_000));
        assertRevenueLedgerMatches(centerA);
    }

    @Test
    void payingAndRejectingTheSameRequestAtTheSameTimeLetsOnlyOneWin() throws Exception {
        share(centerA, 900_000);
        for (int round = 0; round < 3; round++) {
            share(centerA, 500_000); // đủ số dư cho mỗi vòng dù vòng trước đã trả (không hoàn) hay bị từ chối (hoàn)
            UUID payout = payoutId(post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(500_000, UUID.randomUUID())));
            List<Integer> statuses = inParallel(2, i -> i == 0 ? postMoov("/api/moov-admin/ai-payouts/" + payout + "/paid", "{}").andReturn().getResponse().getStatus()
                    : postMoov("/api/moov-admin/ai-payouts/" + payout + "/reject", "{\"reason\":\"không hợp lệ\"}").andReturn().getResponse().getStatus());
            assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
            assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(1);
            String result = jdbc.queryForObject("SELECT status FROM ai_payout_requests WHERE id = ?", String.class, payout);
            long refunds = jdbc.queryForObject("SELECT count(*) FROM center_ai_revenue_ledger WHERE idempotency_key = ?", Long.class, "ai-payout-refund:" + payout);
            assertThat(refunds).isEqualTo("REJECTED".equals(result) ? 1 : 0); // hoàn đúng khi (và chỉ khi) bị từ chối
            assertRevenueLedgerMatches(centerA);
            jdbc.update("DELETE FROM rate_limits");
        }
    }

    @Test
    void theMoovSummaryAddsUpGrossCenterShareAndMoovPartByMonthAndCountsPendingPayouts() throws Exception {
        // Hai lần nạp: 300 credit giá 219.000 (chia 43.800) và 100 credit giá 79.000 (chia 15.800). Dòng PURCHASE là nguồn của tổng thu.
        UUID student = jdbc.queryForObject("INSERT INTO students (email_enc, email_idx, locale) VALUES (decode('00', 'hex'), 'rev-1', 'vi') RETURNING id", UUID.class);
        jdbc.update("INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, amount_vnd, idempotency_key) VALUES (?, ?, 'PURCHASE', 300, 300, 219000, 'k1')", student, centerA);
        jdbc.update("INSERT INTO ai_credit_ledger (student_id, center_id, entry_type, delta, balance_after, amount_vnd, idempotency_key) VALUES (?, ?, 'PURCHASE', 100, 400, 79000, 'k2')", student, centerA);
        jdbc.update("DELETE FROM center_ai_revenue_ledger");
        jdbc.update("DELETE FROM center_ai_revenue");
        share(centerA, 43_800);
        share(centerA, 15_800);
        share(centerB, 600_000);
        post("/api/admin/ai-revenue/payouts", ownerB, HOST_B, payoutBody(500_000, UUID.randomUUID())).andExpect(status().isCreated());
        mvc.perform(get("/api/moov-admin/ai-revenue?months=3").cookie(admin.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$.months.length()").value(3))
                .andExpect(jsonPath("$.months[2].creditsSold").value(400)).andExpect(jsonPath("$.months[2].grossVnd").value(298_000)).andExpect(jsonPath("$.months[2].orders").value(2))
                .andExpect(jsonPath("$.months[2].centerShareVnd").value(659_600)) // 43.800 + 15.800 + 600.000 (ví dụ dựng thẳng)
                .andExpect(jsonPath("$.months[2].moovVnd").value(298_000 - 659_600)).andExpect(jsonPath("$.months[0].grossVnd").value(0))
                .andExpect(jsonPath("$.centersBalanceVnd").value(43_800 + 15_800 + 100_000)).andExpect(jsonPath("$.pendingPayouts").value(1)).andExpect(jsonPath("$.pendingPayoutVnd").value(500_000));
        jdbc.update("DELETE FROM ai_credit_ledger");
        jdbc.update("DELETE FROM students WHERE email_idx = 'rev-1'");
    }

    // ── Sổ và ràng buộc ───────────────────────────────────────────────────────

    @Test
    void theRevenueLedgerNeverGoesNegativeAndRefusesTheWrongSign() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("UPDATE center_ai_revenue SET balance_vnd = -1 WHERE center_id = ?", centerA))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("INSERT INTO center_ai_revenue_ledger (center_id, entry_type, delta_vnd, balance_after, idempotency_key) VALUES (?, 'SHARE', -5, 0, 'bad1')", centerA))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("INSERT INTO center_ai_revenue_ledger (center_id, entry_type, delta_vnd, balance_after, idempotency_key) VALUES (?, 'PAYOUT', 5, 0, 'bad2')", centerA))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertRevenueLedgerMatches(centerA);
    }

    @Test
    void theSameOrderCannotBeSharedTwice() {
        UUID order = UUID.randomUUID();
        tx.executeWithoutResult(s -> revenue.share(centerA, order, 1_000));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(s -> revenue.share(centerA, order, 1_000))).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(balance(centerA)).isEqualTo(101_000);
        assertRevenueLedgerMatches(centerA);
    }

    @Test
    void thePayoutListsRunAFixedNumberOfStatementsWhateverTheNumberOfRequests() throws Exception {
        share(centerA, 9_000_000);
        post("/api/admin/ai-revenue/payouts", ownerA, HOST_A, payoutBody(500_000, UUID.randomUUID())).andExpect(status().isCreated());
        owner(get("/api/admin/ai-revenue/payouts"), ownerA, HOST_A).andExpect(status().isOk()); // làm nóng
        mvc.perform(get("/api/moov-admin/ai-payouts").cookie(admin.cookie())).andExpect(status().isOk());
        int fewOwner = QueryCounter.count(() -> owner(get("/api/admin/ai-revenue/payouts"), ownerA, HOST_A).andExpect(status().isOk()));
        int fewMoov = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/ai-payouts").cookie(admin.cookie())).andExpect(status().isOk()));
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'ai.revenue_actions_per_hour'");
        share(centerB, 9_000_000);
        for (int i = 0; i < 8; i++) {
            post("/api/admin/ai-revenue/payouts", i % 2 == 0 ? ownerA : ownerB, i % 2 == 0 ? HOST_A : HOST_B, payoutBody(500_000, UUID.randomUUID())).andExpect(status().isCreated());
        }
        assertThat(QueryCounter.count(() -> owner(get("/api/admin/ai-revenue/payouts?size=50"), ownerA, HOST_A).andExpect(status().isOk()))).isEqualTo(fewOwner);
        assertThat(QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/ai-payouts?size=50").cookie(admin.cookie())).andExpect(status().isOk()))).isEqualTo(fewMoov);
    }

    @Test
    void theOwnerScreensRunAFixedNumberOfStatementsWhateverTheLedgerLength() throws Exception {
        owner(get("/api/admin/ai-revenue"), ownerA, HOST_A).andExpect(status().isOk());
        int few = QueryCounter.count(() -> owner(get("/api/admin/ai-revenue"), ownerA, HOST_A).andExpect(status().isOk()));
        for (int i = 0; i < 30; i++) {
            share(centerA, 1_000);
        }
        assertThat(QueryCounter.count(() -> owner(get("/api/admin/ai-revenue?size=50"), ownerA, HOST_A).andExpect(status().isOk()))).isEqualTo(few);
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private void share(UUID center, long vnd) {
        tx.executeWithoutResult(s -> revenue.share(center, UUID.randomUUID(), vnd));
    }

    private long balance(UUID center) {
        return jdbc.queryForObject("SELECT COALESCE((SELECT balance_vnd FROM center_ai_revenue WHERE center_id = ?), 0)", Long.class, center);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void assertRevenueLedgerMatches(UUID center) {
        List<Long> deltas = jdbc.queryForList("SELECT delta_vnd FROM center_ai_revenue_ledger WHERE center_id = ? ORDER BY id", Long.class, center);
        List<Long> after = jdbc.queryForList("SELECT balance_after FROM center_ai_revenue_ledger WHERE center_id = ? ORDER BY id", Long.class, center);
        long running = 0;
        for (int i = 0; i < deltas.size(); i++) {
            running += deltas.get(i);
            assertThat(after.get(i)).isEqualTo(running);
        }
        assertThat(balance(center)).isEqualTo(running);
    }

    private static String payoutBody(long amount, UUID request) {
        return "{\"amountVnd\":" + amount + "," + BANK + ",\"requestId\":\"" + request + "\"}";
    }

    private UUID payoutId(ResultActions result) throws Exception {
        return UUID.fromString(json.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asText());
    }

    private ResultActions owner(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, Cookie by, String host) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host).cookie(by));
    }

    private ResultActions post(String path, Cookie by, String host, String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions postMoov(String path, String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).header("Origin", ORIGIN).cookie(admin.cookie()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private interface Call {
        int run(int index) throws Exception;
    }

    private List<Integer> inParallel(int threads, Call call) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.run(index);
                }));
            }
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
