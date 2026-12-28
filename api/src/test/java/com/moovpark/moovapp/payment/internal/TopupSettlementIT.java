package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.payment.internal.PaymentGateway.Kind;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.ArrayList;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Chốt kết quả nạp tiền (B8, plan mục 7.1: "IPN VNPAY gọi lặp: chỉ cộng credit 1 lần. Sai chữ ký: bị từ chối"): IPN và đối
 * soát cộng credit đúng một lần kể cả chạy song song, sai chữ ký hay sai số tiền không cộng gì, thanh toán thành công đến
 * sau lần lỗi vẫn được cộng, IP lạ bị chặn, Moov admin đối soát tay.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TopupSettlementIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String VNPAY_IP = "203.0.113.10";
    private static final String IPN = "/api/public/payments/vnpay/ipn";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    TopupReconciler reconciler;
    @Autowired
    IpnLogPurger purger;
    @MockitoSpyBean
    VnPayGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    UUID ownerAId;
    Cookie ownerA;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerAId = staff.createStaff("owner-a@example.com", "NONE");
        staff.addMember(centerA, ownerAId, "OWNER", "ACTIVE");
        ownerA = staff.login("owner-a@example.com");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── IPN ──────────────────────────────────────────────────────────────────

    @Test
    void aValidSuccessIpnAddsTheCreditsOnceAndRecordsEverything() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);

        ipn(VnPayTestSupport.success(order, 100_000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.RspCode").value("00")).andExpect(jsonPath("$.Message").value("Confirm Success"));

        assertThat(jdbc.queryForMap("SELECT status, paid_at IS NOT NULL AS paid, transaction_no IS NOT NULL AS txn FROM topup_orders WHERE id = ?", order))
                .containsEntry("status", "PAID").containsEntry("paid", true).containsEntry("txn", true);
        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, balance_after, ref_type, ref_id, idempotency_key, actor_staff_id FROM credit_ledger"))
                .containsEntry("entry_type", "TOPUP").containsEntry("delta", 100).containsEntry("balance_after", 100)
                .containsEntry("ref_type", "topup_order").containsEntry("ref_id", order.toString())
                .containsEntry("idempotency_key", "topup:" + order).containsEntry("actor_staff_id", null);
        assertThat(jdbc.queryForMap("SELECT actor_type, center_id, payload->>'source' AS source, payload->>'balanceAfter' AS balance FROM audit_log WHERE action = 'credit.topup'"))
                .containsEntry("actor_type", "SYSTEM").containsEntry("center_id", centerA).containsEntry("source", "IPN").containsEntry("balance", "100");
        // Nhật ký IPN: IP nguồn, mã trả lời, và KHÔNG có chữ ký.
        Map<String, Object> log = jdbc.queryForMap("SELECT source_ip, ip_allowed, txn_ref, rsp_code, params::text AS params FROM payment_ipn_log");
        assertThat(log).containsEntry("source_ip", VNPAY_IP).containsEntry("ip_allowed", true).containsEntry("rsp_code", "00")
                .containsEntry("txn_ref", VnPayTestSupport.ref(order));
        assertThat((String) log.get("params")).doesNotContain("SecureHash").contains("vnp_Amount");
        assertLedgerConsistent(centerA);
    }

    @Test
    void aRepeatedIpnNeverAddsTwice() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);
        Map<String, String> params = VnPayTestSupport.success(order, 100_000);

        ipn(params).andExpect(jsonPath("$.RspCode").value("00"));
        for (int i = 0; i < 3; i++) {
            ipn(params).andExpect(status().isOk()).andExpect(jsonPath("$.RspCode").value("02")).andExpect(jsonPath("$.Message").value("Order already confirmed"));
        }

        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(count("credit_ledger")).isEqualTo(1);
        assertThat(count("payment_ipn_log")).isEqualTo(4);
        assertLedgerConsistent(centerA);
        assertThat(StaffNoticeRows.of(jdbc, "TOPUP_PAID")).as("IPN lặp không báo hai lần").singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "owner-a@example.com").containsEntry("center_id", centerA).containsEntry("owner_only", true)
                    .containsEntry("dedupe_key", "topup:" + order);
            assertThat(row.get("params").toString()).contains("\"credits\": 100", "\"balanceAfter\": 100", "\"amountMinor\"", "\"currency\": \"VND\"");
        });
        assertThat(StaffNoticeRows.of(jdbc, "TOPUP_LARGE")).as("dưới ngưỡng").isEmpty();
    }

    @Test
    void aLargeTopUpIsToldToMoovAdminsOnce() throws Exception {
        staff.newAdmin();
        jdbc.update("UPDATE platform_settings SET value = '100000' WHERE key = 'notice.moov_topup_vnd'");
        try {
            UUID order = order(centerA, 100, "PENDING", 3);
            Map<String, String> params = VnPayTestSupport.success(order, 100_000);
            ipn(params).andExpect(jsonPath("$.RspCode").value("00"));
            ipn(params).andExpect(jsonPath("$.RspCode").value("02"));
            assertThat(StaffNoticeRows.of(jdbc, "TOPUP_LARGE")).singleElement().satisfies(row -> {
                assertThat(row).containsEntry("area", "MOOV").containsEntry("center_id", null).containsEntry("dedupe_key", "topup:" + order);
                assertThat(row.get("params").toString()).contains(centerA.toString(), "\"credits\": 100");
            });
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '5000000' WHERE key = 'notice.moov_topup_vnd'");
        }
    }

    @Test
    void parallelIpnsOfTheSameOrderAddOnce() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);
        Map<String, String> params = VnPayTestSupport.success(order, 100_000);

        List<String> codes = inParallel(8, () -> body(ipn(params)).get("RspCode").asText());

        assertThat(codes).filteredOn("00"::equals).hasSize(1);
        assertThat(codes).filteredOn("02"::equals).hasSize(7);
        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(count("credit_ledger")).isEqualTo(1);
        assertLedgerConsistent(centerA);
    }

    @Test
    void aBadSignatureIsRejectedAndChangesNothing() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);
        Map<String, String> tampered = new java.util.HashMap<>(VnPayTestSupport.success(order, 100_000));
        tampered.put("vnp_Amount", "1");
        Map<String, String> noHash = new java.util.HashMap<>(VnPayTestSupport.success(order, 100_000));
        noHash.remove("vnp_SecureHash");

        ipn(tampered).andExpect(status().isOk()).andExpect(jsonPath("$.RspCode").value("97"));
        ipn(noHash).andExpect(jsonPath("$.RspCode").value("97"));
        ipn(Map.of()).andExpect(jsonPath("$.RspCode").value("97"));

        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(balance(centerA)).isZero();
        assertThat(count("credit_ledger")).isZero();
        // Sai chữ ký thì không cho biết gì về đơn (không phân biệt đơn có hay không).
        ipn(unsignedFor(UUID.randomUUID())).andExpect(jsonPath("$.RspCode").value("97"));
    }

    @Test
    void aValidSignatureWithTheWrongAmountAddsNothing() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);
        staff.newAdmin();

        ipn(VnPayTestSupport.success(order, 1_000)).andExpect(jsonPath("$.RspCode").value("04")).andExpect(jsonPath("$.Message").value("Invalid amount"));
        // Lệch ở hai chữ số cuối (VNPAY nhân 100): không được làm tròn cho khớp.
        ipn(VnPayTestSupport.signed(order, 10_000_050, "00", "00")).andExpect(jsonPath("$.RspCode").value("04"));
        ipn(VnPayTestSupport.signed(order, 10_000_099, "00", "00")).andExpect(jsonPath("$.RspCode").value("04"));

        // Đơn không còn PENDING (job đối soát sẽ không hỏi lại mãi), nhật ký chỉ ghi một lần dù ba IPN lệch.
        assertThat(orderStatus(order)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT failure_code FROM topup_orders WHERE id = ?", String.class, order)).isEqualTo("AMOUNT");
        assertThat(balance(centerA)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'payment.amount_mismatch'", Long.class)).isEqualTo(1);
        assertThat(count("payment_ipn_log")).isEqualTo(3);
        assertThat(StaffNoticeRows.of(jdbc, "PAYMENT_MISMATCH")).as("ba IPN lệch, một thông báo cho admin Moov, chủ trung tâm không nhận").singleElement().satisfies(row -> {
            assertThat(row).containsEntry("area", "MOOV").containsEntry("dedupe_key", "mismatch:" + order);
            assertThat(row.get("email")).isNotEqualTo("owner-a@example.com");
            assertThat(row.get("params").toString()).contains("\"expectedMinor\"", "\"gatewayMinor\"", centerA.toString());
        });
        // Thanh toán đúng số tiền sau đó vẫn cộng bình thường.
        ipn(VnPayTestSupport.success(order, 100_000)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(orderStatus(order)).isEqualTo("PAID");
    }

    @Test
    void anUnknownOrderIsReportedAsNotFound() throws Exception {
        ipn(VnPayTestSupport.success(UUID.randomUUID(), 100_000)).andExpect(jsonPath("$.RspCode").value("01")).andExpect(jsonPath("$.Message").value("Order not found"));
        Map<String, String> junk = new java.util.HashMap<>();
        junk.put("vnp_TmnCode", VnPayTestSupport.TMN);
        junk.put("vnp_Amount", "10000000");
        junk.put("vnp_ResponseCode", "00");
        junk.put("vnp_TransactionStatus", "00");
        junk.put("vnp_TxnRef", "khong-phai-uuid");
        ipn(VnPayTestSupport.sign(junk)).andExpect(jsonPath("$.RspCode").value("01"));

        assertThat(count("credit_ledger")).isZero();
    }

    @Test
    void failedAndCancelledIpnsAreRecordedAndASuccessAfterwardsStillCounts() throws Exception {
        UUID failed = order(centerA, 100, "PENDING", 3);
        UUID cancelled = order(centerA, 50, "PENDING", 3);

        ipn(VnPayTestSupport.signed(failed, 10_000_000, "51", "02")).andExpect(jsonPath("$.RspCode").value("00"));
        ipn(VnPayTestSupport.signed(cancelled, 5_000_000, "24", "02")).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(orderStatus(failed)).isEqualTo("FAILED");
        assertThat(orderStatus(cancelled)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT failure_code FROM topup_orders WHERE id = ?", String.class, failed)).isEqualTo("51");
        assertThat(balance(centerA)).isZero();

        // Khách trả lại được trên cùng link sau lần lỗi: tiền đã thu thì phải cộng credit.
        ipn(VnPayTestSupport.success(failed, 100_000)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(orderStatus(failed)).isEqualTo("PAID");
        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(jdbc.queryForObject("SELECT failure_code FROM topup_orders WHERE id = ?", String.class, failed)).isNull();
        assertThat(jdbc.queryForObject("SELECT payload->>'wasStatus' FROM audit_log WHERE action = 'credit.topup'", String.class)).isEqualTo("FAILED");

        // Một IPN thất bại đến muộn không được kéo đơn đã PAID về FAILED.
        ipn(VnPayTestSupport.signed(failed, 10_000_000, "51", "02")).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(orderStatus(failed)).isEqualTo("PAID");
        assertLedgerConsistent(centerA);
    }

    @Test
    void anExpiredOrderThatIsPaidLateIsStillCredited() throws Exception {
        UUID order = order(centerA, 100, "EXPIRED", 60 * 24);

        ipn(VnPayTestSupport.success(order, 100_000)).andExpect(jsonPath("$.RspCode").value("00"));

        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(balance(centerA)).isEqualTo(100);
    }

    @Test
    void creditsGoToTheOrdersOwnCenterOnly() throws Exception {
        UUID orderA = order(centerA, 100, "PENDING", 3);
        UUID orderB = order(centerB, 200, "PENDING", 3);

        ipn(VnPayTestSupport.success(orderB, 200_000)).andExpect(jsonPath("$.RspCode").value("00"));

        assertThat(balance(centerA)).isZero();
        assertThat(balance(centerB)).isEqualTo(200);
        assertThat(orderStatus(orderA)).isEqualTo("PENDING");
        assertLedgerConsistent(centerA);
        assertLedgerConsistent(centerB);
    }

    @Test
    void anIpnFromAnUnknownIpIsBlockedBeforeTouchingAnyOrder() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);
        Map<String, String> params = VnPayTestSupport.success(order, 100_000);

        ipnFrom("198.51.100.7", params).andExpect(status().isForbidden()).andExpect(jsonPath("$.RspCode").value("99"));
        // Không có X-Client-IP thì dùng địa chỉ kết nối (127.0.0.1 trong test): không nằm trong danh sách.
        mvc.perform(withParams(get(IPN), params)).andExpect(status().isForbidden());

        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(balance(centerA)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_ipn_log WHERE ip_allowed = false AND rsp_code = '99'", Long.class)).isEqualTo(2);
        ipnFrom("203.0.113.11", params).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(balance(centerA)).isEqualTo(100);
    }

    @Test
    void theIpnEndpointIsPublicButOnlyForGet() throws Exception {
        mvc.perform(post(IPN).header("Origin", ORIGIN).header("X-Client-IP", VNPAY_IP)).andExpect(status().is4xxClientError());
        mvc.perform(get(IPN).header("X-Client-IP", VNPAY_IP)).andExpect(status().isOk()).andExpect(jsonPath("$.RspCode").value("97"));
    }

    @Test
    void anUnconfiguredGatewayRefusesNewOrdersAndTrustsNoIpn() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);
        doReturn(false).when(gateway).configured();

        mvc.perform(post("/api/admin/topups").header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", ORIGIN).cookie(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"credits\":100,\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_CONFIGURED"));
        mvc.perform(get("/api/admin/topups/options").header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(ownerA))
                .andExpect(jsonPath("$.available").value(false));
        doReturn(new PaymentGateway.Result(Kind.INVALID, null, null, null, null)).when(gateway).verifyIpn(any());
        ipn(VnPayTestSupport.success(order, 100_000)).andExpect(jsonPath("$.RspCode").value("97"));
        assertThat(balance(centerA)).isZero();
    }

    // ── Trang kết quả ────────────────────────────────────────────────────────

    @Test
    void theResultPageCanAskWhichCenterAndStatusWithoutLoggingIn() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);

        mvc.perform(get("/api/public/payments/topups/" + order)).andExpect(status().isOk())
                .andExpect(jsonPath("$.centerSlug").value("center-a")).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amountVnd").doesNotExist()).andExpect(jsonPath("$.credits").doesNotExist());
        mvc.perform(get("/api/public/payments/topups/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    // ── Đối soát (job) ───────────────────────────────────────────────────────

    @Test
    void reconciliationCreditsAnOrderWhoseIpnWasMissed() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 20);
        answer(order, Kind.SUCCESS, 10_000_000L);

        assertThat(reconciler.runOnce()).isEqualTo(1);

        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(jdbc.queryForObject("SELECT payload->>'source' FROM audit_log WHERE action = 'credit.topup'", String.class)).isEqualTo("RECONCILE");
        // Lượt sau: đơn đã PAID, không hỏi lại và không cộng nữa.
        assertThat(reconciler.runOnce()).isZero();
        assertThat(balance(centerA)).isEqualTo(100);
        verify(gateway, times(1)).query(eq(VnPayTestSupport.ref(order)), any());
        assertLedgerConsistent(centerA);
    }

    @Test
    void reconciliationAfterTheIpnDoesNotAddAgain() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 20);
        answer(order, Kind.SUCCESS, 10_000_000L);
        // IPN tới giữa lúc job đã nhận đơn: bên chốt sau thấy PAID.
        TopupService.Pending pending = new TopupService.Pending(order, Instant.now());
        ipn(VnPayTestSupport.success(order, 100_000)).andExpect(jsonPath("$.RspCode").value("00"));

        TopupService.Outcome outcome = reconciler.reconcileOne(order);

        assertThat(outcome).isEqualTo(TopupService.Outcome.ALREADY_PAID);
        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(count("credit_ledger")).isEqualTo(1);
        assertThat(pending.id()).isEqualTo(order);
    }

    @Test
    void reconciliationAndIpnRunningTogetherAddOnce() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 20);
        answer(order, Kind.SUCCESS, 10_000_000L);
        Map<String, String> params = VnPayTestSupport.success(order, 100_000);

        List<Object> results = inParallel(6, () -> {
            ipn(params);
            return reconciler.reconcileOne(order);
        });

        assertThat(results).hasSize(6);
        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(count("credit_ledger")).isEqualTo(1);
        assertLedgerConsistent(centerA);
    }

    @Test
    void reconciliationWithAWrongAmountAddsNothing() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 20);
        answer(order, Kind.SUCCESS, 100L);

        assertThat(reconciler.runOnce()).isZero();

        assertThat(orderStatus(order)).isEqualTo("FAILED");
        assertThat(balance(centerA)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'payment.amount_mismatch'", Long.class)).isEqualTo(1);
        // Không vào hàng đợi đối soát nữa: lượt sau không hỏi lại, không thêm nhật ký.
        reconciler.runOnce();
        verify(gateway, times(1)).query(eq(VnPayTestSupport.ref(order)), any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'payment.amount_mismatch'", Long.class)).isEqualTo(1);
    }

    @Test
    void aFailedOrderIsAskedAgainOnceAfterThePaymentWindowBecauseTheCustomerMayHavePaidOnRetry() throws Exception {
        UUID retried = order(centerA, 100, "FAILED", 30);
        UUID insideWindow = order(centerA, 100, "FAILED", 5);
        UUID alreadyChecked = order(centerA, 100, "CANCELLED", 30);
        jdbc.update("UPDATE topup_orders SET last_checked_at = now() - interval '1 minute' WHERE id = ?", alreadyChecked);
        UUID old = order(centerA, 100, "FAILED", 60 * 24 * 3);
        answer(retried, Kind.SUCCESS, 10_000_000L);
        answer(insideWindow, Kind.SUCCESS, 10_000_000L);
        answer(alreadyChecked, Kind.SUCCESS, 10_000_000L);
        answer(old, Kind.SUCCESS, 10_000_000L);

        assertThat(reconciler.runOnce()).isEqualTo(1);

        // IPN thành công bị lỡ sau lần lỗi đầu: đối soát cộng credit.
        assertThat(orderStatus(retried)).isEqualTo("PAID");
        assertThat(balance(centerA)).isEqualTo(100);
        // Còn trong hạn thanh toán, đã hỏi sau hạn, hay quá 2 ngày: không hỏi.
        assertThat(orderStatus(insideWindow)).isEqualTo("FAILED");
        assertThat(orderStatus(alreadyChecked)).isEqualTo("CANCELLED");
        assertThat(orderStatus(old)).isEqualTo("FAILED");
        // Và chỉ một lần: lượt sau không hỏi lại.
        assertThat(reconciler.runOnce()).isZero();
        verify(gateway, times(1)).query(eq(VnPayTestSupport.ref(retried)), any());
        assertLedgerConsistent(centerA);
    }

    // ── Nhật ký IPN ──────────────────────────────────────────────────────────

    @Test
    void blockedIpnsAreLoggedOnlyUpToACapAndWithoutParameters() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 3);
        Map<String, String> params = VnPayTestSupport.success(order, 100_000);

        for (int i = 0; i < VnPayIpnController.BLOCKED_LOG_PER_HOUR + 15; i++) {
            ipnFrom("198.51.100." + (i % 200), params).andExpect(status().isForbidden());
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_ipn_log WHERE NOT ip_allowed", Long.class))
                .isEqualTo((long) VnPayIpnController.BLOCKED_LOG_PER_HOUR);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_ipn_log WHERE params <> '{}'::jsonb", Long.class)).isZero();
        // IPN từ IP của VNPAY thì luôn được ghi, kể cả khi hạn mức ghi lượt bị chặn đã hết.
        ipn(params).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_ipn_log WHERE ip_allowed", Long.class)).isEqualTo(1);
    }

    @Test
    void oldIpnLogRowsArePurged() {
        jdbc.update("INSERT INTO payment_ipn_log (received_at, ip_allowed, txn_ref, params, rsp_code) VALUES (now() - interval '200 days', true, 'old', '{}', '00')");
        jdbc.update("INSERT INTO payment_ipn_log (received_at, ip_allowed, txn_ref, params, rsp_code) VALUES (now() - interval '30 days', true, 'keep', '{}', '00')");
        jdbc.update("INSERT INTO payment_ipn_log (received_at, ip_allowed, txn_ref, params, rsp_code) VALUES (now() - interval '10 days', false, 'junk', '{}', '99')");
        jdbc.update("INSERT INTO payment_ipn_log (received_at, ip_allowed, txn_ref, params, rsp_code) VALUES (now() - interval '2 days', false, 'recent-junk', '{}', '99')");

        assertThat(purger.runOnce()).isEqualTo(2);

        assertThat(jdbc.queryForList("SELECT txn_ref FROM payment_ipn_log ORDER BY txn_ref", String.class)).containsExactly("keep", "recent-junk");
    }

    @Test
    void reconciliationClosesFailedAndAbandonedOrdersAndLeavesTheRest() throws Exception {
        UUID failed = order(centerA, 100, "PENDING", 20);
        UUID abandoned = order(centerA, 100, "PENDING", 60);
        UUID tooSoon = order(centerA, 100, "PENDING", 40);
        UUID unknown = order(centerA, 100, "PENDING", 30);
        UUID fresh = order(centerA, 100, "PENDING", 2);
        UUID stuck = order(centerA, 100, "PENDING", 60 * 24 * 3);
        answer(failed, Kind.FAILED, 10_000_000L);
        // Quá hạn thanh toán (15 phút) cộng 30 phút mà VNPAY không biết đơn: khách không trả, đóng đơn.
        answer(abandoned, Kind.NOT_FOUND, null);
        jdbc.update("UPDATE topup_orders SET expires_at = created_at + interval '15 minutes' WHERE id IN (?, ?, ?)", abandoned, tooSoon, stuck);
        answer(tooSoon, Kind.NOT_FOUND, null);
        answer(unknown, Kind.INCONCLUSIVE, null);
        answer(stuck, Kind.INCONCLUSIVE, null);

        reconciler.runOnce();

        assertThat(orderStatus(failed)).isEqualTo("FAILED");
        assertThat(orderStatus(abandoned)).isEqualTo("EXPIRED");
        // 40 phút tuổi: mới 25 phút sau hạn, chưa đủ 30 phút gia hạn nên chưa đóng.
        assertThat(orderStatus(tooSoon)).isEqualTo("PENDING");
        assertThat(orderStatus(unknown)).isEqualTo("PENDING");
        // Mới tạo 2 phút: chưa tới lượt đối soát, không bị hỏi.
        assertThat(orderStatus(fresh)).isEqualTo("PENDING");
        verify(gateway, times(0)).query(eq(VnPayTestSupport.ref(fresh)), any());
        // Hỏi hoài không ra kết quả quá 2 ngày thì bỏ.
        assertThat(orderStatus(stuck)).isEqualTo("EXPIRED");
        assertThat(balance(centerA)).isZero();
        // Đơn vừa hỏi chưa được hỏi lại trong 10 phút.
        reconciler.runOnce();
        verify(gateway, times(1)).query(eq(VnPayTestSupport.ref(unknown)), any());
    }

    // ── Đối soát tay của Moov admin ──────────────────────────────────────────

    @Test
    void aMoovAdminCanReconcileOneOrderAndItIsAudited() throws Exception {
        StaffFixtures.Admin admin = staff.newAdmin();
        UUID order = order(centerA, 100, "PENDING", 20);
        answer(order, Kind.SUCCESS, 10_000_000L);

        mvc.perform(post("/api/moov-admin/topups/" + order + "/reconcile").header("Origin", ORIGIN).cookie(admin.cookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("CONFIRMED")).andExpect(jsonPath("$.order.status").value("PAID"));

        assertThat(balance(centerA)).isEqualTo(100);
        assertThat(jdbc.queryForMap("SELECT actor_type, actor_id, payload->>'outcome' AS outcome FROM audit_log WHERE action = 'payment.reconcile'"))
                .containsEntry("actor_type", "STAFF").containsEntry("actor_id", admin.id()).containsEntry("outcome", "CONFIRMED");
        // Chạy lại: đã PAID, không cộng thêm.
        mvc.perform(post("/api/moov-admin/topups/" + order + "/reconcile").header("Origin", ORIGIN).cookie(admin.cookie()))
                .andExpect(jsonPath("$.outcome").value("ALREADY_PAID"));
        assertThat(balance(centerA)).isEqualTo(100);
        mvc.perform(post("/api/moov-admin/topups/" + UUID.randomUUID() + "/reconcile").header("Origin", ORIGIN).cookie(admin.cookie()))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyAMoovAdminCanReconcileByHand() throws Exception {
        UUID order = order(centerA, 100, "PENDING", 20);
        answer(order, Kind.SUCCESS, 10_000_000L);

        mvc.perform(post("/api/moov-admin/topups/" + order + "/reconcile").header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/moov-admin/topups/" + order + "/reconcile").header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isForbidden());

        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(balance(centerA)).isZero();
    }

    @Test
    void theMoovAdminListsOrdersOfEveryCenterNewestFirstWithFilters() throws Exception {
        UUID oldA = order(centerA, 100, "PAID", 60);
        UUID pendingA = order(centerA, 200, "PENDING", 30);
        UUID pendingB = order(centerB, 500, "PENDING", 10);
        jdbc.update("UPDATE topup_orders SET last_checked_at = now(), failure_code = NULL WHERE id = ?", pendingA);
        StaffFixtures.Admin admin = staff.newAdmin();

        mvc.perform(get("/api/moov-admin/topups").cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[0].id").value(pendingB.toString()))
                .andExpect(jsonPath("$.items[0].centerSlug").value("center-b"))
                .andExpect(jsonPath("$.items[0].amountVnd").value(500_000))
                .andExpect(jsonPath("$.items[1].lastCheckedAt").isNotEmpty())
                .andExpect(jsonPath("$.items[2].id").value(oldA.toString()))
                .andExpect(jsonPath("$.items[2].paidAt").isNotEmpty());
        mvc.perform(get("/api/moov-admin/topups").param("status", "PENDING").param("center", centerA.toString()).cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(pendingA.toString()))
                .andExpect(jsonPath("$.items[0].centerName").isNotEmpty());
        mvc.perform(get("/api/moov-admin/topups").param("status", "PAID").param("size", "1").cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/moov-admin/topups").param("status", "paid").cookie(admin.cookie()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_STATUS"));
        // Chủ trung tâm không xem được đơn của mọi trung tâm.
        mvc.perform(get("/api/moov-admin/topups").cookie(ownerA)).andExpect(status().isForbidden());
    }

    @Test
    void theOrderListRunsTheSameNumberOfQueriesHowEverManyOrders() throws Exception {
        order(centerA, 100, "PENDING", 10);
        StaffFixtures.Admin admin = staff.newAdmin();
        int few = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/topups").cookie(admin.cookie())).andExpect(status().isOk()));

        order(centerB, 200, "PAID", 20);
        order(centerA, 300, "FAILED", 30);
        order(centerB, 400, "PENDING", 40);
        int many = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/topups").cookie(admin.cookie()))
                .andExpect(jsonPath("$.items.length()").value(4)));

        assertThat(few).as("bộ đếm câu SQL có chạy").isPositive();
        assertThat(many).isEqualTo(few);
    }

    // ── Hỗ trợ ───────────────────────────────────────────────────────────────

    /** Đơn nạp chèn thẳng vào DB (giá 1.000 VND/credit), tạo cách đây {@code minutesAgo} phút. */
    private UUID order(UUID centerId, int credits, String status, int minutesAgo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, status, created_by, created_at, expires_at, paid_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, now() - make_interval(mins => ?), now() - make_interval(mins => ?) + interval '15 minutes',
                        CASE WHEN ? = 'PAID' THEN now() ELSE NULL END)""",
                id, centerId, UUID.randomUUID(), credits, credits * 1000L, status, ownerAId, minutesAgo, minutesAgo, status);
        return id;
    }

    /** Kịch bản VNPAY trả lời khi đối soát đơn này. */
    private void answer(UUID order, Kind kind, Long amountMinor) {
        doReturn(new PaymentGateway.Result(kind, VnPayTestSupport.ref(order), "1400001", amountMinor, "00"))
                .when(gateway).query(eq(VnPayTestSupport.ref(order)), any());
    }

    private ResultActions ipn(Map<String, String> params) throws Exception {
        return ipnFrom(VNPAY_IP, params);
    }

    private ResultActions ipnFrom(String ip, Map<String, String> params) throws Exception {
        return mvc.perform(withParams(get(IPN).header("X-Client-IP", ip), params));
    }

    private static MockHttpServletRequestBuilder withParams(MockHttpServletRequestBuilder request, Map<String, String> params) {
        params.forEach(request::param);
        return request;
    }

    private static Map<String, String> unsignedFor(UUID order) {
        Map<String, String> params = new java.util.HashMap<>(VnPayTestSupport.success(order, 100_000));
        params.put("vnp_SecureHash", "00".repeat(64));
        return params;
    }

    private String orderStatus(UUID order) {
        return jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, order);
    }

    private int balance(UUID centerId) {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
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

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private interface Task<T> {
        T call() throws Exception;
    }

    private <T> List<T> inParallel(int threads, Task<T> task) throws Exception {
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
