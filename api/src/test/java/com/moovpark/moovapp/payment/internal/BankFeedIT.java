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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tự xác nhận chuyển khoản qua SePay và Casso (Nhóm 11, K11): chỉ OWNER đặt, khoá không bao giờ ra ngoài, webhook tìm trung tâm từ mã kết nối rồi kiểm khoá của CHÍNH trung tâm đó,
 * khớp mã đơn, tài khoản và số tiền thì chốt đơn một lần, lệch thì chỉ ghi sự kiện, chốt lỗi thì rollback để dịch vụ gọi lại.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BankFeedIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String KEY_A = "sepay-key-A-0123456789-abcdef";
    private static final String KEY_B = "casso-token-B-0123456789-uvwxyz";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID productA;
    long txSeq = 1000;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email', 'shop.public_reads_per_minute', 'payment.bank_feed_webhooks_per_minute')");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'payment.bank_feed_changes_per_hour'");
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        jdbc.update("UPDATE centers SET credit_balance = 50 WHERE id IN (?, ?)", centerA, centerB);
        productA = product();
        setBank("a", ownerA, "VCB", "0123456789", "NGUYEN VAN A").andExpect(status().isOk());
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
    }

    // ── Quản trị ──────────────────────────────────────────────────────────────

    @Test
    void onlyTheOwnerConnectsAndTheKeyNeverLeavesTheServer() throws Exception {
        feed("a", ownerA, "GET", null).andExpect(status().isOk()).andExpect(jsonPath("$.connected").value(false));
        feed("a", teacherA, "PUT", Map.of("provider", "SEPAY", "secret", KEY_A)).andExpect(status().isForbidden());
        feed("a", ownerB, "PUT", Map.of("provider", "SEPAY", "secret", KEY_A)).andExpect(status().isForbidden());
        feed("a", ownerA, "PUT", Map.of("provider", "ZALO", "secret", KEY_A)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BANK_FEED_PROVIDER_INVALID"));
        feed("a", ownerA, "PUT", Map.of("provider", "SEPAY", "secret", "short")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BANK_FEED_SECRET_INVALID"));
        feed("a", ownerA, "PUT", Map.of("provider", "SEPAY", "secret", "has space in the secret 123456")).andExpect(status().isBadRequest());
        assertThat(count("center_bank_feeds")).isZero();

        String put = feed("a", ownerA, "PUT", Map.of("provider", "sepay", "secret", KEY_A)).andExpect(status().isOk()).andExpect(jsonPath("$.connected").value(true))
                .andExpect(jsonPath("$.provider").value("SEPAY")).andExpect(jsonPath("$.last4").value("cdef")).andReturn().getResponse().getContentAsString();
        String get = feed("a", ownerA, "GET", null).andReturn().getResponse().getContentAsString();
        assertThat(put + get).doesNotContain(KEY_A);
        UUID feedId = jdbc.queryForObject("SELECT id FROM center_bank_feeds", UUID.class);
        assertThat(json.readTree(get).get("webhookUrl").asText()).endsWith("/api/public/payments/bank-feed/" + feedId);
        // Khoá mã hoá trong DB và không nằm trong nhật ký.
        assertThat(jdbc.queryForObject("SELECT encode(secret_enc, 'escape') FROM center_bank_feeds", String.class)).doesNotContain(KEY_A);
        assertThat(jdbc.queryForList("SELECT payload::text FROM audit_log WHERE action LIKE 'payment.bank_feed%'", String.class)).isNotEmpty().allSatisfy(p -> assertThat(p).doesNotContain(KEY_A));
        // Đổi khoá giữ nguyên địa chỉ webhook; trung tâm B không thấy kết nối của A.
        feed("a", ownerA, "PUT", Map.of("provider", "CASSO", "secret", KEY_B)).andExpect(status().isOk()).andExpect(jsonPath("$.provider").value("CASSO"));
        assertThat(jdbc.queryForObject("SELECT id FROM center_bank_feeds", UUID.class)).isEqualTo(feedId);
        feed("b", ownerB, "GET", null).andExpect(jsonPath("$.connected").value(false));
        feed("a", teacherA, "DELETE", null).andExpect(status().isForbidden());
        feed("a", ownerA, "DELETE", null).andExpect(status().isNoContent());
        assertThat(count("center_bank_feeds")).isZero();
    }

    @Test
    void changesAreRateLimited() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'payment.bank_feed_changes_per_hour'");
        feed("a", ownerA, "PUT", Map.of("provider", "SEPAY", "secret", KEY_A)).andExpect(status().isOk());
        feed("a", ownerA, "PUT", Map.of("provider", "SEPAY", "secret", KEY_B)).andExpect(status().isOk());
        feed("a", ownerA, "PUT", Map.of("provider", "SEPAY", "secret", KEY_A)).andExpect(status().isTooManyRequests());
    }

    // ── SePay ─────────────────────────────────────────────────────────────────

    @Test
    void aMatchingSepayTransferSettlesTheOrderOnceEvenWhenTheWebhookIsReplayed() throws Exception {
        UUID feedId = connect("a", ownerA, "SEPAY", KEY_A);
        JsonNode order = newOrder("a");
        String ref = order.get("ref").asText();
        // Ngân hàng đổi hoa thường và thêm khoảng trắng: vẫn khớp.
        Map<String, Object> tx = sepay(599_000, "in", "0123456789", "nguyen van b chuyen tien moov " + ref.toLowerCase() + " cam on");

        sepayCall(feedId, KEY_A, tx).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT outcome FROM bank_feed_events", String.class)).isEqualTo("MATCHED");
        assertThat(jdbc.queryForObject("SELECT order_ref FROM bank_feed_events", String.class)).isEqualTo(ref);
        // Nội dung chuyển khoản (có thể có tên người chuyển) không được giữ ở giao dịch đã khớp.
        assertThat(jdbc.queryForObject("SELECT content FROM bank_feed_events", String.class)).isEmpty();

        // Gửi lại đúng giao dịch: vẫn 200, không thêm mã, không thêm sự kiện.
        sepayCall(feedId, KEY_A, tx).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("bank_feed_events")).isEqualTo(1);
    }

    @Test
    void theWebhookNeedsTheRightKeyOfTheRightCenter() throws Exception {
        UUID feedA = connect("a", ownerA, "SEPAY", KEY_A);
        UUID feedB = connect("b", ownerB, "SEPAY", KEY_B);
        JsonNode order = newOrder("a");
        Map<String, Object> tx = sepay(599_000, "in", "0123456789", "MOOV" + order.get("ref").asText());

        // Khoá của trung tâm B không mở được kết nối của A, kết nối không có và thiếu header cùng 401.
        sepayCall(feedA, KEY_B, tx).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.success").value(false));
        sepayCall(UUID.randomUUID(), KEY_A, tx).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/public/payments/bank-feed/" + feedA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(tx))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/public/payments/bank-feed/" + feedA).header("Authorization", "Bearer " + KEY_A).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(tx)))
                .andExpect(status().isUnauthorized());
        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(count("bank_feed_events")).isZero();

        // Mã đơn của trung tâm A gửi vào kết nối của B: không thấy đơn (không chốt đơn của trung tâm khác).
        sepayCall(feedB, KEY_B, tx).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT outcome FROM bank_feed_events WHERE center_id = ?", String.class, centerB)).isEqualTo("NO_ORDER");
    }

    @Test
    void mismatchedTransfersAreRecordedForTheSellerButNeverSettle() throws Exception {
        UUID feedId = connect("a", ownerA, "SEPAY", KEY_A);
        JsonNode order = newOrder("a");
        String ref = order.get("ref").asText();

        sepayCall(feedId, KEY_A, sepay(500_000, "in", "0123456789", "MOOV" + ref)).andExpect(status().isOk());
        sepayCall(feedId, KEY_A, sepay(599_000, "in", "9999999999", "MOOV" + ref)).andExpect(status().isOk());
        sepayCall(feedId, KEY_A, sepay(599_000, "in", "0123456789", "chuyen tien khong ma don")).andExpect(status().isOk());
        sepayCall(feedId, KEY_A, sepay(599_000, "out", "0123456789", "MOOV" + ref)).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(count("activation_codes")).isZero();
        assertThat(jdbc.queryForList("SELECT outcome FROM bank_feed_events ORDER BY id", String.class)).containsExactly("AMOUNT_MISMATCH", "WRONG_ACCOUNT", "NO_ORDER", "IGNORED");
        // Chỉ dòng lệch giữ nội dung để người bán xem tay; tiền ra không giữ.
        assertThat(jdbc.queryForList("SELECT content FROM bank_feed_events ORDER BY id", String.class).stream().map(String::isEmpty).toList()).containsExactly(false, false, false, true);

        // Người bán thấy các giao dịch lệch (không có tiền ra).
        feed("a", ownerA, "GET", null, "/events?problemsOnly=true").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[?(@.outcome == 'IGNORED')]").isEmpty());
        feed("b", ownerB, "GET", null, "/events").andExpect(jsonPath("$.length()").value(0));
        feed("a", teacherA, "GET", null, "/events").andExpect(status().isForbidden());

        // Số tiền đúng sau đó vẫn tự chốt được.
        sepayCall(feedId, KEY_A, sepay(599_000, "in", "0123456789", "MOOV" + ref)).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PAID");
    }

    @Test
    void anOrderAlreadyConfirmedByHandIsNotPaidTwice() throws Exception {
        UUID feedId = connect("a", ownerA, "SEPAY", KEY_A);
        JsonNode order = newOrder("a");
        mvc.perform(post("/api/admin/shop/orders/" + order.get("id").asText() + "/mark-paid").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isOk());
        sepayCall(feedId, KEY_A, sepay(599_000, "in", "0123456789", "MOOV" + order.get("ref").asText())).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT outcome FROM bank_feed_events", String.class)).isEqualTo("ALREADY_PAID");
    }

    @Test
    void anExpiredOrderIsStillPaidBecauseTheMoneyArrived() throws Exception {
        UUID feedId = connect("a", ownerA, "SEPAY", KEY_A);
        JsonNode order = newOrder("a");
        jdbc.update("UPDATE course_orders SET expires_at = now() - interval '1 hour' WHERE id = ?", UUID.fromString(order.get("id").asText()));
        sepayCall(feedId, KEY_A, sepay(599_000, "in", "0123456789", "MOOV" + order.get("ref").asText())).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PAID");
    }

    @Test
    void aFailedSettlementRollsTheEventBackSoTheServiceCanRetry() throws Exception {
        UUID feedId = connect("a", ownerA, "SEPAY", KEY_A);
        JsonNode order = newOrder("a");
        Map<String, Object> tx = sepay(599_000, "in", "0123456789", "MOOV" + order.get("ref").asText());
        jdbc.update("UPDATE centers SET credit_balance = 0 WHERE id = ?", centerA);

        sepayCall(feedId, KEY_A, tx).andExpect(status().is4xxClientError());
        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(count("bank_feed_events")).isZero();

        jdbc.update("UPDATE centers SET credit_balance = 50 WHERE id = ?", centerA);
        sepayCall(feedId, KEY_A, tx).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    // ── Casso ─────────────────────────────────────────────────────────────────

    @Test
    void cassoUsesTheSecureTokenHeaderAndAcceptsBothPayloadShapesAndIgnoresMoneyOut() throws Exception {
        UUID feedId = connect("a", ownerA, "CASSO", KEY_B);
        JsonNode order = newOrder("a");
        String ref = order.get("ref").asText();
        Map<String, Object> out = Map.of("id", ++txSeq, "amount", -599_000, "description", "MOOV" + ref, "accountNumber", "0123456789");
        Map<String, Object> in = Map.of("id", ++txSeq, "amount", 599_000, "description", "MOOV" + ref, "accountNumber", "0123456789");

        cassoCall(feedId, "sai-token", Map.of("error", 0, "data", in)).andExpect(status().isUnauthorized());
        // SePay-style header không dùng được cho kết nối Casso.
        mvc.perform(post("/api/public/payments/bank-feed/" + feedId).header("Authorization", "Apikey " + KEY_B).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("error", 0, "data", in)))).andExpect(status().isUnauthorized());
        cassoCall(feedId, KEY_B, Map.of("error", 0, "data", List.of(out))).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PENDING");
        // Kiểu cũ: data là mảng, không có số tài khoản (bỏ qua bước so tài khoản).
        cassoCall(feedId, KEY_B, Map.of("error", 0, "data", List.of(Map.of("id", ++txSeq, "amount", 599_000, "description", "MOOV" + ref)))).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void anOversizedBodyIsRefusedBeforeParsingAndTheKeyIsStillChecked() throws Exception {
        UUID feedId = connect("a", ownerA, "SEPAY", KEY_A);
        String huge = "{\"id\":1,\"content\":\"" + "x".repeat(70_000) + "\"}";
        mvc.perform(post("/api/public/payments/bank-feed/" + feedId).header("Authorization", "Apikey " + KEY_A).contentType(MediaType.APPLICATION_JSON).content(huge))
                .andExpect(status().isPayloadTooLarge());
        assertThat(count("bank_feed_events")).isZero();
    }

    @Test
    void aTransferWithoutAnAccountNumberStillNeedsTheRightAmountAndOrderCode() throws Exception {
        UUID feedId = connect("a", ownerA, "SEPAY", KEY_A);
        JsonNode order = newOrder("a");
        Map<String, Object> tx = sepay(1, "in", null, "MOOV" + order.get("ref").asText());
        sepayCall(feedId, KEY_A, tx).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PENDING");
        // Số tiền khổng lồ không tràn long để vô tình khớp.
        sepayCall(feedId, KEY_A, sepay(Long.MAX_VALUE / 50, "in", null, "MOOV" + order.get("ref").asText())).andExpect(status().isOk());
        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(jdbc.queryForList("SELECT outcome FROM bank_feed_events ORDER BY id", String.class)).containsExactly("AMOUNT_MISMATCH", "AMOUNT_MISMATCH");
    }

    @Test
    void junkBodiesNeverBreakTheWebhook() throws Exception {
        UUID feedId = connect("a", ownerA, "SEPAY", KEY_A);
        for (String junk : new String[]{"{}", "[]", "\"x\"", "{\"id\":{\"a\":1},\"transferType\":\"in\"}", "{\"id\":1,\"transferType\":\"in\",\"transferAmount\":1.5,\"content\":null}"}) {
            mvc.perform(post("/api/public/payments/bank-feed/" + feedId).header("Authorization", "Apikey " + KEY_A).contentType(MediaType.APPLICATION_JSON).content(junk)).andExpect(status().isOk());
        }
        mvc.perform(post("/api/public/payments/bank-feed/" + feedId).header("Authorization", "Apikey " + KEY_A).contentType(MediaType.APPLICATION_JSON)).andExpect(status().isOk());
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private UUID connect(String suffix, Cookie owner, String provider, String secret) throws Exception {
        feed(suffix, owner, "PUT", Map.of("provider", provider, "secret", secret)).andExpect(status().isOk());
        return jdbc.queryForObject("SELECT id FROM center_bank_feeds WHERE center_id = ?", UUID.class, "a".equals(suffix) ? centerA : centerB);
    }

    private ResultActions feed(String suffix, Cookie by, String method, Object body) throws Exception {
        return feed(suffix, by, method, body, "");
    }

    private ResultActions feed(String suffix, Cookie by, String method, Object body, String path) throws Exception {
        var request = switch (method) {
            case "PUT" -> put("/api/admin/payment-accounts/bank-feed" + path);
            case "DELETE" -> delete("/api/admin/payment-accounts/bank-feed" + path);
            default -> get("/api/admin/payment-accounts/bank-feed" + path);
        };
        request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private Map<String, Object> sepay(long amount, String type, String account, String content) {
        Map<String, Object> tx = new HashMap<>();
        tx.put("id", ++txSeq);
        tx.put("gateway", "Vietcombank");
        tx.put("transactionDate", "2026-12-10 11:08:33");
        tx.put("accountNumber", account);
        tx.put("code", null);
        tx.put("content", content);
        tx.put("transferType", type);
        tx.put("transferAmount", amount);
        tx.put("referenceCode", "FT" + txSeq);
        return tx;
    }

    private ResultActions sepayCall(UUID feedId, String key, Map<String, Object> tx) throws Exception {
        return mvc.perform(post("/api/public/payments/bank-feed/" + feedId).header("Authorization", "Apikey " + key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(tx)));
    }

    private ResultActions cassoCall(UUID feedId, String token, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/public/payments/bank-feed/" + feedId).header("secure-token", token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode newOrder(String suffix) throws Exception {
        return body(order(productA, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated()));
    }

    private String orderStatus(JsonNode order) {
        return jdbc.queryForObject("SELECT status FROM course_orders WHERE id = ?", String.class, UUID.fromString(order.get("id").asText()));
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, role, "ACTIVE");
        return staff.login(email);
    }

    private ResultActions setBank(String suffix, Cookie by, String bank, String number, String name) throws Exception {
        return mvc.perform(put("/api/admin/payment-accounts/bank").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("bankCode", bank, "accountNumber", number, "accountName", name))));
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
        product.put("active", true);
        product.put("sortOrder", 0);
        product.put("courseIds", List.of(UUID.fromString(json.readTree(course).get("id").asText())));
        String created = mvc.perform(post("/api/admin/shop/products").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(product)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(created).get("id").asText());
    }

    private ResultActions order(UUID product, String provider, UUID requestId) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("productId", product);
        request.put("email", "phuhuynh@example.com");
        request.put("locale", "vi");
        request.put("provider", provider);
        request.put("acceptTerms", true);
        request.put("requestId", requestId);
        request.put("country", "VN"); // khoá mới chỉ bán ở nước của trung tâm (V160)
        return mvc.perform(post("/api/public/shop/orders").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
