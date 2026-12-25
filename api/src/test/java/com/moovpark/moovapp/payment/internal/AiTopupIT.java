package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.payment.TopupStats;
import com.moovpark.moovapp.payment.internal.PaymentGateway.Kind;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneId;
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
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Nạp AI Credit (plan GĐ2 B17): đơn STUDENT_AI đi cùng đường VNPAY với nạp credit của trung tâm. IPN và đối soát cộng ví của em và phần chia 20% (làm tròn
 * xuống, tỉ lệ và giá chụp lúc tạo đơn) đúng MỘT lần kể cả song song; sai số tiền không cộng gì; link trả tiền (token lưu băm, gói chụp lúc tạo, mỗi lần bấm một
 * đơn mới); Ví trung tâm, thống kê và danh sách đơn tách theo loại.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AiTopupIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String HOST_A = "center-a.app.moovpark.com";
    private static final String VNPAY_IP = "203.0.113.10";
    private static final String IPN = "/api/public/payments/vnpay/ipn";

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
    TopupReconciler reconciler;
    @Autowired
    TopupStats stats;
    @Autowired
    AiPayLinkPurger linkPurger;
    @MockitoSpyBean
    VnPayGateway gateway;
    @MockitoSpyBean
    PaypalGateway paypal;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    Cookie annaPm;

    /** Gói riêng của các test ở đây, không phụ thuộc bảng giá đang bán. */
    private static final String TEST_PACKS = "[{\"credits\": 100, \"vnd\": 79000, \"usd_cents\": 349}, {\"credits\": 300, \"vnd\": 219000, \"usd_cents\": 899}, {\"credits\": 1000, \"vnd\": 649000, \"usd_cents\": 2599}]";
    /** Bảng giá mặc định (V164): trả lại sau mỗi test vì các lớp test dùng chung một DB. */
    private static final String DEFAULT_PACKS = "[{\"credits\": 2000, \"vnd\": 299000, \"usd_cents\": 1199}, {\"credits\": 5000, \"vnd\": 599000, \"usd_cents\": 2399}, {\"credits\": 10000, \"vnd\": 999000, \"usd_cents\": 3999}]";

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        UUID ownerId = staff.createStaff("owner-a@example.com", "NONE");
        staff.addMember(centerA, ownerId, "OWNER", "ACTIVE");
        ownerA = staff.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);
        annaPm = unlocked(anna);
        // Em phải có khoá ở trung tâm mới nạp được AI Credit ở đó.
        UUID course = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, 'Starters', ?)", course, centerA, ownerId);
        for (StudentFixtures.Browser student : List.of(anna, bob)) {
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", student.studentId(), centerA, course);
        }
        jdbc.update("DELETE FROM email_outbox");
        setPacks(TEST_PACKS);
    }

    private void setPacks(String packs) {
        jdbc.update("UPDATE platform_settings SET value = ?::jsonb WHERE key = 'ai.packs'", packs);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        setPacks(DEFAULT_PACKS);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'ai.checkouts_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'ai.orders_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'ai.public_requests_per_hour'");
    }

    // ── Mua ngay (chế độ phụ huynh) ───────────────────────────────────────────

    @Test
    void aParentBuyingCreatesAStudentAiOrderWithThePriceSnapshotAndNoCenterShare() throws Exception {
        UUID request = UUID.randomUUID();
        JsonNode created = body(buy(anna, annaPm, 300, request).andExpect(status().isCreated()).andExpect(jsonPath("$.created").value(true))
                .andExpect(jsonPath("$.order.credits").value(300)).andExpect(jsonPath("$.order.amountVnd").value(219_000)).andExpect(jsonPath("$.order.status").value("PENDING")));
        assertThat(created.get("paymentUrl").asText()).contains("vnp_SecureHash").contains("vnp_Amount=21900000");
        UUID order = UUID.fromString(created.at("/order/id").asText());
        assertThat(jdbc.queryForMap("SELECT kind, provider, student_id, center_id, created_by, center_share_percent, pay_link_id, credits, amount_vnd FROM topup_orders WHERE id = ?", order))
                .containsEntry("kind", "STUDENT_AI").containsEntry("provider", "VNPAY").containsEntry("student_id", anna.studentId()).containsEntry("center_id", centerA)
                .containsEntry("created_by", null).containsEntry("center_share_percent", 0).containsEntry("pay_link_id", null).containsEntry("credits", 300).containsEntry("amount_vnd", 219_000L);
        assertThat(jdbc.queryForMap("SELECT actor_type, actor_id, center_id FROM audit_log WHERE action = 'ai.topup_create'")).containsEntry("actor_type", "STUDENT").containsEntry("actor_id", anna.studentId());
        // Gửi lặp cùng requestId: đơn cũ, không tạo đơn thứ hai.
        buy(anna, annaPm, 300, request).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.order.id").value(order.toString()));
        assertThat(count("topup_orders")).isEqualTo(1);
        // Cùng requestId nhưng gói khác: lỗi của người gọi.
        buy(anna, annaPm, 100, request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void aRequestIdAlreadyUsedByACenterCreditOrderIsA409NotA500() throws Exception {
        // UNIQUE (center_id, request_id) là chung cho cả hai loại đơn: đơn nạp credit của trung tâm giữ requestId thì đơn AI dùng lại nó phải ra 409.
        UUID request = UUID.randomUUID();
        jdbc.update("INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, created_by, expires_at) VALUES (?, ?, ?, 10, 10000, (SELECT id FROM staff_users LIMIT 1), now() + interval '15 minutes')",
                UUID.randomUUID(), centerA, request);
        buy(anna, annaPm, 300, request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(count("topup_orders")).isEqualTo(1);
    }

    @Test
    void anotherStudentCannotReuseSomeoneElsesRequestIdToSeeTheirOrder() throws Exception {
        UUID request = UUID.randomUUID();
        buy(anna, annaPm, 300, request).andExpect(status().isCreated());
        buy(bob, unlocked(bob), 300, request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(count("topup_orders")).isEqualTo(1);
    }

    @Test
    void buyingNeedsTheUnlockedSessionAKnownPackAnActiveCenterAndAConfiguredGateway() throws Exception {
        mvc.perform(post("/api/student/parent/ai-credit/orders").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"credits\":300,\"requestId\":\"" + UUID.randomUUID() + "\"}")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        buy(anna, annaPm, 250, UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PACK"));
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));
        jdbc.update("UPDATE centers SET status = 'ACTIVE' WHERE id = ?", centerA);
        doReturn(false).when(gateway).configured();
        buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_CONFIGURED"));
        assertThat(count("topup_orders")).isZero();
    }

    @Test
    void ordersPerStudentPerHourAreLimited() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.orders_per_hour'");
        buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated());
        buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated());
        buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isTooManyRequests());
        buy(bob, unlocked(bob), 100, UUID.randomUUID()).andExpect(status().isCreated()); // hạn mức theo từng em
    }

    @Test
    void theParentSeesTheirChildsAiOrdersNewestFirstAndNoOneElses() throws Exception {
        UUID first = orderId(buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated()));
        UUID second = orderId(buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isCreated()));
        buy(bob, unlocked(bob), 100, UUID.randomUUID()).andExpect(status().isCreated());
        mvc.perform(get("/api/student/parent/ai-credit/orders").header("X-Forwarded-Host", HOST_A).cookie(anna.access(), anna.device(), annaPm)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items[0].id").value(second.toString())).andExpect(jsonPath("$.items[1].id").value(first.toString()));
        mvc.perform(get("/api/student/parent/ai-credit/orders").header("X-Forwarded-Host", HOST_A).cookie(anna.cookies())).andExpect(status().isForbidden());
    }

    // ── Chốt kết quả ──────────────────────────────────────────────────────────

    @Test
    void aSuccessIpnCreditsTheStudentWalletExactlyOnceAndMoovKeepsAllTheMoney() throws Exception {
        UUID order = orderId(buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isCreated()));
        ipn(VnPayTestSupport.success(order, 219_000)).andExpect(status().isOk()).andExpect(jsonPath("$.RspCode").value("00"));

        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, order)).isEqualTo("PAID");
        assertThat(wallets.balance(anna.studentId())).isEqualTo(300);
        assertThat(jdbc.queryForMap("SELECT entry_type, delta, amount_vnd, idempotency_key FROM ai_credit_ledger")).containsEntry("entry_type", "PURCHASE").containsEntry("delta", 300)
                .containsEntry("amount_vnd", 219_000L).containsEntry("idempotency_key", "ai-topup:" + order);
        // C1: Moov giữ 100%, trung tâm không có doanh thu AI.
        assertThat(count("center_ai_revenue")).isZero();
        assertThat(count("center_ai_revenue_ledger")).isZero();
        // Ví credit của trung tâm không đổi: đây không phải nạp credit của trung tâm.
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isZero();
        assertThat(count("credit_ledger")).isZero();
        assertThat(jdbc.queryForMap("SELECT actor_type, payload->>'source' AS source FROM audit_log WHERE action = 'ai.topup'"))
                .containsEntry("actor_type", "SYSTEM").containsEntry("source", "IPN");
        // Gọi lặp: không cộng thêm.
        for (int i = 0; i < 3; i++) {
            ipn(VnPayTestSupport.success(order, 219_000)).andExpect(jsonPath("$.RspCode").value("02"));
        }
        assertThat(wallets.balance(anna.studentId())).isEqualTo(300);
        assertThat(count("ai_credit_ledger")).isEqualTo(1);
        assertThat(count("center_ai_revenue_ledger")).isZero();
    }

    @Test
    void parallelIpnsAndReconciliationsOfTheSameOrderCreditOnce() throws Exception {
        UUID order = orderId(buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isCreated()));
        doReturn(new PaymentGateway.Result(Kind.SUCCESS, VnPayTestSupport.ref(order), "1400001", 21_900_000L, "00")).when(gateway).query(VnPayTestSupport.ref(order), null);
        Map<String, String> params = VnPayTestSupport.success(order, 219_000);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return ipn(params).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> f : futures) {
                assertThat(f.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(wallets.balance(anna.studentId())).isEqualTo(300);
        assertThat(count("ai_credit_ledger")).isEqualTo(1);
        assertThat(count("center_ai_revenue_ledger")).isZero();
    }

    @Test
    void aWrongAmountOrABadSignatureAddsNothing() throws Exception {
        UUID order = orderId(buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isCreated()));
        ipn(VnPayTestSupport.signed(order, 21_800_000L, "00", "00")).andExpect(jsonPath("$.RspCode").value("04"));
        Map<String, String> forged = VnPayTestSupport.success(order, 219_000);
        forged.put("vnp_Amount", "100");
        ipn(forged).andExpect(jsonPath("$.RspCode").value("97"));
        assertThat(wallets.balance(anna.studentId())).isZero();
        assertThat(count("ai_credit_ledger")).isZero();
        assertThat(count("center_ai_revenue_ledger")).isZero();
        assertThat(jdbc.queryForMap("SELECT status, failure_code FROM topup_orders WHERE id = ?", order)).containsEntry("status", "FAILED").containsEntry("failure_code", "AMOUNT");
    }

    @Test
    void aSuccessAfterAFailureIsStillCreditedBecauseTheMoneyWasTaken() throws Exception {
        UUID order = orderId(buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated()));
        ipn(VnPayTestSupport.signed(order, 7_900_000L, "24", "02")).andExpect(jsonPath("$.RspCode").value("00")); // khách huỷ
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, order)).isEqualTo("CANCELLED");
        assertThat(wallets.balance(anna.studentId())).isZero();
        ipn(VnPayTestSupport.success(order, 79_000)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(wallets.balance(anna.studentId())).isEqualTo(100);
    }

    @Test
    void reconciliationCreditsAnOrderWhoseIpnWasMissed() throws Exception {
        UUID order = orderId(buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated()));
        jdbc.update("UPDATE topup_orders SET created_at = now() - interval '20 minutes', expires_at = now() - interval '5 minutes' WHERE id = ?", order);
        org.mockito.Mockito.doReturn(new PaymentGateway.Result(Kind.SUCCESS, VnPayTestSupport.ref(order), "1400002", 7_900_000L, "00")).when(gateway).query(
                org.mockito.ArgumentMatchers.eq(VnPayTestSupport.ref(order)), org.mockito.ArgumentMatchers.any());
        assertThat(reconciler.runOnce()).isEqualTo(1);
        assertThat(wallets.balance(anna.studentId())).isEqualTo(100);
        assertThat(jdbc.queryForMap("SELECT payload->>'source' AS source FROM audit_log WHERE action = 'ai.topup'")).containsEntry("source", "RECONCILE");
        assertThat(reconciler.runOnce()).isZero();
        assertThat(count("ai_credit_ledger")).isEqualTo(1);
    }

    @Test
    void anOrderCreatedBeforeThePriceChangeKeepsItsPriceAndNeverSharesRevenue() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 50, \"vnd\": 10001}]' WHERE key = 'ai.packs'");
        UUID order = orderId(buy(anna, annaPm, 50, UUID.randomUUID()).andExpect(status().isCreated()));
        // Moov đổi giá gói sau khi đơn đã tạo: đơn cũ giữ giá đã báo.
        jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 50, \"vnd\": 99999}]' WHERE key = 'ai.packs'");
        ipn(VnPayTestSupport.success(order, 10_001)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(wallets.balance(anna.studentId())).isEqualTo(50);
        // Đơn tạo trước khi bỏ chia vẫn có center_share_percent cũ: chốt đơn KHÔNG chia (áp cho mọi đơn trả sau khi deploy).
        jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 50, \"vnd\": 10001}]' WHERE key = 'ai.packs'");
        UUID legacy = orderId(buy(anna, annaPm, 50, UUID.randomUUID()).andExpect(status().isCreated()));
        jdbc.update("UPDATE topup_orders SET center_share_percent = 20 WHERE id = ?", legacy);
        ipn(VnPayTestSupport.success(legacy, 10_001)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(count("center_ai_revenue_ledger")).isZero();
        assertThat(wallets.balance(anna.studentId())).isEqualTo(100);
    }


    // ── Trung tâm ở nước ngoài: PayPal, USD ───────────────────────────────────

    private static final String PAYPAL_ORDER = "5O190127TN364715T";

    private void centerAbroad() {
        jdbc.update("UPDATE centers SET billing_country = 'US' WHERE id = ?", centerA);
        doReturn(true).when(paypal).configured();
        doReturn(new PaypalGateway.Checkout(PAYPAL_ORDER, "https://www.sandbox.paypal.com/checkoutnow?token=" + PAYPAL_ORDER)).when(paypal).create(any());
    }

    @Test
    void aParentMayChooseVndOrUsdWhateverTheCountryOfTheCenterAndTheChoiceIsPartOfTheRequestKey() throws Exception {
        centerAbroad();
        UUID request = UUID.randomUUID();
        buyVia(anna, annaPm, 300, request, "VNPAY").andExpect(status().isCreated()).andExpect(jsonPath("$.order.provider").value("VNPAY")).andExpect(jsonPath("$.order.currency").value("VND"));
        buyVia(anna, annaPm, 300, request, "VNPAY").andExpect(status().isOk()).andExpect(jsonPath("$.order.provider").value("VNPAY"));
        buyVia(anna, annaPm, 300, request, "PAYPAL").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        buyVia(anna, annaPm, 300, UUID.randomUUID(), "PAYPAL").andExpect(status().isCreated()).andExpect(jsonPath("$.order.provider").value("PAYPAL")).andExpect(jsonPath("$.order.currency").value("USD"));
        jdbc.update("UPDATE centers SET billing_country = 'VN' WHERE id = ?", centerA);
        buyVia(anna, annaPm, 300, UUID.randomUUID(), "PAYPAL").andExpect(status().isCreated()).andExpect(jsonPath("$.order.currency").value("USD"));
        mvc.perform(post("/api/student/parent/ai-credit/orders").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(anna.access(), anna.device(), annaPm)
                .contentType(MediaType.APPLICATION_JSON).content("{\"credits\":300,\"requestId\":\"" + UUID.randomUUID() + "\",\"provider\":\"STRIPE\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void aParentAtAnForeignCenterBuysDiamondsInUsdThroughPaypalAndTheSettledOrderIsBookedInUsd() throws Exception {
        centerAbroad();
        UUID request = UUID.randomUUID();
        JsonNode created = body(buy(anna, annaPm, 300, request).andExpect(status().isCreated()).andExpect(jsonPath("$.order.provider").value("PAYPAL")).andExpect(jsonPath("$.order.currency").value("USD"))
                .andExpect(jsonPath("$.order.amountMinor").value(899)).andExpect(jsonPath("$.order.amountVnd").value(0)));
        assertThat(created.get("paymentUrl").asText()).contains("paypal.com").contains(PAYPAL_ORDER);
        UUID order = UUID.fromString(created.at("/order/id").asText());
        assertThat(jdbc.queryForMap("SELECT kind, provider, currency, amount_minor, amount_vnd, provider_ref FROM topup_orders WHERE id = ?", order))
                .containsEntry("kind", "STUDENT_AI").containsEntry("provider", "PAYPAL").containsEntry("currency", "USD").containsEntry("amount_minor", 899L).containsEntry("amount_vnd", 0L)
                .containsEntry("provider_ref", PAYPAL_ORDER);
        // Gửi lặp: cùng đơn, cùng link, KHÔNG tạo đơn PayPal thứ hai.
        buy(anna, annaPm, 300, request).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.paymentUrl").value(created.get("paymentUrl").asText()));
        verify(paypal, times(1)).create(any());

        // Khách duyệt xong, PayPal đưa về: capture phía server, rồi về đúng trang kết quả Kim cương (không phải trang nạp credit).
        doReturn(new PaymentGateway.Result(Kind.SUCCESS, order.toString().replace("-", ""), "CAP1", 899L, "COMPLETED")).when(paypal).capture(PAYPAL_ORDER);
        mvc.perform(get("/api/public/payments/paypal/return/" + order).param("token", PAYPAL_ORDER)).andExpect(status().isFound())
                .andExpect(header().string("Location", "https://app.moovpark.com/payments/ai/" + order));
        assertThat(wallets.balance(anna.studentId())).isEqualTo(300);
        assertThat(jdbc.queryForMap("SELECT currency, amount_minor, amount_vnd FROM ai_credit_ledger WHERE entry_type = 'PURCHASE'")).containsEntry("currency", "USD").containsEntry("amount_minor", 899L)
                .containsEntry("amount_vnd", null);
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, order)).isEqualTo("PAID");
        // PayPal báo sai số tiền thì không cộng gì.
        UUID wrong = orderId(buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated()));
        doReturn(new PaymentGateway.Result(Kind.SUCCESS, wrong.toString().replace("-", ""), "CAP2", 1L, "COMPLETED")).when(paypal).capture(PAYPAL_ORDER);
        mvc.perform(get("/api/public/payments/paypal/return/" + wrong).param("token", PAYPAL_ORDER)).andExpect(status().isFound());
        assertThat(wallets.balance(anna.studentId())).isEqualTo(300);
    }

    @Test
    void aPackWithoutAUsdPriceIsNotSoldAtAForeignCenterButStillAtAVietnameseOne() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 100, \"vnd\": 79000}, {\"credits\": 300, \"vnd\": 219000, \"usd_cents\": 899}]' WHERE key = 'ai.packs'");
        buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated()).andExpect(jsonPath("$.order.currency").value("VND"));
        centerAbroad();
        buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PACK_NOT_AVAILABLE"));
        payLink(anna, 100).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PACK_NOT_AVAILABLE"));
        buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isCreated()).andExpect(jsonPath("$.order.currency").value("USD"));
    }

    @Test
    void paypalIsOffWhenNotConfiguredAndTheOrderIsNotCreated() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US' WHERE id = ?", centerA);
        doReturn(false).when(paypal).configured();
        buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_CONFIGURED"));
        assertThat(count("topup_orders")).isZero();
    }

    @Test
    void aPayLinkShowsAndChargesTheUsdPriceAtAForeignCenterAndTheEmailSaysDollars() throws Exception {
        centerAbroad();
        JsonNode link = body(payLink(anna, 300).andExpect(status().isCreated()).andExpect(jsonPath("$.currency").value("USD")).andExpect(jsonPath("$.amountMinor").value(899)));
        String url = link.get("url").asText();
        String token = url.substring(url.lastIndexOf('/') + 1);
        assertThat(jdbc.queryForMap("SELECT amount_vnd, amount_usd_cents FROM ai_pay_links")).containsEntry("amount_vnd", 219_000L).containsEntry("amount_usd_cents", 899L);
        assertThat(jdbc.queryForObject("SELECT payload->>'price' FROM email_outbox", String.class)).isEqualTo("$8.99");
        mvc.perform(get("/api/public/ai-pay/" + token).header("Origin", ORIGIN)).andExpect(status().isOk()).andExpect(jsonPath("$.currency").value("USD")).andExpect(jsonPath("$.amountMinor").value(899));
        JsonNode first = body(checkout(token).andExpect(status().isCreated()).andExpect(jsonPath("$.order.provider").value("PAYPAL")).andExpect(jsonPath("$.paymentUrl").value(org.hamcrest.Matchers.containsString("paypal.com"))));
        UUID order = UUID.fromString(first.at("/order/id").asText());
        assertThat(jdbc.queryForObject("SELECT pay_link_id IS NOT NULL FROM topup_orders WHERE id = ?", Boolean.class, order)).isTrue();
        // Bấm lần hai khi đơn còn sống: dùng lại đơn, không gọi PayPal lần nữa.
        checkout(token).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false));
        verify(paypal, times(1)).create(any());
    }

    @Test
    void aPayLinkCreatedBeforeUsdPricesExistedStillWorksAtAForeignCenterWithTheCurrentUsdPrice() throws Exception {
        String token = tokenOf(payLink(anna, 300).andExpect(status().isCreated()));
        jdbc.update("UPDATE ai_pay_links SET amount_usd_cents = NULL"); // như link tạo trước V81
        centerAbroad();
        mvc.perform(get("/api/public/ai-pay/" + token).header("Origin", ORIGIN)).andExpect(status().isOk()).andExpect(jsonPath("$.currency").value("USD")).andExpect(jsonPath("$.amountMinor").value(899));
        checkout(token).andExpect(status().isCreated()).andExpect(jsonPath("$.order.amountMinor").value(899));
    }

    // ── Link trả tiền ─────────────────────────────────────────────────────────

    @Test
    void theStudentCreatesAPayLinkThatIsEmailedEncryptedAndStoredOnlyAsAHash() throws Exception {
        JsonNode link = body(payLink(anna, 300).andExpect(status().isCreated()).andExpect(jsonPath("$.credits").value(300)).andExpect(jsonPath("$.amountVnd").value(219_000))
                .andExpect(jsonPath("$.emailed").value(true)));
        String url = link.get("url").asText();
        String token = url.substring(url.lastIndexOf('/') + 1);
        assertThat(url).startsWith("https://app.moovpark.com/pay/ai/");
        assertThat(token).hasSize(43);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM ai_pay_links", String.class)).isEqualTo(TokenCodec.hash(token)).isNotEqualTo(token);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_pay_links WHERE token_hash = ?", Long.class, token)).isZero();
        assertThat(jdbc.queryForMap("SELECT to_email, template, locale FROM email_outbox")).containsEntry("to_email", "student1@example.com").containsEntry("template", "ai-pay-link").containsEntry("locale", "vi");
        String stored = jdbc.queryForObject("SELECT payload->>'payUrl' FROM email_outbox", String.class);
        assertThat(stored).startsWith("enc:").doesNotContain(token);
        assertThat(outbox.revealValue("payUrl", stored)).isEqualTo(url);
        assertThat(jdbc.queryForMap("SELECT credits, amount_vnd, paid_at FROM ai_pay_links")).containsEntry("credits", 300).containsEntry("amount_vnd", 219_000L).containsEntry("paid_at", null);
        assertThat(jdbc.queryForObject("SELECT expires_at > now() + interval '23 hours' AND expires_at <= now() + interval '24 hours' FROM ai_pay_links", Boolean.class)).isTrue();
    }

    @Test
    void thePublicPageShowsThePackAndTheCenterButNothingAboutTheChild() throws Exception {
        String token = tokenOf(payLink(anna, 300).andExpect(status().isCreated()));
        String response = mvc.perform(get("/api/public/ai-pay/" + token)).andExpect(status().isOk()).andExpect(jsonPath("$.credits").value(300)).andExpect(jsonPath("$.amountVnd").value(219_000))
                .andExpect(jsonPath("$.centerName").isNotEmpty()).andExpect(jsonPath("$.expiresAt").exists()).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain(anna.studentId().toString()).doesNotContain("student1").doesNotContain("studentId");
        mvc.perform(get("/api/public/ai-pay/" + "x".repeat(43))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LINK_NOT_FOUND"));
        mvc.perform(get("/api/public/ai-pay/short")).andExpect(status().isNotFound());
    }

    @Test
    void aSecondClickOnPayReusesTheLiveOrderAnExpiredOneGetsANewOrderAndAPaidLinkCreatesNoMoreAndTheLinkPriceIsTheOneAtCreation() throws Exception {
        String token = tokenOf(payLink(anna, 300).andExpect(status().isCreated()));
        jdbc.update("UPDATE platform_settings SET value = '[{\"credits\": 300, \"vnd\": 999000}]' WHERE key = 'ai.packs'"); // Moov đổi giá sau khi link đã gửi
        JsonNode first = body(checkout(token).andExpect(status().isCreated()).andExpect(jsonPath("$.order.amountVnd").value(219_000)).andExpect(jsonPath("$.paymentUrl").isNotEmpty()));
        // Bấm lần hai (hay mở hai tab) khi đơn trước còn sống: cùng đơn, không có hai đơn cùng thanh toán được (trả hai lần cho một gói).
        JsonNode again = body(checkout(token).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.paymentUrl").isNotEmpty()));
        assertThat(again.at("/order/id").asText()).isEqualTo(first.at("/order/id").asText());
        assertThat(count("topup_orders")).isEqualTo(1);
        jdbc.update("UPDATE topup_orders SET expires_at = now() - interval '1 minute'");
        JsonNode second = body(checkout(token).andExpect(status().isCreated()));
        assertThat(first.at("/order/id").asText()).isNotEqualTo(second.at("/order/id").asText());
        assertThat(jdbc.queryForList("SELECT pay_link_id FROM topup_orders WHERE kind = 'STUDENT_AI'", UUID.class)).hasSize(2).doesNotContainNull();
        assertThat(jdbc.queryForList("SELECT student_id FROM topup_orders", UUID.class)).containsOnly(anna.studentId());

        UUID paid = UUID.fromString(second.at("/order/id").asText());
        ipn(VnPayTestSupport.success(paid, 219_000)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(jdbc.queryForObject("SELECT paid_at IS NOT NULL FROM ai_pay_links", Boolean.class)).isTrue();
        assertThat(wallets.balance(anna.studentId())).isEqualTo(300);
        checkout(token).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LINK_USED"));
        assertThat(count("topup_orders")).isEqualTo(2);
        // Đơn còn lại của link vẫn là PENDING và trả muộn thì vẫn được cộng (tiền đã thu): đây là hành vi chung của mọi đơn.
    }

    @Test
    void anExpiredLinkIs410AndAnUnknownOneIs404AndCheckoutsAreRateLimitedPerLink() throws Exception {
        String token = tokenOf(payLink(anna, 100).andExpect(status().isCreated()));
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.checkouts_per_hour'");
        checkout(token).andExpect(status().isCreated());
        checkout(token).andExpect(status().isOk()); // đơn đầu còn sống: dùng lại, nhưng vẫn tính vào hạn mức bấm
        checkout(token).andExpect(status().isTooManyRequests());
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE ai_pay_links SET expires_at = now() - interval '1 second'");
        mvc.perform(get("/api/public/ai-pay/" + token)).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("LINK_EXPIRED"));
        checkout(token).andExpect(status().isGone());
        checkout("y".repeat(43)).andExpect(status().isNotFound());
    }

    @Test
    void creatingLinksIsLimitedLikeOrdersAndNeedsAKnownPackAndAnActiveCenter() throws Exception {
        payLink(anna, 250).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PACK"));
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.orders_per_hour'");
        payLink(anna, 100).andExpect(status().isCreated());
        payLink(anna, 100).andExpect(status().isCreated());
        payLink(anna, 100).andExpect(status().isTooManyRequests());
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        payLink(bob, 100).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));
        mvc.perform(post("/api/student/ai-credit/pay-links").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{\"credits\":100}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void noLinkOrEmailIsCreatedWhenThePaymentGatewayIsNotConfigured() throws Exception {
        doReturn(false).when(gateway).configured();
        payLink(anna, 300).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_CONFIGURED"));
        assertThat(count("ai_pay_links")).isZero();
        assertThat(count("email_outbox")).isZero();
        assertThat(count("audit_log")).isZero();
    }

    @Test
    void aStudentWithoutACourseAtThisCenterCannotCreateAWalletALinkOrAnOrder() throws Exception {
        jdbc.update("DELETE FROM enrollments");
        payLink(anna, 300).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        assertThat(count("ai_pay_links")).isZero();
        assertThat(count("topup_orders")).isZero();
        assertThat(count("student_ai_balances")).isZero();
        // Hết hạn thì vẫn là học sinh của trung tâm (xem sổ, nạp tiếp): chỉ chưa từng vào mới bị từ chối.
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) SELECT ?, ?, id, now() - interval '10 days', now() - interval '1 day' FROM courses LIMIT 1", anna.studentId(), centerA);
        payLink(anna, 300).andExpect(status().isCreated());
    }

    @Test
    void aCentersOwnerCannotReplayAStudentOrdersRequestIdThroughTheCreditTopupEndpoint() throws Exception {
        UUID request = UUID.randomUUID();
        buy(anna, annaPm, 300, request).andExpect(status().isCreated());
        mvc.perform(post("/api/admin/topups").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"credits\":300,\"requestId\":\"" + request + "\"}")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(count("topup_orders")).isEqualTo(1);
    }

    @Test
    void thePublicPageIsRateLimitedPerIpButTheResultLookupIsNot() throws Exception {
        String token = tokenOf(payLink(anna, 100).andExpect(status().isCreated()));
        UUID order = orderId(buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated()));
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.public_requests_per_hour'");
        mvc.perform(get("/api/public/ai-pay/" + token)).andExpect(status().isOk());
        mvc.perform(get("/api/public/ai-pay/" + token)).andExpect(status().isOk());
        mvc.perform(get("/api/public/ai-pay/" + token)).andExpect(status().isTooManyRequests());
        checkout(token).andExpect(status().isTooManyRequests()); // cùng bộ đếm theo IP
        for (int i = 0; i < 6; i++) {
            mvc.perform(get("/api/public/payments/ai/" + order)).andExpect(status().isOk()); // trang kết quả hỏi lại liên tục không ăn hạn mức
        }
    }

    @Test
    void theParentListsRunAFixedNumberOfStatementsWhateverTheNumberOfRows() throws Exception {
        buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated());
        tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 100, 79_000, UUID.randomUUID()));
        for (String path : List.of("/api/student/parent/ai-credit/orders", "/api/student/parent/ai-credit/ledger")) {
            mvc.perform(get(path).header("X-Forwarded-Host", HOST_A).cookie(anna.access(), anna.device(), annaPm)).andExpect(status().isOk()); // làm nóng
            int few = QueryCounter.count(() -> mvc.perform(get(path).header("X-Forwarded-Host", HOST_A).cookie(anna.access(), anna.device(), annaPm)).andExpect(status().isOk()));
            jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'ai.orders_per_hour'");
            for (int i = 0; i < 12; i++) {
                buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated());
                UUID extra = UUID.randomUUID();
                tx.executeWithoutResult(s -> wallets.purchase(anna.studentId(), centerA, 10, 7_000, extra));
            }
            assertThat(QueryCounter.count(() -> mvc.perform(get(path + "?size=50").header("X-Forwarded-Host", HOST_A).cookie(anna.access(), anna.device(), annaPm)).andExpect(status().isOk()))).isEqualTo(few);
        }
    }

    @Test
    void expiredPayLinksAreCleanedAfterAWeekExceptTheOnesAnOrderPointsTo() throws Exception {
        String old = tokenOf(payLink(anna, 100).andExpect(status().isCreated()));
        String referenced = tokenOf(payLink(anna, 300).andExpect(status().isCreated()));
        String recent = tokenOf(payLink(bob, 100).andExpect(status().isCreated()));
        checkout(referenced).andExpect(status().isCreated()); // có đơn tham chiếu link này
        jdbc.update("UPDATE ai_pay_links SET expires_at = now() - interval '8 days' WHERE token_hash IN (?, ?)", TokenCodec.hash(old), TokenCodec.hash(referenced));
        jdbc.update("UPDATE ai_pay_links SET expires_at = now() - interval '2 days' WHERE token_hash = ?", TokenCodec.hash(recent));
        assertThat(linkPurger.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT token_hash FROM ai_pay_links", String.class)).containsExactlyInAnyOrder(TokenCodec.hash(referenced), TokenCodec.hash(recent));
        assertThat(linkPurger.runOnce()).isZero();
    }

    @Test
    void aSuspendedCenterBlocksPayingAnExistingLink() throws Exception {
        String token = tokenOf(payLink(anna, 100).andExpect(status().isCreated()));
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        checkout(token).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));
    }

    // ── Kết quả công khai và tách theo loại ───────────────────────────────────

    @Test
    void thePublicResultPageShowsTheAiOrderStatusAndOnlyForAiOrders() throws Exception {
        UUID order = orderId(buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isCreated()));
        mvc.perform(get("/api/public/payments/ai/" + order)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.credits").value(300))
                .andExpect(jsonPath("$.centerSlug").value("center-a"))
                // Biên nhận của phụ huynh: số tiền thật, tiền tệ, cổng và thời điểm; chưa trả thì chưa có paidAt. Không có dữ liệu nào về em.
                .andExpect(jsonPath("$.provider").value("VNPAY")).andExpect(jsonPath("$.currency").value("VND")).andExpect(jsonPath("$.amountMinor").value(21_900_000))
                .andExpect(jsonPath("$.createdAt").isString()).andExpect(jsonPath("$.paidAt").doesNotExist()).andExpect(jsonPath("$.studentId").doesNotExist());
        ipn(VnPayTestSupport.success(order, 219_000));
        mvc.perform(get("/api/public/payments/ai/" + order)).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.paidAt").isString());
        // Trang kết quả nạp credit không lộ đơn nạp AI, và ngược lại.
        mvc.perform(get("/api/public/payments/topups/" + order)).andExpect(status().isNotFound());
        UUID centerOrder = UUID.randomUUID();
        jdbc.update("INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, created_by, expires_at) VALUES (?, ?, ?, 10, 10000, (SELECT id FROM staff_users LIMIT 1), now() + interval '15 minutes')",
                centerOrder, centerA, UUID.randomUUID());
        mvc.perform(get("/api/public/payments/ai/" + centerOrder)).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/payments/ai/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void theCentersWalletOrdersAndTheStatsOnlyCountCenterCreditOrders() throws Exception {
        UUID aiOrder = orderId(buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isCreated()));
        ipn(VnPayTestSupport.success(aiOrder, 219_000));
        UUID centerOrder = UUID.randomUUID();
        jdbc.update("INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, created_by, status, paid_at, expires_at) VALUES (?, ?, ?, 10, 10000, (SELECT id FROM staff_users LIMIT 1), 'PAID', now(), now() + interval '15 minutes')",
                centerOrder, centerA, UUID.randomUUID());
        mvc.perform(get("/api/admin/topups").header("X-Forwarded-Host", HOST_A).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(centerOrder.toString()));
        mvc.perform(get("/api/admin/topups/" + aiOrder).header("X-Forwarded-Host", HOST_A).cookie(ownerA)).andExpect(status().isNotFound());
        TopupStats.TopupSummary summary = stats.summary(ZoneId.of("Asia/Ho_Chi_Minh"), 1);
        assertThat(summary.months().get(0).amountVnd()).isEqualTo(10_000);
        assertThat(summary.months().get(0).orders()).isEqualTo(1);
        // Đơn nạp AI chờ thanh toán không tính vào "đơn đang chờ" của nạp credit.
        buy(anna, annaPm, 100, UUID.randomUUID()).andExpect(status().isCreated());
        assertThat(stats.summary(ZoneId.of("Asia/Ho_Chi_Minh"), 1).pending()).isZero();
    }

    @Test
    void theMoovAdminListFiltersByKindAndDefaultsToCenterCredit() throws Exception {
        UUID aiOrder = orderId(buy(anna, annaPm, 300, UUID.randomUUID()).andExpect(status().isCreated()));
        UUID centerOrder = UUID.randomUUID();
        jdbc.update("INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, created_by, expires_at) VALUES (?, ?, ?, 10, 10000, (SELECT id FROM staff_users LIMIT 1), now() + interval '15 minutes')",
                centerOrder, centerA, UUID.randomUUID());
        StaffFixtures.Admin admin = staff.newAdmin();
        mvc.perform(get("/api/moov-admin/topups").cookie(admin.cookie())).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].kind").value("CENTER_CREDIT"))
                .andExpect(jsonPath("$.items[0].id").value(centerOrder.toString()));
        mvc.perform(get("/api/moov-admin/topups?kind=STUDENT_AI").cookie(admin.cookie())).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(aiOrder.toString()))
                .andExpect(jsonPath("$.items[0].kind").value("STUDENT_AI")).andExpect(jsonPath("$.items[0].centerSlug").value("center-a"));
        mvc.perform(get("/api/moov-admin/topups?kind=ALL").cookie(admin.cookie())).andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/moov-admin/topups?kind=OTHER").cookie(admin.cookie())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_KIND"));
        // Moov admin đối soát tay được cả đơn nạp AI (cùng đường).
        doReturn(new PaymentGateway.Result(Kind.SUCCESS, VnPayTestSupport.ref(aiOrder), "1400003", 21_900_000L, "00")).when(gateway).query(
                org.mockito.ArgumentMatchers.eq(VnPayTestSupport.ref(aiOrder)), org.mockito.ArgumentMatchers.any());
        mvc.perform(post("/api/moov-admin/topups/" + aiOrder + "/reconcile").header("Origin", ORIGIN).cookie(admin.cookie())).andExpect(jsonPath("$.outcome").value("CONFIRMED"));
        assertThat(wallets.balance(anna.studentId())).isEqualTo(300);
    }

    @Test
    void theDatabaseKeepsTheTwoOrderKindsApart() {
        assertThatCheckFails("INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, kind, created_by, student_id, center_share_percent, expires_at) "
                + "VALUES (gen_random_uuid(), '" + centerA + "', gen_random_uuid(), 1, 5000, 'CENTER_CREDIT', (SELECT id FROM staff_users LIMIT 1), '" + anna.studentId() + "', 20, now())");
        assertThatCheckFails("INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, kind, expires_at) VALUES (gen_random_uuid(), '" + centerA + "', gen_random_uuid(), 1, 5000, 'STUDENT_AI', now())");
        assertThatCheckFails("INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, kind, student_id, center_share_percent, expires_at) "
                + "VALUES (gen_random_uuid(), '" + centerA + "', gen_random_uuid(), 1, 5000, 'STUDENT_AI', '" + anna.studentId() + "', 101, now())");
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private void assertThatCheckFails(String sql) {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(sql)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private Cookie unlocked(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }

    private ResultActions buy(StudentFixtures.Browser by, Cookie pm, int credits, UUID requestId) throws Exception {
        return mvc.perform(post("/api/student/parent/ai-credit/orders").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(by.access(), by.device(), pm)
                .contentType(MediaType.APPLICATION_JSON).content("{\"credits\":" + credits + ",\"requestId\":\"" + requestId + "\"}"));
    }

    private ResultActions buyVia(StudentFixtures.Browser by, Cookie pm, int credits, UUID requestId, String provider) throws Exception {
        return mvc.perform(post("/api/student/parent/ai-credit/orders").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(by.access(), by.device(), pm)
                .contentType(MediaType.APPLICATION_JSON).content("{\"credits\":" + credits + ",\"requestId\":\"" + requestId + "\",\"provider\":\"" + provider + "\"}"));
    }

    private ResultActions payLink(StudentFixtures.Browser by, int credits) throws Exception {
        return mvc.perform(post("/api/student/ai-credit/pay-links").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"credits\":" + credits + "}"));
    }

    private ResultActions checkout(String token) throws Exception {
        return mvc.perform(post("/api/public/ai-pay/" + token + "/checkout").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    private ResultActions ipn(Map<String, String> params) throws Exception {
        MockHttpServletRequestBuilder request = get(IPN).header("X-Client-IP", VNPAY_IP);
        params.forEach(request::param);
        return mvc.perform(request);
    }

    private UUID orderId(ResultActions result) throws Exception {
        return UUID.fromString(body(result).at("/order/id").asText());
    }

    private String tokenOf(ResultActions result) throws Exception {
        String url = body(result).get("url").asText();
        return url.substring(url.lastIndexOf('/') + 1);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
