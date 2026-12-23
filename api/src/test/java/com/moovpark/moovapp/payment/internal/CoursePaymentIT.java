package com.moovpark.moovapp.payment.internal;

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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thanh toán đơn mua khoá bằng cổng của Moov (Nhóm 11, K1b, V96): đơn COURSE dùng chung đường IPN, capture PayPal và đối soát với
 * nạp credit. Cổng báo đã trả thì tạo đúng một mã và gửi email, không cộng credit; lỗi ở cửa hàng rollback cả việc chốt (đơn cổng còn
 * PENDING, cổng gọi lại); cổng của Moov chỉ dành cho trung tâm bán lẻ của Moov.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CoursePaymentIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String VNPAY_IP = "203.0.113.10";
    private static final String IPN = "/api/public/payments/vnpay/ipn";
    private static final String PAYPAL_ORDER = "PP-COURSE-1";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @MockitoSpyBean
    PaypalGateway paypal;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID retail;
    UUID other;
    Cookie retailOwner;
    Cookie otherOwner;
    UUID retailProduct;
    UUID otherProduct;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        staff = new StaffFixtures(mvc, jdbc, encoder);
        retail = staff.createCenter("center-a");
        other = staff.createCenter("center-b");
        retailOwner = member(retail, "owner-a@example.com");
        otherOwner = member(other, "owner-b@example.com");
        jdbc.update("INSERT INTO center_payment_accounts (center_id, kind, bank_code, bank_bin, account_number, account_name) VALUES (?, 'BANK_QR', 'VCB', '970436', '0123456789', 'TRUNG TAM A') ON CONFLICT DO NOTHING", other);
        jdbc.update("UPDATE centers SET shop_credit_exempt = true WHERE id = ?", retail);
        jdbc.update("UPDATE centers SET credit_balance = 50 WHERE id = ?", other);
        doReturn(true).when(paypal).configured();
        retailProduct = product("a", retailOwner, "Sân khấu Khối");
        otherProduct = product("b", otherOwner, "STEAM 1");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
    }

    @Test
    void aVnpayOrderCreatesTheGatewayOrderAndALinkAndTheSameRequestIdGivesTheSameOne() throws Exception {
        UUID request = UUID.randomUUID();
        JsonNode created = body(order("a", retailProduct, "VNPAY", request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.provider").value("VNPAY")).andExpect(jsonPath("$.currency").value("VND")).andExpect(jsonPath("$.amountMinor").value(59_900_000)));
        assertThat(created.get("paymentUrl").asText()).contains("vnp_Amount=59900000").contains("vnp_TmnCode=" + VnPayTestSupport.TMN);

        Map<String, Object> gateway = jdbc.queryForMap("SELECT kind, credits, amount_minor, currency, status, created_by FROM topup_orders");
        assertThat(gateway).containsEntry("kind", "COURSE").containsEntry("credits", 0).containsEntry("amount_minor", 59_900_000L)
                .containsEntry("currency", "VND").containsEntry("status", "PENDING").containsEntry("created_by", null);

        JsonNode again = body(order("a", retailProduct, "VNPAY", request).andExpect(status().isOk()));
        assertThat(again.get("id").asText()).isEqualTo(created.get("id").asText());
        assertThat(again.get("paymentUrl").asText()).contains("vnp_Amount=59900000");
        assertThat(count("topup_orders")).isEqualTo(1);
        // Cùng requestId nhưng đổi cổng là lỗi của người gọi.
        order("a", retailProduct, "BANK_QR", request).andExpect(status().isConflict());
    }

    @Test
    void anExpiredGatewayLinkIsReplacedOnReplayAndALatePaymentOnTheOldOneStillIssuesOneCode() throws Exception {
        UUID request = UUID.randomUUID();
        JsonNode created = body(order("a", retailProduct, "VNPAY", request).andExpect(status().isCreated()));
        UUID orderId = UUID.fromString(created.get("id").asText());
        UUID first = gatewayOrder(orderId);
        assertThat(created.get("paymentExpiresAt").asText()).isNotEmpty();
        jdbc.update("UPDATE topup_orders SET expires_at = now() - interval '1 minute'");

        // Gửi lại cùng requestId: đơn cổng cũ đóng, cấp đơn cổng mới, đơn mua vẫn là một.
        JsonNode again = body(order("a", retailProduct, "VNPAY", request).andExpect(status().isOk()));
        assertThat(again.get("id").asText()).isEqualTo(created.get("id").asText());
        assertThat(again.get("paymentUrl").asText()).contains("vnp_Amount=59900000");
        assertThat(count("course_orders")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, first)).isEqualTo("EXPIRED");
        UUID second = jdbc.queryForObject("SELECT id FROM topup_orders WHERE course_order_id = ? AND status = 'PENDING'", UUID.class, orderId);
        assertThat(second).isNotEqualTo(first);
        // Gửi lặp khi đơn cổng còn sống: không cấp thêm.
        order("a", retailProduct, "VNPAY", request).andExpect(status().isOk());
        assertThat(count("topup_orders")).isEqualTo(2);

        // Tiền về vào đơn cổng CŨ (IPN trễ): vẫn phát đúng một mã. Đơn mới trả sau đó không phát mã thứ hai.
        ipn(VnPayTestSupport.success(first, 599_000)).andExpect(jsonPath("$.RspCode").value("00"));
        ipn(VnPayTestSupport.success(second, 599_000)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
    }

    @Test
    void aPaypalOrderNeverGetsASecondGatewayOrderSoTheBuyerCannotPayTwice() throws Exception {
        doReturn(new PaypalGateway.Checkout(PAYPAL_ORDER, "https://paypal.example/approve/1")).when(paypal).create(org.mockito.ArgumentMatchers.any());
        UUID request = UUID.randomUUID();
        JsonNode created = body(order("a", retailProduct, "PAYPAL", request).andExpect(status().isCreated()));
        jdbc.update("UPDATE topup_orders SET expires_at = now() - interval '1 hour'");

        // Hết hạn 15 phút của ta mà đơn PayPal còn duyệt được: gửi lại trả đúng link cũ, không cấp đơn cổng mới.
        JsonNode again = body(order("a", retailProduct, "PAYPAL", request).andExpect(status().isOk()));
        assertThat(again.get("paymentUrl").asText()).isEqualTo("https://paypal.example/approve/1");
        assertThat(count("topup_orders")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders", String.class)).isEqualTo("PENDING");
        assertThat(created.get("id").asText()).isEqualTo(again.get("id").asText());
    }

    @Test
    void parallelReplaysOfAnExpiredVnpayLinkLeaveExactlyOnePendingGatewayOrder() throws Exception {
        UUID request = UUID.randomUUID();
        order("a", retailProduct, "VNPAY", request).andExpect(status().isCreated());
        jdbc.update("UPDATE topup_orders SET expires_at = now() - interval '1 minute'");

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        try {
            java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<Integer>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 6; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return order("a", retailProduct, "VNPAY", request).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (java.util.concurrent.Future<Integer> f : results) {
                assertThat(f.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM topup_orders WHERE status = 'PENDING'", Long.class)).isEqualTo(1);
        assertThat(count("course_orders")).isEqualTo(1);
    }

    @Test
    void theGatewaysOfMoovAreOnlyForTheRetailCenterOfMoov() throws Exception {
        order("b", otherProduct, "VNPAY", UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        order("b", otherProduct, "PAYPAL", UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        // Chuyển khoản thì mọi trung tâm dùng được.
        order("b", otherProduct, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated()).andExpect(jsonPath("$.paymentUrl").isEmpty());
        assertThat(count("topup_orders")).isZero();
    }

    @Test
    void aSuccessIpnIssuesOneCodeAndEmailsItWithoutTouchingCredit() throws Exception {
        UUID orderId = vnpayOrder();
        UUID gateway = gatewayOrder(orderId);

        ipn(VnPayTestSupport.success(gateway, 599_000)).andExpect(jsonPath("$.RspCode").value("00"));

        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders", String.class)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT to_email, template FROM email_outbox")).containsEntry("to_email", "phuhuynh@example.com").containsEntry("template", "activation-code");
        assertThat(count("credit_ledger")).isZero();
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, retail)).isZero();
        assertThat(jdbc.queryForObject("SELECT credit_per_code FROM code_batches", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT confirmed_by IS NULL FROM course_orders", Boolean.class)).isTrue();

        // IPN gửi lặp: 02, không thêm mã hay thư.
        ipn(VnPayTestSupport.success(gateway, 599_000)).andExpect(jsonPath("$.RspCode").value("02"));
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
        // Trang cảm ơn thấy mã.
        String token = tokenOf(orderId);
        mvc.perform(get("/api/public/shop/orders/" + orderId).header("X-Forwarded-Host", host("a")).header("X-Order-Token", token))
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.code").isNotEmpty());
    }

    @Test
    void aWrongAmountIpnDoesNotIssueACodeAndTheOwnerCannotMarkAGatewayOrderPaidByHand() throws Exception {
        UUID orderId = vnpayOrder();
        UUID gateway = gatewayOrder(orderId);

        ipn(VnPayTestSupport.success(gateway, 1_000)).andExpect(jsonPath("$.RspCode").value("04"));
        assertThat(count("activation_codes")).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PENDING");

        mvc.perform(post("/api/admin/shop/orders/" + orderId + "/mark-paid").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(retailOwner))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_PAID_BY_GATEWAY"));
        assertThat(count("activation_codes")).isZero();
    }

    @Test
    void moneyThatArrivesForACancelledOrderStillGetsACode() throws Exception {
        UUID orderId = vnpayOrder();
        UUID gateway = gatewayOrder(orderId);
        mvc.perform(post("/api/admin/shop/orders/" + orderId + "/cancel").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(retailOwner)).andExpect(status().isOk());

        ipn(VnPayTestSupport.success(gateway, 599_000)).andExpect(jsonPath("$.RspCode").value("00"));

        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void aFailureWhileIssuingTheCodeRollsBackTheSettlementSoTheGatewayCanRetry() throws Exception {
        UUID orderId = vnpayOrder();
        UUID gateway = gatewayOrder(orderId);
        jdbc.update("UPDATE centers SET code_issuing_blocked = true WHERE id = ?", retail);

        ipn(VnPayTestSupport.success(gateway, 599_000)).andExpect(jsonPath("$.RspCode").value("99"));
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders", String.class)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PENDING");
        assertThat(count("activation_codes")).isZero();

        jdbc.update("UPDATE centers SET code_issuing_blocked = false WHERE id = ?", retail);
        ipn(VnPayTestSupport.success(gateway, 599_000)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
    }

    @Test
    void aPaypalOrderUsesUsdCapturesOnReturnAndSendsTheBuyerBackToTheCenter() throws Exception {
        doReturn(new PaypalGateway.Checkout(PAYPAL_ORDER, "https://paypal.example/approve/1")).when(paypal).create(org.mockito.ArgumentMatchers.any());

        JsonNode created = body(order("a", retailProduct, "PAYPAL", UUID.randomUUID()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value("USD")).andExpect(jsonPath("$.amountMinor").value(2400)));
        assertThat(created.get("paymentUrl").asText()).isEqualTo("https://paypal.example/approve/1");
        UUID orderId = UUID.fromString(created.get("id").asText());
        UUID gateway = gatewayOrder(orderId);
        assertThat(jdbc.queryForObject("SELECT provider_ref FROM topup_orders", String.class)).isEqualTo(PAYPAL_ORDER);

        doReturn(new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, gateway.toString().replace("-", ""), "TXN1", 2400L, "COMPLETED")).when(paypal).capture(PAYPAL_ORDER);
        mvc.perform(get("/api/public/payments/paypal/return/" + gateway).param("token", PAYPAL_ORDER))
                .andExpect(status().isFound()).andExpect(header().string("Location", org.hamcrest.Matchers.containsString("center-a")))
                .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("/buy/orders/" + orderId)));

        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
        // Không có giá USD thì không bán qua PayPal.
        jdbc.update("UPDATE course_products SET price_usd_cents = NULL");
        order("a", retailProduct, "PAYPAL", UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private UUID vnpayOrder() throws Exception {
        return UUID.fromString(body(order("a", retailProduct, "VNPAY", UUID.randomUUID()).andExpect(status().isCreated())).get("id").asText());
    }

    private UUID gatewayOrder(UUID courseOrderId) {
        return jdbc.queryForObject("SELECT id FROM topup_orders WHERE course_order_id = ?", UUID.class, courseOrderId);
    }

    private String tokenOf(UUID orderId) throws Exception {
        // Gửi lặp cùng requestId ra lại đúng token.
        UUID request = jdbc.queryForObject("SELECT request_id FROM course_orders WHERE id = ?", UUID.class, orderId);
        return body(order("a", retailProduct, "VNPAY", request).andExpect(status().isOk())).get("accessToken").asText();
    }

    private ResultActions order(String suffix, UUID product, String provider, UUID requestId) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("productId", product);
        request.put("email", "phuhuynh@example.com");
        request.put("childName", "Minh An");
        request.put("locale", "vi");
        request.put("provider", provider);
        request.put("acceptTerms", true);
        request.put("requestId", requestId);
        request.put("country", "VN"); // khoá mới chỉ bán ở nước của trung tâm (V160)
        return mvc.perform(post("/api/public/shop/orders").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN)
                .header("X-Client-IP", "198.51.100." + (Math.abs(requestId.hashCode()) % 200 + 1))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private ResultActions ipn(Map<String, String> params) throws Exception {
        MockHttpServletRequestBuilder request = get(IPN).header("X-Client-IP", VNPAY_IP);
        params.forEach(request::param);
        return mvc.perform(request);
    }

    private UUID product(String suffix, Cookie owner, String courseTitle) throws Exception {
        String course = mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", courseTitle))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID courseId = UUID.fromString(json.readTree(course).get("id").asText());
        Map<String, Object> product = new HashMap<>();
        product.put("sku", "P-1");
        product.put("kind", "SINGLE");
        product.put("name", courseTitle);
        product.put("durationMonths", 6);
        product.put("priceVnd", 599_000);
        product.put("priceUsdCents", 2400);
        product.put("active", true);
        product.put("sortOrder", 0);
        product.put("courseIds", List.of(courseId));
        String created = mvc.perform(post("/api/admin/shop/products").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(product)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(created).get("id").asText());
    }

    private Cookie member(UUID centerId, String email) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, "OWNER", "ACTIVE");
        return staff.login(email);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
