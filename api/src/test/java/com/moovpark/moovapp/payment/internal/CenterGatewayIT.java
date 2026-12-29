package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cổng thanh toán RIÊNG của trung tâm cho cửa hàng khoá (Nhóm 11, K10, V109): khoá bí mật chỉ ghi, mã hoá, không bao giờ ra phản hồi hay nhật ký; trung tâm A không đụng
 * được cổng của B; IPN và webhook kiểm chữ ký bằng khoá của ĐÚNG trung tâm; thông báo lặp vẫn một mã; số tiền lệch không phát mã; đổi khoá khi còn đơn chờ bị chặn.
 * Cổng ngoài (PayPal, Stripe) được thay bằng bản giả: CHƯA từng chạy với sandbox thật.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CenterGatewayIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String VNPAY_IP = "203.0.113.10";

    // Khoá giả của test (không phải khoá thật nào).
    private static final String TMN_A = "CENTERA1";
    private static final String HASH_A = "center-a-vnpay-hash-secret-0001";
    private static final String TMN_B = "CENTERB1";
    private static final String HASH_B = "center-b-vnpay-hash-secret-0002";
    private static final String PAYPAL_ID_A = "AcenterAPaypalClientId0001";
    private static final String PAYPAL_SECRET_A = "center-a-paypal-client-secret-01";
    private static final String STRIPE_KEY_A = "rk_test_centerAstripeRestrictedKey01";
    private static final String WEBHOOK_A = "whsec_centerAwebhookSigningSecret01";
    private static final String WEBHOOK_B = "whsec_centerBwebhookSigningSecret02";
    private static final List<String> ALL_SECRETS = List.of(HASH_A, HASH_B, PAYPAL_SECRET_A, STRIPE_KEY_A, WEBHOOK_A, WEBHOOK_B);

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    PiiCipher cipher;
    @MockitoSpyBean
    StripeGateway stripe;
    @MockitoSpyBean
    CenterPaypalFactory paypalFactory;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID productA;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("DELETE FROM audit_log WHERE action LIKE 'payment.gateway%' OR action LIKE 'shop.payment' OR action = 'payment.amount_mismatch'");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email', 'shop.public_reads_per_minute',"
                + " 'payment.center_gateway_changes_per_hour', 'payment.center_webhooks_per_minute')");
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        jdbc.update("UPDATE centers SET credit_balance = 50 WHERE id IN (?, ?)", centerA, centerB);
        productA = product();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'payment.center_gateway_changes_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '300' WHERE key = 'payment.center_webhooks_per_minute'");
    }

    // ── Khoá bí mật ───────────────────────────────────────────────────────────

    @Test
    void secretsAreWriteOnlyEncryptedBoundToTheCenterAndNeverInAResponseOrTheAuditLog() throws Exception {
        // Chỉ OWNER của chính trung tâm đặt: giáo viên và chủ trung tâm khác bị từ chối.
        setVnpay("a", teacherA, TMN_A, HASH_A).andExpect(status().isForbidden());
        setVnpay("a", ownerB, TMN_A, HASH_A).andExpect(status().isForbidden());
        assertThat(count("center_payment_accounts")).isZero();

        String vnpay = read(setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("VNPAY")).andExpect(jsonPath("$.connected").value(true))
                .andExpect(jsonPath("$.publicId").value(TMN_A)).andExpect(jsonPath("$.secretSet").value(true)).andExpect(jsonPath("$.secretLast4").value("0001")));
        String paypal = read(setPaypal("a", ownerA, PAYPAL_ID_A, PAYPAL_SECRET_A).andExpect(status().isOk()).andExpect(jsonPath("$.secretLast4").value("t-01")));
        String stripeKey = read(setStripe("a", ownerA, STRIPE_KEY_A, null).andExpect(status().isOk()).andExpect(jsonPath("$.connected").value(false)).andExpect(jsonPath("$.webhookSecretSet").value(false)));
        String stripeHook = read(setStripe("a", ownerA, null, WEBHOOK_A).andExpect(status().isOk()).andExpect(jsonPath("$.connected").value(true)).andExpect(jsonPath("$.webhookSecretLast4").value("et01")));
        String listing = read(mvc.perform(get("/api/admin/payment-accounts").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.gateways.length()").value(3)).andExpect(jsonPath("$.gateways[0].kind").value("VNPAY"))
                .andExpect(jsonPath("$.gateways[0].callbackUrl").value(org.hamcrest.Matchers.endsWith("/api/public/payments/centers/" + centerA + "/vnpay/ipn")))
                .andExpect(jsonPath("$.gateways[2].callbackUrl").value(org.hamcrest.Matchers.endsWith("/api/public/payments/stripe/webhook/" + centerA))));
        for (String body : List.of(vnpay, paypal, stripeKey, stripeHook, listing)) {
            ALL_SECRETS.forEach(secret -> assertThat(body).doesNotContain(secret));
        }

        // Trong DB là bản mã (không có chữ rõ), và chỉ giải mã được với đúng trung tâm và loại cổng (AAD).
        byte[] stored = jdbc.queryForObject("SELECT secret_enc FROM center_payment_accounts WHERE kind = 'VNPAY'", byte[].class);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(HASH_A);
        assertThat(cipher.decrypt(GatewayAccountService.secretContext(centerA, "VNPAY"), stored)).isEqualTo(HASH_A);
        assertThatThrownBy(() -> cipher.decrypt(GatewayAccountService.secretContext(centerB, "VNPAY"), stored)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt(GatewayAccountService.secretContext(centerA, "PAYPAL"), stored)).isInstanceOf(IllegalStateException.class);

        // Nhật ký: có từng lần đặt, không có khoá bí mật nào.
        List<String> payloads = jdbc.queryForList("SELECT payload::text FROM audit_log WHERE action IN ('payment.gateway_set', 'payment.gateway_remove')", String.class);
        assertThat(payloads).hasSize(4).anySatisfy(p -> assertThat(p).contains("VNPAY").contains(TMN_A));
        payloads.forEach(p -> ALL_SECRETS.forEach(secret -> assertThat(p).doesNotContain(secret)));

        // Trung tâm B không thấy gì của A.
        mvc.perform(get("/api/admin/payment-accounts").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(jsonPath("$.gateways[?(@.connected == true)]").isEmpty());
        // B gỡ ở host của A: bị chặn; ở host của B: không đụng tới A.
        mvc.perform(delete("/api/admin/payment-accounts/gateways/vnpay").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerB)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/payment-accounts/gateways/vnpay").header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB)).andExpect(status().isNoContent());
        assertThat(count("center_payment_accounts")).isEqualTo(3);
        mvc.perform(delete("/api/admin/payment-accounts/gateways/khong-co").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isNotFound());
    }

    @Test
    void stripeOnlyTakesRestrictedKeysAndTheRejectionDoesNotEchoTheKey() throws Exception {
        String fullKey = "sk_live_" + "A".repeat(30);
        String body = read(setStripe("a", ownerA, fullKey, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STRIPE_SECRET_KEY_REJECTED")));
        assertThat(body).doesNotContain(fullKey);
        setStripe("a", ownerA, "pk_test_" + "A".repeat(30), null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STRIPE_KEY_INVALID"));
        setStripe("a", ownerA, "rk_test_short", null).andExpect(status().isBadRequest());
        setStripe("a", ownerA, null, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STRIPE_NOTHING_TO_SET"));
        // Signing secret trước restricted key: chưa có hàng nào để gắn vào.
        setStripe("a", ownerA, null, WEBHOOK_A).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STRIPE_KEY_REQUIRED"));
        setStripe("a", ownerA, STRIPE_KEY_A, "whsec_x").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STRIPE_WEBHOOK_SECRET_INVALID"));
        assertThat(count("center_payment_accounts")).isZero();
        setVnpay("a", ownerA, "x", HASH_A).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TMN_CODE_INVALID"));
        setVnpay("a", ownerA, TMN_A, "co khoang trang").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("HASH_SECRET_INVALID"));
        setPaypal("a", ownerA, "ngan", PAYPAL_SECRET_A).andExpect(status().isBadRequest());
        assertThat(count("center_payment_accounts")).isZero();
    }

    @Test
    void gatewayChangesAreRateLimited() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'payment.center_gateway_changes_per_hour'");
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        setVnpay("a", ownerA, TMN_A, HASH_B).andExpect(status().isOk());
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isTooManyRequests());
    }

    // ── Cách thanh toán của đơn mua ──────────────────────────────────────────

    @Test
    void theShopOffersOnlyTheGatewaysTheCenterConnectedAndRefusesTheRest() throws Exception {
        methods("a").andExpect(jsonPath("$.length()").value(0));
        order(productA, "VNPAY").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        order(productA, "PAYPAL").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        order(productA, "STRIPE").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));

        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        setStripe("a", ownerA, STRIPE_KEY_A, null).andExpect(status().isOk());
        // Stripe mới có restricted key, chưa có signing secret: chưa nhận được tiền nên chưa hiện.
        methods("a").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0]").value("VNPAY"));
        order(productA, "STRIPE").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        setStripe("a", ownerA, null, WEBHOOK_A).andExpect(status().isOk());
        setPaypal("a", ownerA, PAYPAL_ID_A, PAYPAL_SECRET_A).andExpect(status().isOk());
        methods("a").andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[0]").value("VNPAY")).andExpect(jsonPath("$[1]").value("PAYPAL")).andExpect(jsonPath("$[2]").value("STRIPE"));
        // Cổng riêng của A không mở cửa hàng của B.
        methods("b").andExpect(jsonPath("$.length()").value(0));
        orderAt("b", productA, "VNPAY", UUID.randomUUID()).andExpect(status().is4xxClientError());

        // Sản phẩm chưa có giá USD thì PayPal và Stripe không dùng được cho nó, VNPAY vẫn dùng.
        jdbc.update("UPDATE course_products SET price_usd_cents = NULL WHERE id = ?", productA);
        order(productA, "PAYPAL").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        order(productA, "STRIPE").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        order(productA, "VNPAY").andExpect(status().isCreated());
        // Gỡ cổng thì hết nhận đơn mới.
        jdbc.update("UPDATE center_gateway_payments SET status = 'EXPIRED'");
        mvc.perform(delete("/api/admin/payment-accounts/gateways/vnpay").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isNoContent());
        order(productA, "VNPAY").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
    }

    @Test
    void theRetailCenterOfMoovKeepsUsingTheGatewaysOfMoov() throws Exception {
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        setStripe("a", ownerA, STRIPE_KEY_A, WEBHOOK_A).andExpect(status().isOk());
        jdbc.update("UPDATE centers SET shop_credit_exempt = true WHERE id = ?", centerA);
        // Cổng của Moov: đơn đi vào topup_orders với TmnCode của Moov, không vào bảng cổng riêng; Stripe không có ở trung tâm bán lẻ của Moov.
        JsonNode created = body(order(productA, "VNPAY").andExpect(status().isCreated()));
        assertThat(created.get("paymentUrl").asText()).contains("vnp_TmnCode=" + VnPayTestSupport.TMN).doesNotContain(TMN_A);
        assertThat(count("topup_orders")).isEqualTo(1);
        assertThat(count("center_gateway_payments")).isZero();
        assertThat(jdbc.queryForObject("SELECT gateway_owner FROM course_orders", String.class)).isEqualTo("MOOV");
        order(productA, "STRIPE").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        methods("a").andExpect(jsonPath("$[?(@ == 'STRIPE')]").isEmpty());
    }

    // ── VNPAY riêng ───────────────────────────────────────────────────────────

    @Test
    void anOwnVnpayOrderIsSignedWithTheCentersSecretAndReturnsToTheCentersHost() throws Exception {
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        UUID request = UUID.randomUUID();
        JsonNode created = body(orderAt("a", productA, "VNPAY", request).andExpect(status().isCreated()).andExpect(jsonPath("$.currency").value("VND")).andExpect(jsonPath("$.amountMinor").value(59_900_000)));
        String url = created.get("paymentUrl").asText();
        assertThat(url).contains("vnp_TmnCode=" + TMN_A).contains("vnp_Amount=59900000").doesNotContain(VnPayTestSupport.TMN).doesNotContain(HASH_A);
        // Khách về đúng host của trung tâm, trang đơn.
        assertThat(java.net.URLDecoder.decode(url, StandardCharsets.UTF_8)).contains("vnp_ReturnUrl=http").contains("center-a.app").contains("/buy/orders/" + created.get("id").asText());
        // Chữ ký của link do chính HashSecret của trung tâm ký.
        Map<String, String> query = new HashMap<>();
        for (String pair : url.substring(url.indexOf('?') + 1).split("&")) {
            String[] kv = pair.split("=", 2);
            query.put(kv[0], java.net.URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        assertThat(VnPayLibrary.validate(query, HASH_A)).isTrue();
        assertThat(VnPayLibrary.validate(query, VnPayTestSupport.SECRET)).isFalse();
        assertThat(jdbc.queryForObject("SELECT gateway_owner FROM course_orders", String.class)).isEqualTo("CENTER");
        assertThat(count("topup_orders")).isZero();

        // Gửi lặp cùng requestId: cùng đơn, không có đơn cổng thứ hai.
        JsonNode again = body(orderAt("a", productA, "VNPAY", request).andExpect(status().isOk()));
        assertThat(again.get("id").asText()).isEqualTo(created.get("id").asText());
        assertThat(again.get("paymentUrl").asText()).contains("vnp_TmnCode=" + TMN_A);
        assertThat(count("center_gateway_payments")).isEqualTo(1);
    }

    @Test
    void aValidIpnIssuesOneCodeAndAReplayStillGivesOneCode() throws Exception {
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        UUID orderId = UUID.fromString(body(order(productA, "VNPAY").andExpect(status().isCreated())).get("id").asText());
        UUID payment = paymentOf(orderId);

        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT status FROM center_gateway_payments", String.class)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
        // Không trừ credit của Moov-retail; trung tâm thường trả 1 credit cho mã như mọi mã.
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(49);

        // IPN gửi lại: 02, vẫn một mã, một email, một lần trừ credit.
        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("02"));
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(49);
        assertThat(StaffNoticeRows.recipients(jdbc, "ORDER_PAID")).as("IPN lặp không báo hai lần; giáo viên không nhận").containsExactly("owner-a@example.com");
    }

    @Test
    void anIpnWithTheWrongKeyTheWrongCenterOrAnUnknownOrderIsRejectedWithTheSameAnswer() throws Exception {
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        setVnpay("b", ownerB, TMN_B, HASH_B).andExpect(status().isOk());
        UUID orderId = UUID.fromString(body(order(productA, "VNPAY").andExpect(status().isCreated())).get("id").asText());
        UUID payment = paymentOf(orderId);

        // Ký bằng khoá của Moov, bằng khoá của trung tâm B, hay chữ ký rác: đều 97 và không có gì thay đổi.
        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_A, VnPayTestSupport.SECRET, "00", "00")).andExpect(jsonPath("$.RspCode").value("97"));
        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_B, HASH_B, "00", "00")).andExpect(jsonPath("$.RspCode").value("97"));
        Map<String, String> junk = signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00");
        junk.put("vnp_SecureHash", "0".repeat(128));
        ipn(centerA, junk).andExpect(jsonPath("$.RspCode").value("97"));
        Map<String, String> noHash = signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00");
        noHash.remove("vnp_SecureHash");
        ipn(centerA, noHash).andExpect(jsonPath("$.RspCode").value("97"));
        // Chữ ký đúng nhưng TmnCode của merchant khác.
        ipn(centerA, signedIpn(payment, 59_900_000L, "OTHERTMN", HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("97"));
        // Đơn của A đưa vào đường dẫn của B, ký bằng khoá của B (hay của A): đơn không thuộc B nên 97, và KHÔNG thử khoá của A.
        ipn(centerB, signedIpn(payment, 59_900_000L, TMN_B, HASH_B, "00", "00")).andExpect(jsonPath("$.RspCode").value("97"));
        ipn(centerB, signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("97"));
        // Đơn không có hay mã không phải uuid: cùng 97 (chữ ký đúng cũng không nói "không có đơn").
        ipn(centerA, signedIpn(UUID.randomUUID(), 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("97"));
        Map<String, String> notUuid = signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00");
        notUuid.put("vnp_TxnRef", "khong-phai-uuid");
        ipn(centerA, notUuid).andExpect(jsonPath("$.RspCode").value("97"));
        // Trung tâm không tồn tại hay chưa kết nối cổng.
        ipn(UUID.randomUUID(), signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("97"));

        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PENDING");
        assertThat(count("activation_codes")).isZero();
        // IP không phải của VNPAY: 403 dù chữ ký đúng.
        MockHttpServletRequestBuilder request = get("/api/public/payments/centers/" + centerA + "/vnpay/ipn").header("X-Client-IP", "198.51.100.77");
        signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00").forEach(request::param);
        mvc.perform(request).andExpect(status().isForbidden());
        assertThat(count("activation_codes")).isZero();
    }

    @Test
    void anIpnWithAWrongAmountIssuesNoCodeButTheRightAmountLaterStillDoes() throws Exception {
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        UUID orderId = UUID.fromString(body(order(productA, "VNPAY").andExpect(status().isCreated())).get("id").asText());
        UUID payment = paymentOf(orderId);

        ipn(centerA, signedIpn(payment, 100_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("04"));
        ipn(centerA, signedIpn(payment, 100_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("04"));
        assertThat(count("activation_codes")).isZero();
        assertThat(jdbc.queryForMap("SELECT status, failure_code FROM center_gateway_payments")).containsEntry("status", "FAILED").containsEntry("failure_code", "AMOUNT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'payment.amount_mismatch'", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PENDING");
        // Lệch tiền ở cổng riêng: báo chủ trung tâm một lần, không báo Moov.
        assertThat(StaffNoticeRows.of(jdbc, "PAYMENT_MISMATCH")).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "owner-a@example.com").containsEntry("area", "CENTER").containsEntry("center_id", centerA).containsEntry("owner_only", true);
            assertThat(row.get("params").toString()).contains("\"paymentId\"", "\"courseOrderId\"", "\"provider\"", "\"expectedMinor\"", "\"gatewayMinor\"");
        });

        // Khách huỷ trên VNPAY: ghi nhận, không phát mã. Trả đúng số tiền về sau thì phát.
        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "24", "02")).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(count("activation_codes")).isZero();
        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void anIpnThatCannotIssueTheCodeRollsBackAndTheGatewayRetriesSuccessfully() throws Exception {
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        UUID orderId = UUID.fromString(body(order(productA, "VNPAY").andExpect(status().isCreated())).get("id").asText());
        UUID payment = paymentOf(orderId);
        jdbc.update("UPDATE centers SET code_issuing_blocked = true WHERE id = ?", centerA);

        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("99"));
        assertThat(jdbc.queryForObject("SELECT status FROM center_gateway_payments", String.class)).isEqualTo("PENDING");
        assertThat(count("activation_codes")).isZero();
        assertThat(StaffNoticeRows.of(jdbc, "ORDER_PAID")).as("rollback thì không còn thông báo").isEmpty();
        jdbc.update("UPDATE centers SET code_issuing_blocked = false WHERE id = ?", centerA);
        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(StaffNoticeRows.of(jdbc, "ORDER_PAID")).hasSize(1);
    }

    // ── PayPal riêng ──────────────────────────────────────────────────────────

    @Test
    void theSecondOwnPaypalOrderOfAOneUseCodeIsNeitherCapturedNorPaidUnlessPaypalAlreadyTookTheMoney() throws Exception {
        setPaypal("a", ownerA, PAYPAL_ID_A, PAYPAL_SECRET_A).andExpect(status().isOk());
        PaypalGateway fake = mock(PaypalGateway.class);
        doReturn(fake).when(paypalFactory).create(any(), any());
        when(fake.create(any())).thenReturn(new PaypalGateway.Checkout("PP-1", "https://paypal.example/approve/1"),
                new PaypalGateway.Checkout("PP-2", "https://paypal.example/approve/2"), new PaypalGateway.Checkout("PP-3", "https://paypal.example/approve/3"));
        mvc.perform(post("/api/admin/shop/promo-codes").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("code", "ONE-PP", "discountType", "PERCENT", "percent", 50, "maxUses", 1)))).andExpect(status().isCreated());
        long payable = 1200;

        // Ba đơn lần lượt: mỗi đơn trước hết giữ chỗ rồi đơn sau mới đặt được.
        UUID[] orders = new UUID[3];
        String[] tokens = new String[3];
        for (int i = 0; i < 3; i++) {
            jdbc.update("UPDATE promo_redemptions SET held_until = now() - interval '1 second'");
            JsonNode created = body(discountedPaypalOrder("ONE-PP", "p" + i + "@example.com").andExpect(status().isCreated())
                    .andExpect(jsonPath("$.amountMinor").value(payable)));
            orders[i] = UUID.fromString(created.get("id").asText());
            tokens[i] = created.get("accessToken").asText();
        }

        // Đơn thứ ba đang giữ lượt: đơn thứ nhất không được capture.
        UUID first = paymentOf(orders[0]);
        when(fake.query("PP-1")).thenReturn(new PaymentGateway.Result(PaymentGateway.Kind.INCONCLUSIVE, CenterGatewayPayments.ref(first), null, null, "APPROVED"));
        mvc.perform(get("/api/public/payments/centers/" + centerA + "/paypal/return/" + first).param("token", "PP-1")).andExpect(status().isFound());
        verify(fake, never()).capture("PP-1");
        assertThat(jdbc.queryForMap("SELECT status, failure_code FROM center_gateway_payments WHERE id = ?", first))
                .containsEntry("status", "EXPIRED").containsEntry("failure_code", "PROMO");
        assertThat(count("activation_codes")).isZero();
        mvc.perform(get("/api/public/shop/orders/" + orders[0]).header("X-Forwarded-Host", host("a")).header("X-Order-Token", tokens[0]))
                .andExpect(status().isOk()).andExpect(jsonPath("$.promoRefused").value(true));

        // Đơn thứ hai cũng đã hết giữ, nhưng PayPal báo tiền đã thu: vẫn chốt.
        UUID second = paymentOf(orders[1]);
        when(fake.query("PP-2")).thenReturn(new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, CenterGatewayPayments.ref(second), "CAP-2", payable, "COMPLETED"));
        mvc.perform(get("/api/public/payments/centers/" + centerA + "/paypal/return/" + second).param("token", "PP-2")).andExpect(status().isFound());
        verify(fake, never()).capture("PP-2");
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders WHERE id = ?", String.class, orders[1])).isEqualTo("PAID");
    }

    @Test
    void anOwnPaypalCardDeclineKeepsTheHoldAndAFailedOrderIsNeverCapturedAgain() throws Exception {
        setPaypal("a", ownerA, PAYPAL_ID_A, PAYPAL_SECRET_A).andExpect(status().isOk());
        PaypalGateway fake = mock(PaypalGateway.class);
        doReturn(fake).when(paypalFactory).create(any(), any());
        when(fake.create(any())).thenReturn(new PaypalGateway.Checkout("PP-7", "https://paypal.example/approve/7"), new PaypalGateway.Checkout("PP-8", "https://paypal.example/approve/8"));
        mvc.perform(post("/api/admin/shop/promo-codes").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("code", "DEC-PP", "discountType", "PERCENT", "percent", 50, "maxUses", 1)))).andExpect(status().isCreated());
        JsonNode created = body(discountedPaypalOrder("DEC-PP", "dec@example.com").andExpect(status().isCreated()));
        UUID order = UUID.fromString(created.get("id").asText());
        UUID payment = paymentOf(order);
        String returnUrl = "/api/public/payments/centers/" + centerA + "/paypal/return/" + payment;
        String ref = CenterGatewayPayments.ref(payment);

        when(fake.query("PP-7")).thenReturn(new PaymentGateway.Result(PaymentGateway.Kind.INCONCLUSIVE, ref, null, null, "APPROVED"));
        when(fake.capture("PP-7")).thenReturn(new PaymentGateway.Result(PaymentGateway.Kind.DECLINED, null, null, null, "INSTRUMENT_DECLINED"));
        jdbc.update("UPDATE promo_redemptions SET held_until = now() - interval '1 second' WHERE order_id = ?", order);
        String lapsed = jdbc.queryForObject("SELECT held_until::text FROM promo_redemptions WHERE order_id = ?", String.class, order);
        mvc.perform(get(returnUrl).param("token", "PP-7")).andExpect(status().isFound());
        assertThat(jdbc.queryForObject("SELECT held_until::text FROM promo_redemptions WHERE order_id = ?", String.class, order)).isEqualTo(lapsed);
        assertThat(jdbc.queryForObject("SELECT status FROM center_gateway_payments WHERE id = ?", String.class, payment)).isEqualTo("PENDING");

        PaymentGateway.Result failed = new PaymentGateway.Result(PaymentGateway.Kind.FAILED, ref, null, null, "DECLINED");
        when(fake.capture("PP-7")).thenReturn(failed);
        mvc.perform(get(returnUrl).param("token", "PP-7")).andExpect(status().isFound());
        assertThat(jdbc.queryForObject("SELECT status FROM center_gateway_payments WHERE id = ?", String.class, payment)).isEqualTo("FAILED");

        // Người khác lấy lượt cuối, khách bấm Back về return URL: chỉ hỏi PayPal, đơn hỏng không bị đổi thành "hết lượt".
        jdbc.update("UPDATE promo_redemptions SET held_until = now() - interval '1 second'");
        discountedPaypalOrder("DEC-PP", "other@example.com").andExpect(status().isCreated());
        when(fake.query("PP-7")).thenReturn(failed);
        mvc.perform(get(returnUrl).param("token", "PP-7")).andExpect(status().isFound());
        verify(fake, times(2)).capture("PP-7");
        assertThat(jdbc.queryForMap("SELECT status, failure_code FROM center_gateway_payments WHERE id = ?", payment))
                .containsEntry("status", "FAILED").containsEntry("failure_code", "DECLINED");
        mvc.perform(get("/api/public/shop/orders/" + order).header("X-Forwarded-Host", host("a")).header("X-Order-Token", created.get("accessToken").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.promoRefused").value(false));
    }

    private ResultActions discountedPaypalOrder(String code, String email) throws Exception {
        Map<String, Object> request = new HashMap<>(Map.of("productId", productA, "email", email, "childName", "Minh An", "locale", "vi", "provider", "PAYPAL",
                "acceptTerms", true, "requestId", UUID.randomUUID(), "country", "VN", "promoCode", code));
        return mvc.perform(post("/api/public/shop/orders").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).header("X-Client-IP", "198.51.100.9")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    @Test
    void anOwnPaypalOrderIsCapturedOnTheServerWithTheCentersKeysAndReturnsToTheCentersHost() throws Exception {
        setPaypal("a", ownerA, PAYPAL_ID_A, PAYPAL_SECRET_A).andExpect(status().isOk());
        PaypalGateway fake = mock(PaypalGateway.class);
        doReturn(fake).when(paypalFactory).create(any(), any());
        when(fake.create(any())).thenReturn(new PaypalGateway.Checkout("PP-ORDER-1", "https://paypal.example/approve/1"));

        UUID request = UUID.randomUUID();
        JsonNode created = body(orderAt("a", productA, "PAYPAL", request).andExpect(status().isCreated()).andExpect(jsonPath("$.currency").value("USD")).andExpect(jsonPath("$.amountMinor").value(2400))
                .andExpect(jsonPath("$.paymentUrl").value("https://paypal.example/approve/1")));
        // Gọi PayPal bằng khoá của trung tâm A, không phải khoá của Moov.
        verify(paypalFactory).create(eq(PAYPAL_ID_A), eq(PAYPAL_SECRET_A));
        UUID orderId = UUID.fromString(created.get("id").asText());
        UUID payment = paymentOf(orderId);
        assertThat(jdbc.queryForObject("SELECT provider_ref FROM center_gateway_payments", String.class)).isEqualTo("PP-ORDER-1");
        // PayPal không bao giờ có đơn cổng thứ hai, kể cả khi quá hạn của ta.
        jdbc.update("UPDATE center_gateway_payments SET expires_at = now() - interval '2 hours'");
        orderAt("a", productA, "PAYPAL", request).andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").value("https://paypal.example/approve/1"));
        assertThat(count("center_gateway_payments")).isEqualTo(1);

        String ref = CenterGatewayPayments.ref(payment);
        when(fake.capture("PP-ORDER-1")).thenReturn(new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, ref, "CAP-1", 2400L, "COMPLETED"));
        String returnUrl = "/api/public/payments/centers/" + centerA + "/paypal/return/" + payment;

        // Đưa đơn vào đường dẫn của trung tâm khác: 404, không capture.
        mvc.perform(get("/api/public/payments/centers/" + centerB + "/paypal/return/" + payment).param("token", "PP-ORDER-1")).andExpect(status().isNotFound());
        // Mã đơn PayPal khác mã đã lưu cho đơn này: không capture, nhưng khách vẫn về trang đơn.
        mvc.perform(get(returnUrl).param("token", "PP-OTHER-9")).andExpect(status().isFound());
        assertThat(count("activation_codes")).isZero();

        mvc.perform(get(returnUrl).param("token", "PP-ORDER-1")).andExpect(status().isFound())
                .andExpect(header().string("Location", org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.containsString("center-a.app"), org.hamcrest.Matchers.endsWith("/buy/orders/" + orderId))));
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
        // Quay về lần nữa (làm mới trang): vẫn một mã.
        mvc.perform(get(returnUrl).param("token", "PP-ORDER-1")).andExpect(status().isFound());
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
    }

    @Test
    void aPaypalCaptureForAnotherOrAMismatchedAmountDoesNotIssueACode() throws Exception {
        setPaypal("a", ownerA, PAYPAL_ID_A, PAYPAL_SECRET_A).andExpect(status().isOk());
        PaypalGateway fake = mock(PaypalGateway.class);
        doReturn(fake).when(paypalFactory).create(any(), any());
        when(fake.create(any())).thenReturn(new PaypalGateway.Checkout("PP-ORDER-2", "https://paypal.example/approve/2"));
        UUID orderId = UUID.fromString(body(order(productA, "PAYPAL").andExpect(status().isCreated())).get("id").asText());
        UUID payment = paymentOf(orderId);
        String returnUrl = "/api/public/payments/centers/" + centerA + "/paypal/return/" + payment;

        // PayPal báo capture của một đơn mang mã khác (custom_id không phải mã của đơn này).
        when(fake.capture("PP-ORDER-2")).thenReturn(new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, CenterGatewayPayments.ref(UUID.randomUUID()), "CAP-X", 2400L, "COMPLETED"));
        mvc.perform(get(returnUrl).param("token", "PP-ORDER-2")).andExpect(status().isFound());
        assertThat(count("activation_codes")).isZero();
        // Số tiền lệch.
        when(fake.capture("PP-ORDER-2")).thenReturn(new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, CenterGatewayPayments.ref(payment), "CAP-Y", 100L, "COMPLETED"));
        mvc.perform(get(returnUrl).param("token", "PP-ORDER-2")).andExpect(status().isFound());
        assertThat(count("activation_codes")).isZero();
        assertThat(jdbc.queryForMap("SELECT status, failure_code FROM center_gateway_payments")).containsEntry("status", "FAILED").containsEntry("failure_code", "AMOUNT");
        // Khách bấm Cancel: về trang đơn, không capture thêm.
        mvc.perform(get("/api/public/payments/centers/" + centerA + "/paypal/cancel/" + payment)).andExpect(status().isFound());
    }

    @Test
    void aPaypalOrderAlreadyCapturedWhoseSettlementFailedIsRecoveredByAskingPaypalOnTheNextReturn() throws Exception {
        setPaypal("a", ownerA, PAYPAL_ID_A, PAYPAL_SECRET_A).andExpect(status().isOk());
        PaypalGateway fake = mock(PaypalGateway.class);
        doReturn(fake).when(paypalFactory).create(any(), any());
        when(fake.create(any())).thenReturn(new PaypalGateway.Checkout("PP-ORDER-3", "https://paypal.example/approve/3"));
        UUID payment = paymentOf(UUID.fromString(body(order(productA, "PAYPAL").andExpect(status().isCreated())).get("id").asText()));
        String returnUrl = "/api/public/payments/centers/" + centerA + "/paypal/return/" + payment;

        // Lần quay về đầu: tiền đã capture nhưng cửa hàng không phát được mã (trung tâm bị khoá tạo mã): rollback, đơn cổng còn PENDING.
        PaymentGateway.Result done = new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, CenterGatewayPayments.ref(payment), "CAP-3", 2400L, "COMPLETED");
        when(fake.capture("PP-ORDER-3")).thenReturn(done);
        jdbc.update("UPDATE centers SET code_issuing_blocked = true WHERE id = ?", centerA);
        mvc.perform(get(returnUrl).param("token", "PP-ORDER-3")).andExpect(status().isFound());
        assertThat(jdbc.queryForObject("SELECT status FROM center_gateway_payments", String.class)).isEqualTo("PENDING");
        assertThat(count("activation_codes")).isZero();

        // Lần sau PayPal báo "đã capture" (capture không trả kết quả rõ): hỏi lại trạng thái đơn PayPal, rồi chốt.
        jdbc.update("UPDATE centers SET code_issuing_blocked = false WHERE id = ?", centerA);
        when(fake.capture("PP-ORDER-3")).thenReturn(PaymentGateway.Result.of(PaymentGateway.Kind.INCONCLUSIVE));
        when(fake.query("PP-ORDER-3")).thenReturn(done);
        mvc.perform(get(returnUrl).param("token", "PP-ORDER-3")).andExpect(status().isFound());
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    // ── Stripe riêng ──────────────────────────────────────────────────────────

    @Test
    void anOwnStripeOrderCreatesACheckoutSessionWithTheCentersRestrictedKey() throws Exception {
        connectStripe();
        UUID request = UUID.randomUUID();
        JsonNode created = body(orderAt("a", productA, "STRIPE", request).andExpect(status().isCreated()).andExpect(jsonPath("$.currency").value("USD")).andExpect(jsonPath("$.amountMinor").value(2400))
                .andExpect(jsonPath("$.paymentUrl").value("https://checkout.stripe.test/pay/cs_test_1")));
        UUID payment = paymentOf(UUID.fromString(created.get("id").asText()));
        String ref = CenterGatewayPayments.ref(payment);
        org.mockito.ArgumentCaptor<java.time.Instant> expires = org.mockito.ArgumentCaptor.forClass(java.time.Instant.class);
        verify(stripe).createCheckoutSession(eq(STRIPE_KEY_A), eq(ref), eq(2400L), any(), org.mockito.ArgumentMatchers.contains("center-a.app"),
                org.mockito.ArgumentMatchers.endsWith("/buy/orders/" + created.get("id").asText()), expires.capture());
        // Stripe đòi session sống ít nhất 30 phút kể từ lúc tạo.
        assertThat(expires.getValue()).isAfter(Instant.now().plusSeconds(30 * 60));
        assertThat(jdbc.queryForObject("SELECT provider_ref FROM center_gateway_payments", String.class)).isEqualTo("cs_test_1");
        // Gửi lặp: cùng link, không tạo session thứ hai.
        orderAt("a", productA, "STRIPE", request).andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").value("https://checkout.stripe.test/pay/cs_test_1"));
        org.mockito.Mockito.verify(stripe, org.mockito.Mockito.times(1)).createCheckoutSession(any(), any(), org.mockito.ArgumentMatchers.anyLong(), any(), any(), any(), any());
        assertThat(count("center_gateway_payments")).isEqualTo(1);
    }

    @Test
    void aSignedStripeWebhookIssuesOneCodeAndAReplayStillGivesOne() throws Exception {
        UUID payment = stripeOrder();
        byte[] event = stripeEvent("checkout.session.completed", "cs_test_1", payment, "paid", 2400, "usd");
        webhook(centerA, event, stripeHeader(event, WEBHOOK_A, now())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT status FROM center_gateway_payments", String.class)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);

        // Stripe gửi lại cùng sự kiện, rồi sự kiện "async succeeded" của cùng session: vẫn một mã, một email.
        webhook(centerA, event, stripeHeader(event, WEBHOOK_A, now())).andExpect(status().isOk());
        byte[] asyncEvent = stripeEvent("checkout.session.async_payment_succeeded", "cs_test_1", payment, "paid", 2400, "usd");
        webhook(centerA, asyncEvent, stripeHeader(asyncEvent, WEBHOOK_A, now())).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(49);
    }

    @Test
    void aStripeWebhookWithABadSignatureTheWrongCenterOrAStaleTimestampIsRejectedAndChangesNothing() throws Exception {
        UUID payment = stripeOrder();
        setStripe("b", ownerB, "rk_test_centerBstripeRestrictedKey02", WEBHOOK_B).andExpect(status().isOk());
        byte[] event = stripeEvent("checkout.session.completed", "cs_test_1", payment, "paid", 2400, "usd");

        // Ký bằng secret của trung tâm khác, bằng chuỗi lạ, thiếu header.
        webhook(centerA, event, stripeHeader(event, WEBHOOK_B, now())).andExpect(status().isBadRequest());
        webhook(centerA, event, stripeHeader(event, "whsec_unknownSecretNotAnyones", now())).andExpect(status().isBadRequest());
        webhook(centerA, event, "t=" + now() + ",v1=" + "0".repeat(64)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/public/payments/stripe/webhook/" + centerA).contentType(MediaType.APPLICATION_JSON).content(event)).andExpect(status().isBadRequest());
        // Thân bị sửa sau khi ký.
        byte[] tampered = stripeEvent("checkout.session.completed", "cs_test_1", payment, "paid", 1, "usd");
        webhook(centerA, tampered, stripeHeader(event, WEBHOOK_A, now())).andExpect(status().isBadRequest());
        // Đơn của A gửi vào đường dẫn của B (ký bằng secret của B hay của A): sai chữ ký hoặc không phải đơn của B; không nói gì, không chốt.
        webhook(centerB, event, stripeHeader(event, WEBHOOK_A, now())).andExpect(status().isBadRequest());
        webhook(centerB, event, stripeHeader(event, WEBHOOK_B, now())).andExpect(status().isOk());
        // Trung tâm không có cổng Stripe hay không tồn tại: cùng 400.
        webhook(UUID.randomUUID(), event, stripeHeader(event, WEBHOOK_A, now())).andExpect(status().isBadRequest());
        // Dấu thời gian: cũ quá dung sai và ở tương lai đều bị từ chối dù ký đúng; trong dung sai thì nhận.
        webhook(centerA, event, stripeHeader(event, WEBHOOK_A, now() - 301)).andExpect(status().isBadRequest());
        webhook(centerA, event, stripeHeader(event, WEBHOOK_A, now() + 301)).andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PENDING");
        assertThat(count("activation_codes")).isZero();
        webhook(centerA, event, stripeHeader(event, WEBHOOK_A, now() - 299)).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void aSignedStripeEventThatDoesNotMatchTheOrderIsIgnoredOrMarkedFailedNeverPaid() throws Exception {
        UUID payment = stripeOrder();
        // Số tiền lệch hay sai tiền tệ: không phát mã, đơn cổng thành FAILED/AMOUNT.
        byte[] wrongAmount = stripeEvent("checkout.session.completed", "cs_test_1", payment, "paid", 100, "usd");
        webhook(centerA, wrongAmount, stripeHeader(wrongAmount, WEBHOOK_A, now())).andExpect(status().isOk());
        assertThat(count("activation_codes")).isZero();
        assertThat(jdbc.queryForMap("SELECT status, failure_code FROM center_gateway_payments")).containsEntry("status", "FAILED").containsEntry("failure_code", "AMOUNT");
        byte[] wrongCurrency = stripeEvent("checkout.session.completed", "cs_test_1", payment, "paid", 2400, "vnd");
        webhook(centerA, wrongCurrency, stripeHeader(wrongCurrency, WEBHOOK_A, now())).andExpect(status().isOk());
        assertThat(count("activation_codes")).isZero();

        // Session khác với session đã tạo cho đơn: bỏ qua.
        byte[] otherSession = stripeEvent("checkout.session.completed", "cs_test_OTHER", payment, "paid", 2400, "usd");
        webhook(centerA, otherSession, stripeHeader(otherSession, WEBHOOK_A, now())).andExpect(status().isOk());
        // Chưa trả (phương thức trả chậm), sự kiện không liên quan, mã đơn lạ: nhận nhưng không phát mã.
        byte[] unpaid = stripeEvent("checkout.session.completed", "cs_test_1", payment, "unpaid", 2400, "usd");
        webhook(centerA, unpaid, stripeHeader(unpaid, WEBHOOK_A, now())).andExpect(status().isOk());
        byte[] other = stripeEvent("charge.succeeded", "cs_test_1", payment, "paid", 2400, "usd");
        webhook(centerA, other, stripeHeader(other, WEBHOOK_A, now())).andExpect(status().isOk());
        byte[] unknown = stripeEvent("checkout.session.completed", "cs_test_1", UUID.randomUUID(), "paid", 2400, "usd");
        webhook(centerA, unknown, stripeHeader(unknown, WEBHOOK_A, now())).andExpect(status().isOk());
        assertThat(count("activation_codes")).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PENDING");

        // Session hết hạn: đóng đơn cổng đang chờ. Trả đúng số tiền về sau (đơn đã đóng) vẫn phát mã.
        jdbc.update("UPDATE center_gateway_payments SET status = 'PENDING', failure_code = NULL");
        byte[] expired = stripeEvent("checkout.session.expired", "cs_test_1", payment, "unpaid", 2400, "usd");
        webhook(centerA, expired, stripeHeader(expired, WEBHOOK_A, now())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM center_gateway_payments", String.class)).isEqualTo("EXPIRED");
        byte[] paid = stripeEvent("checkout.session.completed", "cs_test_1", payment, "paid", 2400, "usd");
        webhook(centerA, paid, stripeHeader(paid, WEBHOOK_A, now())).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void aWebhookThatCannotIssueTheCodeAnswers500SoStripeRetriesAndNothingIsHalfDone() throws Exception {
        UUID payment = stripeOrder();
        jdbc.update("UPDATE centers SET code_issuing_blocked = true WHERE id = ?", centerA);
        byte[] event = stripeEvent("checkout.session.completed", "cs_test_1", payment, "paid", 2400, "usd");
        webhook(centerA, event, stripeHeader(event, WEBHOOK_A, now())).andExpect(status().isInternalServerError());
        assertThat(jdbc.queryForObject("SELECT status FROM center_gateway_payments", String.class)).isEqualTo("PENDING");
        jdbc.update("UPDATE centers SET code_issuing_blocked = false WHERE id = ?", centerA);
        webhook(centerA, event, stripeHeader(event, WEBHOOK_A, now())).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    // ── Đổi khoá khi còn đơn chờ ──────────────────────────────────────────────

    @Test
    void changingOrRemovingAGatewayKeyIsBlockedWhileItsOrdersArePendingAndNeverTouchesOtherGateways() throws Exception {
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        order(productA, "VNPAY").andExpect(status().isCreated());

        setVnpay("a", ownerA, TMN_A, HASH_B).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GATEWAY_HAS_PENDING_ORDERS"));
        mvc.perform(delete("/api/admin/payment-accounts/gateways/vnpay").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GATEWAY_HAS_PENDING_ORDERS"));
        // Khoá cũ còn nguyên, và vẫn ký được IPN của đơn đang chờ.
        assertThat(jdbc.queryForObject("SELECT secret_last4 FROM center_payment_accounts WHERE kind = 'VNPAY'", String.class)).isEqualTo("0001");
        // Cổng khác của cùng trung tâm không bị chặn.
        setPaypal("a", ownerA, PAYPAL_ID_A, PAYPAL_SECRET_A).andExpect(status().isOk());
        // Đơn quá hạn nhưng còn trong thời gian ân hạn (khách còn trả trên link cũ): vẫn chặn.
        jdbc.update("UPDATE center_gateway_payments SET expires_at = now() - interval '1 hour'");
        setVnpay("a", ownerA, TMN_A, HASH_B).andExpect(status().isConflict());
        // Quá ân hạn: đổi được; đơn cũ không còn chặn.
        jdbc.update("UPDATE center_gateway_payments SET expires_at = now() - interval '4 days'");
        setVnpay("a", ownerA, TMN_A, HASH_B).andExpect(status().isOk()).andExpect(jsonPath("$.secretLast4").value("0002"));
    }

    @Test
    void anOrderThatIsAlreadyPaidDoesNotBlockChangingTheKey() throws Exception {
        setVnpay("a", ownerA, TMN_A, HASH_A).andExpect(status().isOk());
        UUID payment = paymentOf(UUID.fromString(body(order(productA, "VNPAY").andExpect(status().isCreated())).get("id").asText()));
        ipn(centerA, signedIpn(payment, 59_900_000L, TMN_A, HASH_A, "00", "00")).andExpect(jsonPath("$.RspCode").value("00"));
        setVnpay("a", ownerA, TMN_A, HASH_B).andExpect(status().isOk());
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private void connectStripe() throws Exception {
        setStripe("a", ownerA, STRIPE_KEY_A, WEBHOOK_A).andExpect(status().isOk());
        doReturn(new StripeGateway.Session("cs_test_1", "https://checkout.stripe.test/pay/cs_test_1")).when(stripe)
                .createCheckoutSession(any(), any(), org.mockito.ArgumentMatchers.anyLong(), any(), any(), any(), any());
    }

    private UUID stripeOrder() throws Exception {
        connectStripe();
        return paymentOf(UUID.fromString(body(order(productA, "STRIPE").andExpect(status().isCreated())).get("id").asText()));
    }

    private UUID paymentOf(UUID courseOrderId) {
        return jdbc.queryForObject("SELECT id FROM center_gateway_payments WHERE course_order_id = ?", UUID.class, courseOrderId);
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    private byte[] stripeEvent(String type, String sessionId, UUID payment, String paymentStatus, long amountTotal, String currency) throws Exception {
        Map<String, Object> session = new TreeMap<>();
        session.put("id", sessionId);
        session.put("client_reference_id", CenterGatewayPayments.ref(payment));
        session.put("payment_status", paymentStatus);
        session.put("amount_total", amountTotal);
        session.put("currency", currency);
        session.put("payment_intent", "pi_test_1");
        Map<String, Object> event = new TreeMap<>();
        event.put("id", "evt_" + UUID.randomUUID());
        event.put("type", type);
        event.put("data", Map.of("object", session));
        return json.writeValueAsBytes(event);
    }

    private static String stripeHeader(byte[] body, String secret, long timestamp) {
        return "t=" + timestamp + ",v1=" + StripeSignature.sign(body, secret, timestamp);
    }

    private ResultActions webhook(UUID center, byte[] body, String signatureHeader) throws Exception {
        return mvc.perform(post("/api/public/payments/stripe/webhook/" + center).contentType(MediaType.APPLICATION_JSON).header("Stripe-Signature", signatureHeader).content(body));
    }

    /** IPN VNPAY giả, ký bằng {@code secret} với TmnCode {@code tmn} theo đúng thuật toán của VNPAY. */
    private static Map<String, String> signedIpn(UUID payment, long amountMinor, String tmn, String secret, String responseCode, String transactionStatus) {
        Map<String, String> params = new HashMap<>();
        params.put("vnp_TmnCode", tmn);
        params.put("vnp_Amount", String.valueOf(amountMinor));
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_OrderInfo", "Moov App course");
        params.put("vnp_PayDate", "20261210101500");
        params.put("vnp_ResponseCode", responseCode);
        params.put("vnp_TransactionNo", "14" + Math.abs(payment.getLeastSignificantBits() % 1_000_000));
        params.put("vnp_TransactionStatus", transactionStatus);
        params.put("vnp_TxnRef", VnPayTestSupport.ref(payment));
        String query = VnPayLibrary.signedQuery(params, secret);
        params.put("vnp_SecureHash", query.substring(query.indexOf("vnp_SecureHash=") + "vnp_SecureHash=".length()));
        return params;
    }

    private ResultActions ipn(UUID center, Map<String, String> params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/public/payments/centers/" + center + "/vnpay/ipn").header("X-Client-IP", VNPAY_IP);
        params.forEach(request::param);
        return mvc.perform(request);
    }

    private ResultActions methods(String suffix) throws Exception {
        return mvc.perform(get("/api/public/shop/payment-methods").header("X-Forwarded-Host", host(suffix))).andExpect(status().isOk());
    }

    private ResultActions setVnpay(String suffix, Cookie by, String tmn, String secret) throws Exception {
        return put(suffix, by, "vnpay", Map.of("tmnCode", tmn, "hashSecret", secret));
    }

    private ResultActions setPaypal(String suffix, Cookie by, String clientId, String secret) throws Exception {
        return put(suffix, by, "paypal", Map.of("clientId", clientId, "clientSecret", secret));
    }

    private ResultActions setStripe(String suffix, Cookie by, String restrictedKey, String webhookSecret) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("restrictedKey", restrictedKey);
        body.put("webhookSecret", webhookSecret);
        return put(suffix, by, "stripe", body);
    }

    private ResultActions put(String suffix, Cookie by, String kind, Map<String, ?> body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/payment-accounts/gateways/" + kind)
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, role, "ACTIVE");
        return staff.login(email);
    }

    private ResultActions order(UUID product, String provider) throws Exception {
        return orderAt("a", product, provider, UUID.randomUUID());
    }

    private ResultActions orderAt(String suffix, UUID product, String provider, UUID requestId) throws Exception {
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

    private UUID product() throws Exception {
        String course = mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", "Sân khấu Khối"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Map<String, Object> product = new HashMap<>();
        product.put("sku", "P-1");
        product.put("kind", "SINGLE");
        product.put("name", "Sân khấu Khối");
        product.put("durationMonths", 6);
        product.put("priceVnd", 599_000);
        product.put("priceUsdCents", 2400);
        product.put("active", true);
        product.put("sortOrder", 0);
        product.put("courseIds", List.of(UUID.fromString(json.readTree(course).get("id").asText())));
        String created = mvc.perform(post("/api/admin/shop/products").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(product)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(created).get("id").asText());
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String read(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(read(result));
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
