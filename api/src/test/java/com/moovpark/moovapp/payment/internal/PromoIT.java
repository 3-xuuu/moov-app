package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.payment.CourseOrderSettlement;
import com.moovpark.moovapp.payment.VietQr;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.sql.Connection;
import java.sql.PreparedStatement;
import javax.sql.DataSource;
import java.util.concurrent.TimeUnit;
import java.time.OffsetDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mã giảm giá (Nhóm 16, P1): quyền và luật của mã; báo giá; ba đường tạo đơn (nạp code, Kim cương, mua khoá) và số tiền cổng phải khớp; lượt dùng
 * được giữ, chốt, trả lại đúng, kể cả khi tranh chấp. Nằm ở package này để ký IPN và thay PayPal bằng bản giả như các test thanh toán khác.
 * Trung tâm A là trung tâm bán lẻ của Moov (cổng Moov), trung tâm B dùng cổng VNPAY riêng; cả hai nhận chuyển khoản.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PromoIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String VNPAY_IP = "203.0.113.10";
    private static final String TMN_B = "CENTERB1";
    private static final String HASH_B = "center-b-vnpay-hash-secret-0002";
    private static final long PRICE_VND = 599_000;
    private static final String FEED_KEY = "sepay-key-promo-0123456789-abcdef";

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
    CourseOrderSettlement settlement;
    @Autowired
    DataSource dataSource;
    @Autowired
    TopupService topups;
    @MockitoSpyBean
    PaypalGateway paypal;
    final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger ips = new AtomicInteger();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    Cookie admin;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID productA;
    UUID productA2;
    UUID productB;
    int credits;
    long topupVnd;
    /** Giá trị mặc định của các setting test này đổi, để trả lại: cả context test dùng chung một DB. */
    private List<Map<String, Object>> defaults;

    @BeforeEach
    void setUp() throws Exception {
        defaults = jdbc.queryForList("SELECT key, value::text AS value FROM platform_settings WHERE key LIKE 'promo.%' OR key IN ('shop.orders_per_hour_per_ip',"
                + " 'shop.orders_per_day_per_email', 'shop.public_reads_per_minute', 'topup.orders_per_hour', 'ai.orders_per_hour')");
        clean();
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        admin = staff.newAdmin().cookie();
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        jdbc.update("UPDATE centers SET shop_credit_exempt = true WHERE id = ?", centerA);
        jdbc.update("UPDATE centers SET credit_balance = 50 WHERE id = ?", centerB);
        for (UUID center : List.of(centerA, centerB)) {
            jdbc.update("INSERT INTO center_payment_accounts (center_id, kind, bank_code, bank_bin, account_number, account_name) VALUES (?, 'BANK_QR', 'VCB', '970436', '0123456789', 'TRUNG TAM')", center);
        }
        send(HttpMethod.PUT, "b", ownerB, "/api/admin/payment-accounts/gateways/vnpay", Map.of("tmnCode", TMN_B, "hashSecret", HASH_B)).andExpect(status().isOk());
        productA = product("a", ownerA, "P-1", "Sân khấu Khối");
        productA2 = product("a", ownerA, "P-2", "Sân khấu Bé");
        productB = product("b", ownerB, "P-1", "STEAM 1");
        credits = json.readTree(jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'topup.packages'", String.class)).get(0).asInt();
        topupVnd = credits * Long.parseLong(jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'topup.vnd_per_credit'", String.class));
        doReturn(true).when(paypal).configured();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        defaults.forEach(row -> setting((String) row.get("key"), (String) row.get("value")));
    }

    private void clean() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email',"
                + " 'shop.public_reads_per_minute', 'topup.orders_per_hour', 'ai.orders_per_hour', 'promo.checks_per_minute')");
    }

    // ── Quản trị mã ───────────────────────────────────────────────────────────

    @Test
    void eachSellerManagesOnlyTheirOwnCodesAndTheRulesAreChecked() throws Exception {
        Map<String, Object> body = percent("he-2027", 20);
        send(HttpMethod.POST, "a", teacherA, "/api/admin/shop/promo-codes", body).andExpect(status().isForbidden());
        send(HttpMethod.POST, "a", ownerB, "/api/admin/shop/promo-codes", body).andExpect(status().isForbidden());

        UUID id = id(centerCode("a", ownerA, body).andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("HE-2027"))
                .andExpect(jsonPath("$.scope").value("COURSE")).andExpect(jsonPath("$.maxUsesPerBuyer").value(1)).andExpect(jsonPath("$.usedCount").value(0)));
        centerCode("a", ownerA, percent(" He-2027 ", 10)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROMO_CODE_TAKEN"));
        // Cùng chữ ở trung tâm khác và ở mã của Moov là mã khác.
        centerCode("b", ownerB, percent("HE-2027", 10)).andExpect(status().isCreated());
        Map<String, Object> moov = percent("HE-2027", 10);
        moov.put("scope", "STUDENT_AI");
        moovCode(moov).andExpect(status().isCreated());
        moovCode(moov).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROMO_CODE_TAKEN"));

        invalid(centerCode("a", ownerA, percent("ab", 10)), "code");
        invalid(centerCode("a", ownerA, percent("BIG-91", 91)), "percent");
        Map<String, Object> noAmount = new HashMap<>(Map.of("code", "EMPTY-1", "discountType", "AMOUNT"));
        invalid(centerCode("a", ownerA, noAmount), "amountVnd");
        Map<String, Object> wrongScope = percent("SCOPE-1", 10);
        wrongScope.put("scope", "CENTER_CREDIT");
        invalid(centerCode("a", ownerA, wrongScope), "scope");
        invalid(moovCode(percent("SCOPE-2", 10)), "scope");
        Map<String, Object> aiTargets = percent("SCOPE-3", 10);
        aiTargets.put("scope", "STUDENT_AI");
        aiTargets.put("targetIds", List.of(centerA));
        invalid(moovCode(aiTargets), "targetIds");

        // Trung tâm B không thấy, không sửa, không xoá được mã của A; Moov cũng không qua khu của mình.
        send(HttpMethod.GET, "b", ownerB, "/api/admin/shop/promo-codes", null).andExpect(jsonPath("$.total").value(1));
        notFound(send(HttpMethod.PATCH, "b", ownerB, "/api/admin/shop/promo-codes/" + id, Map.of("active", false)));
        notFound(send(HttpMethod.DELETE, "b", ownerB, "/api/admin/shop/promo-codes/" + id, null));
        notFound(send(HttpMethod.GET, "b", ownerB, "/api/admin/shop/promo-codes/" + id + "/redemptions", null));
        notFound(moovSend(HttpMethod.PATCH, "/api/moov-admin/promo-codes/" + id, Map.of("active", false)));
        send(HttpMethod.GET, "a", teacherA, "/api/admin/shop/promo-codes", null).andExpect(status().isForbidden());

        // PATCH: trường không gửi giữ nguyên, gửi null bỏ giới hạn, mức giảm không đổi được.
        send(HttpMethod.PATCH, "a", ownerA, "/api/admin/shop/promo-codes/" + id, Map.of("maxUses", 5, "name", "Hè", "percent", 80)).andExpect(status().isOk())
                .andExpect(jsonPath("$.maxUses").value(5)).andExpect(jsonPath("$.percent").value(20)).andExpect(jsonPath("$.maxUsesPerBuyer").value(1))
                .andExpect(jsonPath("$.active").value(true));
        Map<String, Object> clear = new HashMap<>();
        clear.put("maxUsesPerBuyer", null);
        clear.put("active", false);
        send(HttpMethod.PATCH, "a", ownerA, "/api/admin/shop/promo-codes/" + id, clear).andExpect(status().isOk()).andExpect(jsonPath("$.maxUses").value(5))
                .andExpect(jsonPath("$.name").value("Hè")).andExpect(jsonPath("$.maxUsesPerBuyer").doesNotExist()).andExpect(jsonPath("$.active").value(false));
        send(HttpMethod.DELETE, "a", ownerA, "/api/admin/shop/promo-codes/" + id, null).andExpect(status().isNoContent());
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ? ORDER BY id", String.class, id.toString()))
                .containsExactly("promo.create", "promo.update", "promo.update", "promo.delete");

        // Trung tâm kho giáo trình của Moov không bán khoá nên không có mã.
        String moovSlug = jdbc.queryForObject("SELECT slug FROM centers WHERE kind = 'MOOV'", String.class);
        UUID moovOwner = staff.createStaff("owner-moov@example.com", "NONE");
        staff.addMember(jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class), moovOwner, "OWNER", "ACTIVE");
        notFound(mvc.perform(get("/api/admin/shop/promo-codes").header("X-Forwarded-Host", moovSlug + ".app.moovpark.com").cookie(staff.login("owner-moov@example.com"))));

        setting("promo.max_codes_per_center", "1");
        centerCode("a", ownerA, percent("ONE-1", 10)).andExpect(status().isCreated());
        centerCode("a", ownerA, percent("TWO-2", 10)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROMO_LIMIT"));
    }

    // ── Báo giá và các mã lỗi ─────────────────────────────────────────────────

    @Test
    void aQuoteChecksEveryRuleAndWritesNothing() throws Exception {
        centerCode("a", ownerA, percent("SALE-20", 20)).andExpect(status().isCreated());
        courseQuote("a", productA, "BANK_QR", " sale-20 ").andExpect(status().isOk()).andExpect(jsonPath("$.code").value("SALE-20"))
                .andExpect(jsonPath("$.currency").value("VND")).andExpect(jsonPath("$.listMinor").value(59_900_000))
                .andExpect(jsonPath("$.discountMinor").value(11_980_000)).andExpect(jsonPath("$.payableMinor").value(47_920_000));
        courseQuote("a", productA, "PAYPAL", "SALE-20").andExpect(jsonPath("$.currency").value("USD")).andExpect(jsonPath("$.payableMinor").value(1920));
        assertThat(count("promo_redemptions")).isZero();

        refused(courseQuote("a", productA, "BANK_QR", "NOPE-1"), 404, "PROMO_NOT_FOUND");
        refused(courseQuote("a", productA, "BANK_QR", "' OR 1=1"), 404, "PROMO_NOT_FOUND");
        // Mã của trung tâm khác hay đang tắt: cùng một lỗi với không có.
        refused(courseQuote("b", productB, "BANK_QR", "SALE-20"), 404, "PROMO_NOT_FOUND");
        UUID off = id(centerCode("a", ownerA, percent("OFF-10", 10)));
        send(HttpMethod.PATCH, "a", ownerA, "/api/admin/shop/promo-codes/" + off, Map.of("active", false)).andExpect(status().isOk());
        refused(courseQuote("a", productA, "BANK_QR", "OFF-10"), 404, "PROMO_NOT_FOUND");

        Map<String, Object> later = percent("LATER-1", 10);
        later.put("startsAt", Instant.now().plus(1, ChronoUnit.DAYS).toString());
        centerCode("a", ownerA, later).andExpect(status().isCreated());
        refused(courseQuote("a", productA, "BANK_QR", "LATER-1"), 409, "PROMO_NOT_STARTED");
        Map<String, Object> past = percent("PAST-1", 10);
        past.put("endsAt", Instant.now().minus(1, ChronoUnit.MINUTES).toString());
        centerCode("a", ownerA, past).andExpect(status().isCreated());
        refused(courseQuote("a", productA, "BANK_QR", "PAST-1"), 409, "PROMO_EXPIRED");

        Map<String, Object> onlyOther = percent("ONLY-P2", 10);
        onlyOther.put("targetIds", List.of(productA2));
        centerCode("a", ownerA, onlyOther).andExpect(status().isCreated());
        refused(courseQuote("a", productA, "BANK_QR", "ONLY-P2"), 409, "PROMO_NOT_APPLICABLE");
        courseQuote("a", productA2, "BANK_QR", "ONLY-P2").andExpect(status().isOk());

        // Mã số tiền chỉ có VND thì đơn USD không dùng được.
        centerCode("a", ownerA, amountVnd("VND-50K", 50_000)).andExpect(status().isCreated());
        courseQuote("a", productA, "BANK_QR", "VND-50K").andExpect(jsonPath("$.payableMinor").value(54_900_000));
        refused(courseQuote("a", productA, "PAYPAL", "VND-50K"), 409, "PROMO_NOT_APPLICABLE");

        Map<String, Object> minimum = percent("MIN-1M", 10);
        minimum.put("minOrderVnd", 1_000_000);
        centerCode("a", ownerA, minimum).andExpect(status().isCreated());
        refused(courseQuote("a", productA, "BANK_QR", "MIN-1M"), 409, "PROMO_MIN_ORDER");
        courseQuote("a", productA, "BANK_QR", "MIN-1M").andExpect(jsonPath("$.details.minMinor").value(100_000_000)).andExpect(jsonPath("$.details.currency").value("VND"));

        // Mức giảm bị kẹp để còn phải trả tối thiểu; kẹp xuống 0 thì không áp dụng.
        centerCode("a", ownerA, amountVnd("HUGE-1", 10_000_000)).andExpect(status().isCreated());
        courseQuote("a", productA, "BANK_QR", "HUGE-1").andExpect(jsonPath("$.payableMinor").value(1_000_000));
        setting("promo.min_payable_vnd", "600000");
        refused(courseQuote("a", productA, "BANK_QR", "HUGE-1"), 409, "PROMO_NOT_APPLICABLE");
    }

    @Test
    void moovCodesDoNotWorkInTheCourseShopAndCenterCodesDoNotWorkForTopups() throws Exception {
        moovCode(scoped(percent("MOOV-TOPUP", 10), "CENTER_CREDIT")).andExpect(status().isCreated());
        moovCode(scoped(percent("MOOV-DIAMOND", 10), "STUDENT_AI")).andExpect(status().isCreated());
        centerCode("a", ownerA, percent("SHOP-10", 10)).andExpect(status().isCreated());

        refused(courseQuote("a", productA, "BANK_QR", "MOOV-TOPUP"), 404, "PROMO_NOT_FOUND");
        refused(topupQuote("a", ownerA, "SHOP-10"), 404, "PROMO_NOT_FOUND");
        refused(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "MOOV-TOPUP", "p1@example.com"), 404, "PROMO_NOT_FOUND");
        refused(topup("a", ownerA, UUID.randomUUID(), "SHOP-10"), 404, "PROMO_NOT_FOUND");
        // Mã Moov sai phạm vi.
        refused(topupQuote("a", ownerA, "MOOV-DIAMOND"), 409, "PROMO_NOT_APPLICABLE");
        refused(topup("a", ownerA, UUID.randomUUID(), "MOOV-DIAMOND"), 409, "PROMO_NOT_APPLICABLE");

        // Mã nạp code giới hạn trung tâm.
        Map<String, Object> onlyB = scoped(percent("ONLY-B", 10), "CENTER_CREDIT");
        onlyB.put("targetIds", List.of(centerB));
        moovCode(onlyB).andExpect(status().isCreated());
        refused(topupQuote("a", ownerA, "ONLY-B"), 409, "PROMO_NOT_APPLICABLE");
        topupQuote("b", ownerB, "ONLY-B").andExpect(status().isOk());
        assertThat(count("topup_orders")).isZero();
        assertThat(count("course_orders")).isZero();
        assertThat(count("promo_redemptions")).isZero();

        send(HttpMethod.POST, "a", teacherA, "/api/admin/topups/promo-quote", Map.of("credits", credits, "code", "MOOV-TOPUP")).andExpect(status().isForbidden());
    }

    // ── Số tiền của ba loại đơn ───────────────────────────────────────────────

    @Test
    void aTopupWithACodeIsPaidOnlyWithTheDiscountedAmountAndGivesTheSameCredits() throws Exception {
        UUID promo = id(moovCode(scoped(percent("NAP-20", 20), "CENTER_CREDIT")));
        long payable = topupVnd - topupVnd * 20 / 100;
        topupQuote("a", ownerA, "nap-20").andExpect(status().isOk()).andExpect(jsonPath("$.payableMinor").value(payable * 100));

        JsonNode created = body(topup("a", ownerA, UUID.randomUUID(), "nap-20").andExpect(status().isCreated())
                .andExpect(jsonPath("$.order.amountVnd").value(payable)).andExpect(jsonPath("$.order.amountMinor").value(payable * 100))
                .andExpect(jsonPath("$.order.promoCode").value("NAP-20")).andExpect(jsonPath("$.order.discountMinor").value((topupVnd - payable) * 100))
                .andExpect(jsonPath("$.order.credits").value(credits)));
        UUID order = UUID.fromString(created.at("/order/id").asText());
        assertThat(created.get("paymentUrl").asText()).contains("vnp_Amount=" + payable * 100);
        // Trung tâm đã dùng lượt của mình: báo giá biết người mua nên từ chối ngay (đơn chưa trả đang giữ lượt nên là PROMO_HELD).
        refused(topupQuote("a", ownerA, "NAP-20"), 409, "PROMO_HELD");
        topupQuote("b", ownerB, "NAP-20").andExpect(status().isOk());

        // Trả giá gốc là lệch số tiền: không cộng, mã chưa tính là đã trả.
        ipn(VnPayTestSupport.success(order, topupVnd)).andExpect(jsonPath("$.RspCode").value("04"));
        assertThat(redemptionPaid(order)).isFalse();
        ipn(VnPayTestSupport.success(order, payable)).andExpect(jsonPath("$.RspCode").value("00"));
        ipn(VnPayTestSupport.success(order, payable)).andExpect(jsonPath("$.RspCode").value("02"));
        assertThat(redemptionPaid(order)).isTrue();
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isEqualTo(credits);
        assertThat(count("promo_redemptions")).isEqualTo(1);

        moovSend(HttpMethod.GET, "/api/moov-admin/topups", null).andExpect(jsonPath("$.items[0].promoCode").value("NAP-20"))
                .andExpect(jsonPath("$.items[0].discountMinor").value((topupVnd - payable) * 100));
        moovSend(HttpMethod.GET, "/api/moov-admin/promo-codes/" + promo + "/redemptions", null).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].orderId").value(order.toString())).andExpect(jsonPath("$.items[0].status").value("PAID"))
                .andExpect(jsonPath("$.items[0].buyerKey").doesNotExist());
        moovSend(HttpMethod.GET, "/api/moov-admin/promo-codes", null).andExpect(jsonPath("$.items[0].usedCount").value(1));
        refused(moovSend(HttpMethod.DELETE, "/api/moov-admin/promo-codes/" + promo, null), 409, "PROMO_IN_USE");
    }

    @Test
    void aPaypalTopupDiscountsInCents() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US' WHERE id = ?", centerA);
        doReturn(new PaypalGateway.Checkout("PP-PROMO-1", "https://paypal.example/approve/1")).when(paypal).create(any());
        moovCode(scoped(percent("USD-15", 15), "CENTER_CREDIT")).andExpect(status().isCreated());
        long list = credits * Long.parseLong(jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'topup.usd_cents_per_credit'", String.class));
        long payable = list - list * 15 / 100;
        topup("a", ownerA, UUID.randomUUID(), "USD-15").andExpect(status().isCreated()).andExpect(jsonPath("$.order.currency").value("USD"))
                .andExpect(jsonPath("$.order.amountVnd").value(0)).andExpect(jsonPath("$.order.amountMinor").value(payable))
                .andExpect(jsonPath("$.order.discountMinor").value(list - payable));
    }

    @Test
    void diamondOrdersWithACodeArePaidOnlyWithTheDiscountedAmount() throws Exception {
        Parent parent = parent("kid1@example.com");
        Map<String, Object> code = scoped(percent("GEM-10", 10), "STUDENT_AI");
        moovCode(code).andExpect(status().isCreated());
        AiWallets.Pack pack = wallets.packs().getFirst();
        long payable = pack.vnd() - pack.vnd() / 10;

        diamondQuote(parent, pack.credits(), "gem-10").andExpect(status().isOk()).andExpect(jsonPath("$.currency").value("VND"))
                .andExpect(jsonPath("$.listMinor").value(pack.vnd() * 100)).andExpect(jsonPath("$.payableMinor").value(payable * 100));
        UUID request = UUID.randomUUID();
        JsonNode created = body(diamonds(parent, pack.credits(), request, "GEM-10").andExpect(status().isCreated())
                .andExpect(jsonPath("$.order.amountVnd").value(payable)).andExpect(jsonPath("$.order.amountMinor").value(payable * 100))
                .andExpect(jsonPath("$.order.promoCode").value("GEM-10")));
        UUID order = UUID.fromString(created.at("/order/id").asText());
        assertThat(created.get("paymentUrl").asText()).contains("vnp_Amount=" + payable * 100);

        // Gửi lặp: cùng mã trả đơn cũ; khác mã hay bỏ mã là 409.
        diamonds(parent, pack.credits(), request, "gem-10").andExpect(status().isOk()).andExpect(jsonPath("$.order.id").value(order.toString()))
                .andExpect(jsonPath("$.order.amountMinor").value(payable * 100));
        refused(diamonds(parent, pack.credits(), request, null), 409, "IDEMPOTENCY_KEY_REUSED");
        refused(diamonds(parent, pack.credits(), request, "OTHER-1"), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("promo_redemptions")).isEqualTo(1);

        ipn(VnPayTestSupport.success(order, pack.vnd())).andExpect(jsonPath("$.RspCode").value("04"));
        assertThat(wallets.balance(parent.student().studentId())).isZero();
        ipn(VnPayTestSupport.success(order, payable)).andExpect(jsonPath("$.RspCode").value("00"));
        ipn(VnPayTestSupport.success(order, payable)).andExpect(jsonPath("$.RspCode").value("02"));
        assertThat(wallets.balance(parent.student().studentId())).isEqualTo(pack.credits());
        assertThat(redemptionPaid(order)).isTrue();
        refused(diamonds(parent, pack.credits(), UUID.randomUUID(), "GEM-10"), 409, "PROMO_ALREADY_USED");
        refused(diamondQuote(parent, pack.credits(), "GEM-10"), 409, "PROMO_ALREADY_USED");
    }

    @Test
    void aBankTransferCourseOrderShowsTheDiscountedAmountInTheVietQr() throws Exception {
        UUID promo = id(centerCode("a", ownerA, percent("QR-25", 25)));
        long payable = PRICE_VND - PRICE_VND / 4;
        UUID request = UUID.randomUUID();
        JsonNode created = body(courseOrder("a", productA, "BANK_QR", request, "qr-25", "p1@example.com").andExpect(status().isCreated())
                .andExpect(jsonPath("$.amountMinor").value(payable * 100)).andExpect(jsonPath("$.promoCode").value("QR-25"))
                .andExpect(jsonPath("$.discountMinor").value((PRICE_VND - payable) * 100)).andExpect(jsonPath("$.transfer.amountVnd").value(payable)));
        String expected = VietQr.payload("970436", "0123456789", payable, "MOOV" + created.get("ref").asText());
        assertThat(created.at("/transfer/qrPayload").asText()).isEqualTo(expected);
        mvc.perform(get("/api/public/shop/orders/" + created.get("id").asText()).header("X-Forwarded-Host", host("a"))
                        .header("X-Order-Token", created.get("accessToken").asText()))
                .andExpect(jsonPath("$.amountMinor").value(payable * 100)).andExpect(jsonPath("$.promoCode").value("QR-25"))
                .andExpect(jsonPath("$.transfer.qrPayload").value(expected));

        // Gửi lặp: giá đã chụp, không kiểm mã lại (mã đã tắt vẫn trả đơn cũ) và không tốn lượt.
        send(HttpMethod.PATCH, "a", ownerA, "/api/admin/shop/promo-codes/" + promo, Map.of("active", false)).andExpect(status().isOk());
        courseOrder("a", productA, "BANK_QR", request, "QR-25", "p1@example.com").andExpect(status().isOk())
                .andExpect(jsonPath("$.amountMinor").value(payable * 100)).andExpect(jsonPath("$.transfer.qrPayload").value(expected));
        refused(courseOrder("a", productA, "BANK_QR", request, null, "p1@example.com"), 409, "IDEMPOTENCY_KEY_REUSED");
        refused(courseOrder("a", productA, "BANK_QR", request, "ZZZZ-1", "p1@example.com"), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("promo_redemptions")).isEqualTo(1);
        // Khoá người mua là blind index, không phải email.
        assertThat(jdbc.queryForObject("SELECT buyer_key FROM promo_redemptions", String.class)).doesNotContain("@").hasSizeLessThanOrEqualTo(64);

        UUID order = UUID.fromString(created.get("id").asText());
        markPaid("a", ownerA, order).andExpect(status().isOk()).andExpect(jsonPath("$.promoCode").value("QR-25"))
                .andExpect(jsonPath("$.amountMinor").value(payable * 100));
        markPaid("a", ownerA, order).andExpect(status().isOk());
        assertThat(redemptionPaid(order)).isTrue();
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void aMoovGatewayCourseOrderIsMatchedAgainstTheDiscountedAmount() throws Exception {
        centerCode("a", ownerA, amountVnd("VNP-99K", 99_000)).andExpect(status().isCreated());
        long payable = PRICE_VND - 99_000;
        UUID request = UUID.randomUUID();
        JsonNode created = body(courseOrder("a", productA, "VNPAY", request, "VNP-99K", "p1@example.com").andExpect(status().isCreated()));
        UUID order = UUID.fromString(created.get("id").asText());
        assertThat(created.get("paymentUrl").asText()).contains("vnp_Amount=" + payable * 100);
        UUID gateway = jdbc.queryForObject("SELECT id FROM topup_orders WHERE course_order_id = ?", UUID.class, order);
        assertThat(jdbc.queryForMap("SELECT amount_minor, amount_vnd, promo_code, discount_minor FROM topup_orders"))
                .containsEntry("amount_minor", payable * 100).containsEntry("amount_vnd", payable).containsEntry("promo_code", null).containsEntry("discount_minor", 0L);

        // Đơn cổng hết hạn rồi gửi lại: đơn cổng mới vẫn mang giá đã giảm.
        jdbc.update("UPDATE topup_orders SET expires_at = now() - interval '1 minute'");
        assertThat(body(courseOrder("a", productA, "VNPAY", request, "VNP-99K", "p1@example.com").andExpect(status().isOk())).get("paymentUrl").asText())
                .contains("vnp_Amount=" + payable * 100);
        assertThat(jdbc.queryForList("SELECT DISTINCT amount_minor FROM topup_orders", Long.class)).containsExactly(payable * 100);

        ipn(VnPayTestSupport.success(gateway, PRICE_VND)).andExpect(jsonPath("$.RspCode").value("04"));
        assertThat(count("activation_codes")).isZero();
        ipn(VnPayTestSupport.success(gateway, payable)).andExpect(jsonPath("$.RspCode").value("00"));
        ipn(VnPayTestSupport.success(gateway, payable)).andExpect(jsonPath("$.RspCode").value("02"));
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("promo_redemptions")).isEqualTo(1);
        assertThat(redemptionPaid(order)).isTrue();
    }

    @Test
    void theCentersOwnGatewayIsMatchedAgainstTheDiscountedAmount() throws Exception {
        centerCode("b", ownerB, percent("B-HALF", 50)).andExpect(status().isCreated());
        long payable = PRICE_VND / 2;
        UUID order = UUID.fromString(body(courseOrder("b", productB, "VNPAY", UUID.randomUUID(), "B-HALF", "p1@example.com").andExpect(status().isCreated())
                .andExpect(jsonPath("$.amountMinor").value(payable * 100))).get("id").asText());
        UUID payment = jdbc.queryForObject("SELECT id FROM center_gateway_payments WHERE course_order_id = ?", UUID.class, order);
        assertThat(jdbc.queryForObject("SELECT amount_minor FROM center_gateway_payments", Long.class)).isEqualTo(payable * 100);

        centerIpn(centerB, payment, PRICE_VND * 100).andExpect(jsonPath("$.RspCode").value("04"));
        assertThat(redemptionPaid(order)).isFalse();
        centerIpn(centerB, payment, payable * 100).andExpect(jsonPath("$.RspCode").value("00"));
        centerIpn(centerB, payment, payable * 100).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(redemptionPaid(order)).isTrue();
        assertThat(count("promo_redemptions")).isEqualTo(1);
    }

    @Test
    void aGatewayErrorAfterTheOrderIsSavedIsReportedAndAResendUsesTheSameUse() throws Exception {
        centerCode("a", ownerA, percent("PP-10", 10)).andExpect(status().isCreated());
        doThrow(new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_UNAVAILABLE", "PayPal đang lỗi."))
                .doReturn(new PaypalGateway.Checkout("PP-PROMO-2", "https://paypal.example/approve/2")).when(paypal).create(any());
        UUID request = UUID.randomUUID();

        refused(courseOrder("a", productA, "PAYPAL", request, "PP-10", "p1@example.com"), 502, "PAYMENT_UNAVAILABLE");
        verify(paypal, times(1)).create(any());
        courseOrder("a", productA, "PAYPAL", request, "PP-10", "p1@example.com").andExpect(status().isOk())
                .andExpect(jsonPath("$.amountMinor").value(2160)).andExpect(jsonPath("$.discountMinor").value(240))
                .andExpect(jsonPath("$.paymentUrl").value("https://paypal.example/approve/2"));
        assertThat(count("course_orders")).isEqualTo(1);
        assertThat(count("promo_redemptions")).isEqualTo(1);
    }

    @Test
    void ordersWithoutACodeWorkAsBefore() throws Exception {
        courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), null, "p1@example.com").andExpect(status().isCreated())
                .andExpect(jsonPath("$.amountMinor").value(PRICE_VND * 100)).andExpect(jsonPath("$.discountMinor").value(0))
                .andExpect(jsonPath("$.promoCode").doesNotExist());
        // Ô mã để trống cũng là không dùng mã, và không tính vào hạn mức dò mã.
        setting("promo.checks_per_minute", "1");
        for (int i = 0; i < 3; i++) {
            courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "   ", "p" + i + "@example.com").andExpect(status().isCreated());
            topup("a", ownerA, UUID.randomUUID(), null).andExpect(status().isCreated()).andExpect(jsonPath("$.order.amountVnd").value(topupVnd))
                    .andExpect(jsonPath("$.order.discountMinor").value(0));
        }
        assertThat(count("promo_redemptions")).isZero();
    }

    @Test
    void trialsAndUpgradesDoNotTakeACode() throws Exception {
        centerCode("a", ownerA, percent("ANY-10", 10)).andExpect(status().isCreated());
        Map<String, Object> trial = new HashMap<>(Map.of("productId", productA, "email", "p1@example.com", "acceptTerms", true, "requestId", UUID.randomUUID(),
                "promoCode", "ANY-10"));
        refused(publicPost("a", "/api/public/shop/trials", trial), 400, "PROMO_NOT_APPLICABLE");

        Parent parent = parent("kid1@example.com");
        Map<String, Object> upgrade = new HashMap<>(Map.of("productId", productA, "email", "p1@example.com", "provider", "BANK_QR", "acceptTerms", true,
                "requestId", UUID.randomUUID(), "promoCode", "ANY-10"));
        refused(asParent(parent, "/api/student/parent/shop/upgrade-orders", upgrade), 400, "PROMO_NOT_APPLICABLE");
        assertThat(count("course_orders")).isZero();
        assertThat(count("promo_redemptions")).isZero();
    }

    // ── Lượt dùng ─────────────────────────────────────────────────────────────

    @Test
    void parallelBuyersOfTheLastUseGetExactlyOneOrder() throws Exception {
        Map<String, Object> once = percent("LAST-1", 10);
        once.put("maxUses", 1);
        centerCode("a", ownerA, once).andExpect(status().isCreated());
        AtomicInteger buyer = new AtomicInteger();

        List<Integer> statuses = parallel(8, () -> {
            int i = buyer.incrementAndGet();
            return courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "LAST-1", "race" + i + "@example.com").andReturn().getResponse().getStatus();
        });

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(7);
        assertThat(count("course_orders")).isEqualTo(1);
        assertThat(count("promo_redemptions")).isEqualTo(1);
    }

    @Test
    void parallelTopupsOfTwoCentersShareTheLastUse() throws Exception {
        Map<String, Object> once = scoped(percent("LAST-TOPUP", 10), "CENTER_CREDIT");
        once.put("maxUses", 1);
        moovCode(once).andExpect(status().isCreated());
        AtomicInteger turn = new AtomicInteger();

        List<Integer> statuses = parallel(2, () -> {
            boolean a = turn.incrementAndGet() == 1;
            return topup(a ? "a" : "b", a ? ownerA : ownerB, UUID.randomUUID(), "LAST-TOPUP").andReturn().getResponse().getStatus();
        });

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(count("topup_orders")).isEqualTo(1);
        assertThat(count("promo_redemptions")).isEqualTo(1);
    }

    @Test
    void aDoubleSubmitOfTheSameRequestWithTheLastUseReturnsTheOneOrder() throws Exception {
        Map<String, Object> once = percent("TWICE-1", 10);
        once.put("maxUses", 1);
        centerCode("a", ownerA, once).andExpect(status().isCreated());
        UUID request = UUID.randomUUID();

        List<Integer> statuses = parallel(6, () -> courseOrder("a", productA, "BANK_QR", request, "TWICE-1", "p1@example.com").andReturn().getResponse().getStatus());

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 200).hasSize(5);
        assertThat(count("course_orders")).isEqualTo(1);
        assertThat(count("promo_redemptions")).isEqualTo(1);
    }

    @Test
    void anExpiredHoldFreesTheUseAndLatePaymentStillCounts() throws Exception {
        Map<String, Object> once = percent("HOLD-1", 10);
        once.put("maxUses", 1);
        UUID promo = id(centerCode("a", ownerA, once));
        UUID first = UUID.fromString(body(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "HOLD-1", "p1@example.com")
                .andExpect(status().isCreated())).get("id").asText());
        refused(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "HOLD-1", "p2@example.com"), 409, "PROMO_USED_UP");
        refused(courseQuote("a", productA, "BANK_QR", "HOLD-1"), 409, "PROMO_USED_UP");

        jdbc.update("UPDATE promo_redemptions SET held_until = now() - interval '1 second'");
        send(HttpMethod.GET, "a", ownerA, "/api/admin/shop/promo-codes/" + promo + "/redemptions", null).andExpect(jsonPath("$.items[0].status").value("RELEASED"));
        UUID second = UUID.fromString(body(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "HOLD-1", "p2@example.com")
                .andExpect(status().isCreated())).get("id").asText());

        // Đã từng có lượt thì không xoá được, dù lượt đầu đã hết giữ chỗ.
        refused(send(HttpMethod.DELETE, "a", ownerA, "/api/admin/shop/promo-codes/" + promo, null), 409, "PROMO_IN_USE");
        // Tiền của đơn đầu về trễ: vẫn nhận, tính cả hai lượt (vượt max_uses, chấp nhận).
        markPaid("a", ownerA, first).andExpect(status().isOk());
        markPaid("a", ownerA, second).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM promo_redemptions WHERE paid_at IS NOT NULL", Long.class)).isEqualTo(2);
        send(HttpMethod.GET, "a", ownerA, "/api/admin/shop/promo-codes", null).andExpect(jsonPath("$.items[0].usedCount").value(2));
    }

    @Test
    void cancellingAnOrderReturnsTheUseAndAGatewayPaymentAfterThatStillCounts() throws Exception {
        Map<String, Object> once = percent("BACK-1", 10);
        once.put("maxUses", 1);
        centerCode("a", ownerA, once).andExpect(status().isCreated());
        UUID first = UUID.fromString(body(courseOrder("a", productA, "VNPAY", UUID.randomUUID(), "BACK-1", "p1@example.com")
                .andExpect(status().isCreated())).get("id").asText());
        send(HttpMethod.POST, "a", ownerA, "/api/admin/shop/orders/" + first + "/cancel", null).andExpect(status().isOk());
        courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "BACK-1", "p2@example.com").andExpect(status().isCreated());

        UUID gateway = jdbc.queryForObject("SELECT id FROM topup_orders WHERE course_order_id = ?", UUID.class, first);
        ipn(VnPayTestSupport.success(gateway, PRICE_VND * 9 / 10)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(redemptionPaid(first)).isTrue();
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void oneBuyerUsesACodeOnceByDefault() throws Exception {
        centerCode("a", ownerA, percent("ONCE-10", 10)).andExpect(status().isCreated());
        courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "ONCE-10", "p1@example.com").andExpect(status().isCreated());
        // Cùng email viết hoa, sản phẩm khác: vẫn một người mua.
        refused(courseOrder("a", productA2, "BANK_QR", UUID.randomUUID(), "ONCE-10", " P1@Example.com "), 409, "PROMO_ALREADY_USED");
        courseOrder("a", productA2, "BANK_QR", UUID.randomUUID(), "ONCE-10", "p2@example.com").andExpect(status().isCreated());
    }

    @Test
    void guessingCodesIsRateLimitedEvenWhenTheOrderRollsBack() throws Exception {
        setting("promo.checks_per_minute", "2");
        // Trang công khai: theo IP, chung cho báo giá và tạo đơn.
        refused(courseQuoteFrom("a", productA, "GUESS-1", "198.51.100.7"), 404, "PROMO_NOT_FOUND");
        refused(courseOrderFrom("a", "GUESS-2", "198.51.100.7"), 404, "PROMO_NOT_FOUND");
        refused(courseOrderFrom("a", "GUESS-3", "198.51.100.7"), 429, "RATE_LIMITED");
        refused(courseQuoteFrom("a", productA, "GUESS-4", "198.51.100.7"), 429, "RATE_LIMITED");
        refused(courseQuoteFrom("a", productA, "GUESS-4", "198.51.100.8"), 404, "PROMO_NOT_FOUND");

        // Nạp code: theo trung tâm; đơn rollback vì mã sai vẫn bị đếm.
        refused(topup("a", ownerA, UUID.randomUUID(), "GUESS-1"), 404, "PROMO_NOT_FOUND");
        refused(topup("a", ownerA, UUID.randomUUID(), "GUESS-2"), 404, "PROMO_NOT_FOUND");
        refused(topup("a", ownerA, UUID.randomUUID(), "GUESS-3"), 429, "RATE_LIMITED");
        refused(topupQuote("a", ownerA, "GUESS-4"), 429, "RATE_LIMITED");
        refused(topupQuote("b", ownerB, "GUESS-4"), 404, "PROMO_NOT_FOUND");

        // Kim cương: theo học sinh.
        Parent parent = parent("kid1@example.com");
        setting("promo.checks_per_minute", "2");
        int pack = wallets.packs().getFirst().credits();
        refused(diamonds(parent, pack, UUID.randomUUID(), "GUESS-1"), 404, "PROMO_NOT_FOUND");
        refused(diamonds(parent, pack, UUID.randomUUID(), "GUESS-2"), 404, "PROMO_NOT_FOUND");
        refused(diamonds(parent, pack, UUID.randomUUID(), "GUESS-3"), 429, "RATE_LIMITED");
        refused(diamondQuote(parent, pack, "GUESS-4"), 429, "RATE_LIMITED");
    }

    // ── Đơn bỏ dở rồi đặt lại ─────────────────────────────────────────────────

    @Test
    void anUnpaidTopupHoldingTheLastUseOfABuyerSaysWhenItEnds() throws Exception {
        Map<String, Object> twice = scoped(percent("HOLD-10", 10), "CENTER_CREDIT");
        twice.put("maxUsesPerBuyer", 2);
        moovCode(twice).andExpect(status().isCreated());
        UUID first = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), "HOLD-10").andExpect(status().isCreated())).at("/order/id").asText());
        UUID second = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), "HOLD-10").andExpect(status().isCreated())).at("/order/id").asText());
        // Hai lượt đang giữ: báo lượt hết giữ SỚM nhất (là lúc có lại một lượt).
        jdbc.update("UPDATE promo_redemptions SET held_until = now() + interval '5 minutes' WHERE order_id = ?", second);
        String until = jdbc.queryForObject("SELECT held_until FROM promo_redemptions WHERE order_id = ?", java.time.OffsetDateTime.class, second).toInstant().toString();
        refused(topup("a", ownerA, UUID.randomUUID(), "HOLD-10"), 409, "PROMO_HELD");
        topupQuote("a", ownerA, "HOLD-10").andExpect(jsonPath("$.code").value("PROMO_HELD")).andExpect(jsonPath("$.details.until").value(until));
        // Một lượt đã trả, một lượt đang giữ: vẫn là đang giữ. Trả cả hai thì là đã dùng hết.
        ipn(VnPayTestSupport.success(second, topupVnd - topupVnd / 10)).andExpect(jsonPath("$.RspCode").value("00"));
        refused(topupQuote("a", ownerA, "HOLD-10"), 409, "PROMO_HELD");
        ipn(VnPayTestSupport.success(first, topupVnd - topupVnd / 10)).andExpect(jsonPath("$.RspCode").value("00"));
        topupQuote("a", ownerA, "HOLD-10").andExpect(jsonPath("$.code").value("PROMO_ALREADY_USED")).andExpect(jsonPath("$.details.until").doesNotExist());
    }

    @Test
    void anUnpaidDiamondOrderAlsoSaysItIsHoldingTheCode() throws Exception {
        Parent parent = parent("kid1@example.com");
        moovCode(scoped(percent("GEM-HOLD", 10), "STUDENT_AI")).andExpect(status().isCreated());
        int pack = wallets.packs().getFirst().credits();
        diamonds(parent, pack, UUID.randomUUID(), "GEM-HOLD").andExpect(status().isCreated());
        diamonds(parent, pack, UUID.randomUUID(), "GEM-HOLD").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROMO_HELD"))
                .andExpect(jsonPath("$.details.until").isString());
        refused(diamondQuote(parent, pack, "GEM-HOLD"), 409, "PROMO_HELD");
        // Hết giữ chỗ thì dùng lại được.
        jdbc.update("UPDATE promo_redemptions SET held_until = now() - interval '1 second'");
        diamonds(parent, pack, UUID.randomUUID(), "GEM-HOLD").andExpect(status().isCreated());
    }

    @Test
    void theBuyerCancelsTheirUnpaidGatewayOrderButTheCodeStaysHeldWhileTheLinkStillWorks() throws Exception {
        centerCode("a", ownerA, percent("AGAIN-10", 10)).andExpect(status().isCreated());
        JsonNode created = body(courseOrder("a", productA, "VNPAY", UUID.randomUUID(), "AGAIN-10", "p1@example.com").andExpect(status().isCreated()));
        UUID order = UUID.fromString(created.get("id").asText());
        String token = created.get("accessToken").asText();
        // Đơn mua khoá không bao giờ nói đang có đơn nào giữ mã.
        courseOrder("a", productA2, "BANK_QR", UUID.randomUUID(), "AGAIN-10", "p1@example.com").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROMO_ALREADY_USED")).andExpect(jsonPath("$.details.until").doesNotExist());

        refused(buyerCancel("a", order, "x".repeat(32)), 404, "ORDER_NOT_FOUND");
        refused(buyerCancel("a", order, null), 404, "ORDER_NOT_FOUND");
        refused(buyerCancel("b", order, token), 404, "ORDER_NOT_FOUND");
        refused(buyerCancel("a", UUID.randomUUID(), token), 404, "ORDER_NOT_FOUND");
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders WHERE id = ?", String.class, order)).isEqualTo("PENDING");

        buyerCancel("a", order, token).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        buyerCancel("a", order, token).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(jdbc.queryForList("SELECT actor_type || ' ' || (payload->>'byBuyer') FROM audit_log WHERE action = 'shop.order_cancel' AND target_id = ?",
                String.class, order.toString())).containsExactly("SYSTEM true");
        // Link VNPAY đã phát vẫn trả được: huỷ không trả lượt, nếu không "đặt, huỷ, đặt, trả cả hai link" dùng một mã nhiều lần.
        refused(courseOrder("a", productA2, "BANK_QR", UUID.randomUUID(), "AGAIN-10", "p1@example.com"), 409, "PROMO_ALREADY_USED");

        // Tiền về qua cổng sau khi người mua đã huỷ: vẫn phát mã.
        UUID gateway = jdbc.queryForObject("SELECT id FROM topup_orders WHERE course_order_id = ?", UUID.class, order);
        ipn(VnPayTestSupport.success(gateway, PRICE_VND * 9 / 10)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(redemptionPaid(order)).isTrue();
        assertThat(count("activation_codes")).isEqualTo(1);
        refused(buyerCancel("a", order, token), 409, "ORDER_ALREADY_PAID");
    }

    @Test
    void aTrialOrderCannotBeCancelledByTheBuyer() throws Exception {
        UUID course = id(send(HttpMethod.POST, "a", ownerA, "/api/admin/courses", Map.of("title", "Học thử")).andExpect(status().isCreated()));
        Map<String, Object> product = new HashMap<>(Map.of("sku", "TRY-1", "kind", "TRIAL", "name", "Học thử", "durationMonths", 1, "priceVnd", 0,
                "active", true, "sortOrder", 0, "courseIds", List.of(course)));
        UUID trialProduct = id(send(HttpMethod.POST, "a", ownerA, "/api/admin/shop/products", product).andExpect(status().isCreated()));
        JsonNode created = body(publicPost("a", "/api/public/shop/trials", Map.of("productId", trialProduct, "email", "p1@example.com", "childName", "An",
                "acceptTerms", true, "requestId", UUID.randomUUID(), "country", "VN")).andExpect(status().isCreated()));
        refused(buyerCancel("a", UUID.fromString(created.get("id").asText()), created.get("accessToken").asText()), 409, "ORDER_ALREADY_PAID");
    }

    // ── Đơn giảm giá không được trả thêm khi lượt đã sang người khác ──────────

    @Test
    void moneyForACancelledTransferOrderIsNotAutoConfirmedOnceTheUseWentToSomeoneElse() throws Exception {
        Map<String, Object> once = percent("ONCE-1", 10);
        once.put("maxUses", 1);
        centerCode("a", ownerA, once).andExpect(status().isCreated());
        UUID feed = connectFeed();
        JsonNode created = body(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "ONCE-1", "p1@example.com").andExpect(status().isCreated()));
        UUID first = UUID.fromString(created.get("id").asText());
        buyerCancel("a", first, created.get("accessToken").asText()).andExpect(status().isOk());
        send(HttpMethod.GET, "a", ownerA, "/api/admin/shop/orders", null).andExpect(jsonPath("$.items[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.items[0].cancelledByBuyer").value(true));
        // Huỷ đơn chuyển khoản trả lượt lại ngay: người khác dùng được và trả tiền.
        UUID second = UUID.fromString(body(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "ONCE-1", "p2@example.com")
                .andExpect(status().isCreated())).get("id").asText());
        markPaid("a", ownerA, second).andExpect(status().isOk());

        transferred(feed, first, PRICE_VND * 9 / 10);
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders WHERE id = ?", String.class, first)).isEqualTo("CANCELLED");
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(redemptionPaid(first)).isFalse();
        send(HttpMethod.GET, "a", ownerA, "/api/admin/payment-accounts/bank-feed/events?problemsOnly=true", null).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].outcome").value("PROMO_LIMIT")).andExpect(jsonPath("$[0].orderRef").value(created.get("ref").asText()));

        // Người bán quyết bằng tay: vẫn xác nhận được đơn người mua đã huỷ, không xét giới hạn.
        markPaid("a", ownerA, first).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(2);
        assertThat(redemptionPaid(first)).isTrue();
    }

    @Test
    void theHoldLastsAsLongAsThePaymentLink() throws Exception {
        setting("promo.transfer_hold_minutes", "120");
        centerCode("a", ownerA, percent("LEN-A", 10)).andExpect(status().isCreated());
        centerCode("b", ownerB, percent("LEN-B", 10)).andExpect(status().isCreated());
        UUID transfer = UUID.fromString(body(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "LEN-A", "p1@example.com").andExpect(status().isCreated())).get("id").asText());
        UUID moov = UUID.fromString(body(courseOrder("a", productA, "VNPAY", UUID.randomUUID(), "LEN-A", "p2@example.com").andExpect(status().isCreated())).get("id").asText());
        UUID own = UUID.fromString(body(courseOrder("b", productB, "VNPAY", UUID.randomUUID(), "LEN-B", "p3@example.com").andExpect(status().isCreated())).get("id").asText());

        assertThat(holdMinutes(transfer)).isBetween(118L, 120L);
        long checkout = Long.parseLong(jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'payment.checkout_minutes'", String.class));
        assertThat(holdMinutes(moov)).isBetween(checkout - 2, checkout);
        long window = Long.parseLong(jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'payment.center_gateway_window_minutes'", String.class));
        assertThat(holdMinutes(own)).isBetween(window - 2, window);
    }

    @Test
    void aLapsedHoldMustBeWonBackBeforeTheSameRequestGetsANewPaymentLink() throws Exception {
        Map<String, Object> once = percent("LINK-1", 10);
        once.put("maxUses", 1);
        centerCode("a", ownerA, once).andExpect(status().isCreated());
        UUID request = UUID.randomUUID();
        UUID first = UUID.fromString(body(courseOrder("a", productA, "VNPAY", request, "LINK-1", "p1@example.com").andExpect(status().isCreated())).get("id").asText());

        // Hết giữ nhưng mã còn chỗ: được link mới và lượt được giữ lại.
        lapse(first);
        courseOrder("a", productA, "VNPAY", request, "LINK-1", "p1@example.com").andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isNotEmpty());
        assertThat(holdMinutes(first)).isPositive();
        refused(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "LINK-1", "p2@example.com"), 409, "PROMO_USED_UP");

        // Hết giữ và người khác đã lấy: không có link mới.
        lapse(first);
        courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "LINK-1", "p2@example.com").andExpect(status().isCreated());
        long links = count("topup_orders");
        refused(courseOrder("a", productA, "VNPAY", request, "LINK-1", "p1@example.com"), 409, "PROMO_USED_UP");
        assertThat(count("topup_orders")).isEqualTo(links);
    }

    @Test
    void theLastUseGoesToEitherTheLapsedOrderOrTheNewBuyerNeverBoth() throws Exception {
        for (int round = 0; round < 8; round++) {
            String code = "RACE-" + round;
            Map<String, Object> once = percent(code, 10);
            once.put("maxUses", 1);
            centerCode("a", ownerA, once).andExpect(status().isCreated());
            UUID first = UUID.fromString(body(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), code, "a" + round + "@example.com")
                    .andExpect(status().isCreated())).get("id").asText());
            lapse(first);
            String other = "b" + round + "@example.com";
            AtomicInteger side = new AtomicInteger();
            List<Boolean> won = parallel(2, () -> side.getAndIncrement() == 0
                    ? settlement.reclaimPromo(first, Instant.now().plus(10, ChronoUnit.MINUTES))
                    : courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), code, other).andReturn().getResponse().getStatus() == 201);
            assertThat(won).as("vòng %s", round).containsExactlyInAnyOrder(true, false);
        }
    }

    @Test
    void aTopupThatFailedAtTheGatewayGivesTheSameLinkBackWhileItIsStillOpen() throws Exception {
        moovCode(scoped(percent("AGAIN-T", 10), "CENTER_CREDIT")).andExpect(status().isCreated());
        UUID request = UUID.randomUUID();
        JsonNode created = body(topup("a", ownerA, request, "AGAIN-T").andExpect(status().isCreated()));
        UUID order = UUID.fromString(created.get("order").get("id").asText());
        ipn(VnPayTestSupport.signed(order, topupVnd * 9 / 10 * 100, "24", "02")).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, order)).isIn("FAILED", "CANCELLED");

        topup("a", ownerA, request, "AGAIN-T").andExpect(status().isOk()).andExpect(jsonPath("$.order.id").value(order.toString()))
                .andExpect(jsonPath("$.paymentUrl").isNotEmpty());
        assertThat(count("topup_orders")).isEqualTo(1);
        // Đơn lệch số tiền thì không mời trả tiếp; đơn hết hạn cũng vậy.
        jdbc.update("UPDATE topup_orders SET failure_code = 'AMOUNT' WHERE id = ?", order);
        topup("a", ownerA, request, "AGAIN-T").andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isEmpty());
        jdbc.update("UPDATE topup_orders SET failure_code = '24', expires_at = now() - interval '1 second' WHERE id = ?", order);
        topup("a", ownerA, request, "AGAIN-T").andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isEmpty());
    }

    @Test
    void aDiamondOrderThatFailedAtTheGatewayGivesTheSameLinkBack() throws Exception {
        Parent parent = parent("kid@example.com");
        int pack = wallets.packs().getFirst().credits();
        UUID request = UUID.randomUUID();
        UUID order = UUID.fromString(body(diamonds(parent, pack, request, null).andExpect(status().isCreated())).get("order").get("id").asText());
        long amount = jdbc.queryForObject("SELECT amount_minor FROM topup_orders WHERE id = ?", Long.class, order);
        ipn(VnPayTestSupport.signed(order, amount * 100, "24", "02")).andExpect(jsonPath("$.RspCode").value("00"));

        diamonds(parent, pack, request, null).andExpect(status().isOk()).andExpect(jsonPath("$.order.id").value(order.toString()))
                .andExpect(jsonPath("$.paymentUrl").isNotEmpty());
        assertThat(count("topup_orders")).isEqualTo(1);
    }

    // ── PayPal: giành lại lượt trước khi capture ──────────────────────────────

    @Test
    void theSecondPaypalTopupOfAOneUseCodeIsNeitherCapturedNorPaid() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US'");
        Map<String, Object> once = scoped(percent("PP-ONCE", 15), "CENTER_CREDIT");
        once.put("maxUses", 1);
        moovCode(once).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-A", "https://paypal.example/approve/a"), new PaypalGateway.Checkout("PP-B", "https://paypal.example/approve/b"))
                .when(paypal).create(any());
        UUID first = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), "PP-ONCE").andExpect(status().isCreated())).get("order").get("id").asText());
        lapse(first);
        UUID second = UUID.fromString(body(topup("b", ownerB, UUID.randomUUID(), "PP-ONCE").andExpect(status().isCreated())).get("order").get("id").asText());
        captures("PP-B", second);
        paypalReturn(second, "PP-B");
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, second)).isEqualTo("PAID");

        approvedOnly("PP-A", first);
        paypalReturn(first, "PP-A");
        verify(paypal, never()).capture("PP-A");
        assertThat(jdbc.queryForMap("SELECT status, failure_code FROM topup_orders WHERE id = ?", first))
                .containsEntry("status", "EXPIRED").containsEntry("failure_code", "PROMO");
        assertThat(redemptionPaid(first)).isFalse();
        send(HttpMethod.GET, "a", ownerA, "/api/admin/topups/" + first, null).andExpect(jsonPath("$.promoRefused").value(true));
        mvc.perform(get("/api/public/payments/topups/" + first)).andExpect(jsonPath("$.promoRefused").value(true));
        mvc.perform(get("/api/public/payments/topups/" + second)).andExpect(jsonPath("$.promoRefused").value(false));
    }

    @Test
    void aPaypalOrderAlreadyCapturedIsHonouredEvenWhenTheUseIsGone() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US'");
        Map<String, Object> once = scoped(percent("PP-DONE", 15), "CENTER_CREDIT");
        once.put("maxUses", 1);
        moovCode(once).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-C", "https://paypal.example/approve/c"), new PaypalGateway.Checkout("PP-D", "https://paypal.example/approve/d"))
                .when(paypal).create(any());
        UUID first = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), "PP-DONE").andExpect(status().isCreated())).get("order").get("id").asText());
        lapse(first);
        topup("b", ownerB, UUID.randomUUID(), "PP-DONE").andExpect(status().isCreated());
        // Lần capture trước đã thu tiền nhưng chưa chốt được.
        captures("PP-C", first);
        paypalReturn(first, "PP-C");
        verify(paypal, never()).capture("PP-C");
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, first)).isEqualTo("PAID");
    }

    @Test
    void theSecondPaypalDiamondOrderOfAOneUseCodeIsNeitherCapturedNorPaid() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US'");
        Map<String, Object> once = scoped(percent("PP-GEM", 15), "STUDENT_AI");
        once.put("maxUses", 1);
        moovCode(once).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-E", "https://paypal.example/approve/e"), new PaypalGateway.Checkout("PP-F", "https://paypal.example/approve/f"))
                .when(paypal).create(any());
        int pack = wallets.packs().getFirst().credits();
        Parent one = parent("kid1@example.com");
        Parent two = parent("kid2@example.com");
        UUID first = UUID.fromString(body(diamonds(one, pack, UUID.randomUUID(), "PP-GEM").andExpect(status().isCreated())).get("order").get("id").asText());
        lapse(first);
        UUID second = UUID.fromString(body(diamonds(two, pack, UUID.randomUUID(), "PP-GEM").andExpect(status().isCreated())).get("order").get("id").asText());
        captures("PP-F", second);
        paypalReturn(second, "PP-F");
        approvedOnly("PP-E", first);
        paypalReturn(first, "PP-E");
        verify(paypal, never()).capture("PP-E");
        assertThat(jdbc.queryForList("SELECT status FROM topup_orders WHERE id IN (?, ?) ORDER BY status", String.class, first, second)).containsExactly("EXPIRED", "PAID");
        mvc.perform(get("/api/public/payments/ai/" + first)).andExpect(jsonPath("$.promoRefused").value(true));
        mvc.perform(get("/api/public/payments/ai/" + second)).andExpect(jsonPath("$.promoRefused").value(false));
    }

    // ── Sau khi hết giữ: người bán huỷ, QR cũ, PayPal từ chối ─────────────────

    @Test
    void moneyForASellerCancelledTransferOrderIsStillDeliveredWhenTheUseIsGone() throws Exception {
        Map<String, Object> once = percent("SELL-1", 10);
        once.put("maxUses", 1);
        centerCode("a", ownerA, once).andExpect(status().isCreated());
        UUID feed = connectFeed();
        UUID first = id(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "SELL-1", "p1@example.com").andExpect(status().isCreated()));
        send(HttpMethod.POST, "a", ownerA, "/api/admin/shop/orders/" + first + "/cancel", null).andExpect(status().isOk());
        UUID second = id(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "SELL-1", "p2@example.com").andExpect(status().isCreated()));
        markPaid("a", ownerA, second).andExpect(status().isOk());
        // Xác nhận tay từ chối đơn người bán huỷ, nên báo có ngân hàng là đường duy nhất còn giao được.
        refused(markPaid("a", ownerA, first), 409, "ORDER_CANCELLED");

        transferred(feed, first, PRICE_VND * 9 / 10);
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders WHERE id = ?", String.class, first)).isEqualTo("PAID");
        assertThat(count("activation_codes")).isEqualTo(2);
        send(HttpMethod.GET, "a", ownerA, "/api/admin/payment-accounts/bank-feed/events?problemsOnly=true", null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void theDiscountedQrIsWithdrawnWhenTheHoldLapsesAndOnlyAResendWinsItBack() throws Exception {
        Map<String, Object> once = percent("QRH-1", 10);
        once.put("maxUses", 1);
        centerCode("a", ownerA, once).andExpect(status().isCreated());
        UUID request = UUID.randomUUID();
        JsonNode created = body(courseOrder("a", productA, "BANK_QR", request, "QRH-1", "p1@example.com").andExpect(status().isCreated())
                .andExpect(jsonPath("$.promoHeldUntil").isNotEmpty()));
        UUID order = UUID.fromString(created.get("id").asText());
        String token = created.get("accessToken").asText();
        publicOrder("a", order, token).andExpect(jsonPath("$.transfer.qrPayload").isNotEmpty()).andExpect(jsonPath("$.promoHeld").value(true))
                .andExpect(jsonPath("$.promoHeldUntil").isNotEmpty());

        lapse(order);
        String heldUntil = heldUntil(order);
        publicOrder("a", order, token).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.transfer").isEmpty())
                .andExpect(jsonPath("$.promoHeld").value(false));
        // Trang đơn hỏi lại liên tục: đọc không được kéo dài hạn giữ.
        assertThat(heldUntil(order)).isEqualTo(heldUntil);

        courseOrder("a", productA, "BANK_QR", request, "QRH-1", "p1@example.com").andExpect(status().isOk())
                .andExpect(jsonPath("$.transfer.qrPayload").isNotEmpty()).andExpect(jsonPath("$.promoHeldUntil").isNotEmpty());
        assertThat(holdMinutes(order)).isBetween(58L, 60L);

        lapse(order);
        courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "QRH-1", "p2@example.com").andExpect(status().isCreated());
        refused(courseOrder("a", productA, "BANK_QR", request, "QRH-1", "p1@example.com"), 409, "PROMO_USED_UP");

        // Đơn không có mã thì không có lượt giữ nào để nói.
        JsonNode plain = body(courseOrder("a", productA2, "BANK_QR", UUID.randomUUID(), null, "p3@example.com").andExpect(status().isCreated())
                .andExpect(jsonPath("$.promoHeldUntil").isEmpty()));
        publicOrder("a", UUID.fromString(plain.get("id").asText()), plain.get("accessToken").asText())
                .andExpect(jsonPath("$.transfer.qrPayload").isNotEmpty()).andExpect(jsonPath("$.promoHeld").isEmpty()).andExpect(jsonPath("$.promoHeldUntil").isEmpty());
    }

    @Test
    void aDeclinedPaypalTopupOrDiamondOrderGivesNoOldLinkAndFreesTheCode() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US'");
        Map<String, Object> once = scoped(percent("PP-DEC", 15), "CENTER_CREDIT");
        once.put("maxUses", 1);
        moovCode(once).andExpect(status().isCreated());
        Map<String, Object> gem = scoped(percent("PP-DECG", 15), "STUDENT_AI");
        gem.put("maxUses", 1);
        moovCode(gem).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-G", "https://paypal.example/approve/g"), new PaypalGateway.Checkout("PP-H", "https://paypal.example/approve/h"),
                new PaypalGateway.Checkout("PP-I", "https://paypal.example/approve/i"), new PaypalGateway.Checkout("PP-J", "https://paypal.example/approve/j"))
                .when(paypal).create(any());

        UUID request = UUID.randomUUID();
        UUID first = UUID.fromString(body(topup("a", ownerA, request, "PP-DEC").andExpect(status().isCreated())).get("order").get("id").asText());
        declines("PP-G", first);
        paypalReturn(first, "PP-G");
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, first)).isEqualTo("FAILED");
        topup("a", ownerA, request, "PP-DEC").andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isEmpty());
        topup("a", ownerA, UUID.randomUUID(), "PP-DEC").andExpect(status().isCreated());

        Parent parent = parent("kid@example.com");
        int pack = wallets.packs().getFirst().credits();
        UUID gemRequest = UUID.randomUUID();
        UUID gemOrder = UUID.fromString(body(diamonds(parent, pack, gemRequest, "PP-DECG").andExpect(status().isCreated())).get("order").get("id").asText());
        String gemRef = jdbc.queryForObject("SELECT provider_ref FROM topup_orders WHERE id = ?", String.class, gemOrder);
        declines(gemRef, gemOrder);
        paypalReturn(gemOrder, gemRef);
        diamonds(parent, pack, gemRequest, "PP-DECG").andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isEmpty());
        diamonds(parent, pack, UUID.randomUUID(), "PP-DECG").andExpect(status().isCreated());
    }

    @Test
    void aRefusedPaypalCourseOrderSaysSoAndNeverHandsItsOldLinkOutAgain() throws Exception {
        Map<String, Object> once = percent("PPC-1", 10);
        once.put("maxUses", 1);
        centerCode("a", ownerA, once).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-K", "https://paypal.example/approve/k")).when(paypal).create(any());
        UUID request = UUID.randomUUID();
        JsonNode created = body(courseOrder("a", productA, "PAYPAL", request, "PPC-1", "p1@example.com").andExpect(status().isCreated()));
        UUID first = UUID.fromString(created.get("id").asText());
        String token = created.get("accessToken").asText();
        publicOrder("a", first, token).andExpect(jsonPath("$.promoRefused").value(false));
        lapse(first);
        UUID second = id(courseOrder("a", productA, "BANK_QR", UUID.randomUUID(), "PPC-1", "p2@example.com").andExpect(status().isCreated()));

        UUID gatewayOrder = jdbc.queryForObject("SELECT id FROM topup_orders WHERE course_order_id = ?", UUID.class, first);
        approvedOnly("PP-K", gatewayOrder);
        paypalReturn(gatewayOrder, "PP-K");
        verify(paypal, never()).capture("PP-K");
        publicOrder("a", first, token).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.promoRefused").value(true));
        refused(courseOrder("a", productA, "PAYPAL", request, "PPC-1", "p1@example.com"), 409, "PROMO_USED_UP");
        // Lượt của đơn kia được trả lại cũng không hồi sinh đơn PayPal đã đóng.
        send(HttpMethod.POST, "a", ownerA, "/api/admin/shop/orders/" + second + "/cancel", null).andExpect(status().isOk());
        refused(courseOrder("a", productA, "PAYPAL", request, "PPC-1", "p1@example.com"), 409, "PROMO_USED_UP");
    }

    @Test
    void aResendHoldsTheUseForAWholeNewLinkEvenWhenTheOldOneIsAboutToExpire() throws Exception {
        centerCode("a", ownerA, percent("LIVE-1", 10)).andExpect(status().isCreated());
        UUID request = UUID.randomUUID();
        UUID order = id(courseOrder("a", productA, "VNPAY", request, "LIVE-1", "p1@example.com").andExpect(status().isCreated()));
        jdbc.update("UPDATE topup_orders SET expires_at = now() + interval '1 minute' WHERE course_order_id = ?", order);
        jdbc.update("UPDATE promo_redemptions SET held_until = now() + interval '1 minute' WHERE order_id = ?", order);

        // Link cũ có thể hết hạn ngay trước khi đăng ký đơn cổng: khi đó link mới dài trọn, lượt giữ phải dài bằng.
        courseOrder("a", productA, "VNPAY", request, "LIVE-1", "p1@example.com").andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isNotEmpty());
        long checkout = Long.parseLong(jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'payment.checkout_minutes'", String.class));
        assertThat(holdMinutes(order)).isBetween(checkout - 1, checkout);
    }

    @Test
    void aResendOfADiscountedGatewayOrderCountsAgainstTheIpLimit() throws Exception {
        centerCode("a", ownerA, percent("GATE-1", 10)).andExpect(status().isCreated());
        setting("shop.orders_per_hour_per_ip", "2");
        setting("shop.orders_per_day_per_email", "1");
        String path = "/api/public/shop/orders";
        String ip = "203.0.113.20";
        Map<String, Object> request = orderBody(productA, "VNPAY", UUID.randomUUID(), "GATE-1", "gate@example.com");
        UUID order = id(publicPost("a", path, request, ip).andExpect(status().isCreated()));

        // Mỗi lần gửi lại giữ lượt thêm một đời link nên tính một lượt đặt đơn theo IP; hạn mức theo email không đụng tới.
        publicPost("a", path, request, ip).andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isNotEmpty());
        jdbc.update("UPDATE promo_redemptions SET held_until = now() + interval '1 minute' WHERE order_id = ?", order);
        String before = heldUntil(order);
        refused(publicPost("a", path, request, ip), 429, "RATE_LIMITED");
        assertThat(heldUntil(order)).isEqualTo(before);

        // Đơn không có mã không giữ gì: gửi lại không tốn hạn mức.
        String other = "203.0.113.21";
        setting("shop.orders_per_hour_per_ip", "1");
        Map<String, Object> plain = orderBody(productA, "VNPAY", UUID.randomUUID(), null, "plain@example.com");
        publicPost("a", path, plain, other).andExpect(status().isCreated());
        for (int i = 0; i < 3; i++) {
            publicPost("a", path, plain, other).andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isNotEmpty());
        }
    }

    @Test
    void refreshingThePaypalReturnAfterADeclineNeverTakesTheUseBack() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US'");
        Map<String, Object> once = scoped(percent("PP-F5", 15), "CENTER_CREDIT");
        once.put("maxUses", 1);
        moovCode(once).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-L", "https://paypal.example/approve/l"), new PaypalGateway.Checkout("PP-M", "https://paypal.example/approve/m"))
                .when(paypal).create(any());
        UUID first = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), "PP-F5").andExpect(status().isCreated())).get("order").get("id").asText());
        declines("PP-L", first);
        doReturn(new PaymentGateway.Result(PaymentGateway.Kind.FAILED, first.toString().replace("-", ""), null, null, "DECLINED")).when(paypal).query("PP-L");

        paypalReturn(first, "PP-L");
        paypalReturn(first, "PP-L");
        verify(paypal, times(1)).capture("PP-L");
        assertThat(jdbc.queryForMap("SELECT status, failure_code FROM topup_orders WHERE id = ?", first))
                .containsEntry("status", "FAILED").containsEntry("failure_code", "DECLINED");
        topup("a", ownerA, UUID.randomUUID(), "PP-F5").andExpect(status().isCreated());

        // Đơn đã hỏng mà PayPal lại báo đã thu: tiền đã về thì vẫn chốt, không capture thêm.
        captures("PP-L", first);
        paypalReturn(first, "PP-L");
        verify(paypal, times(1)).capture("PP-L");
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, first)).isEqualTo("PAID");
    }

    @Test
    void aCardDeclinedAtCaptureLeavesTheHoldAsItWas() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US'");
        moovCode(scoped(percent("PP-CARD", 15), "CENTER_CREDIT")).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-N", "https://paypal.example/approve/n")).when(paypal).create(any());
        UUID order = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), "PP-CARD").andExpect(status().isCreated())).get("order").get("id").asText());
        approvedOnly("PP-N", order);
        doReturn(new PaymentGateway.Result(PaymentGateway.Kind.DECLINED, null, null, null, "INSTRUMENT_DECLINED")).when(paypal).capture("PP-N");

        // Lượt đã hết giữ thì vẫn hết giữ; đơn còn chờ để khách chọn thẻ khác.
        lapse(order);
        String before = hold(order);
        paypalReturn(order, "PP-N");
        verify(paypal, times(1)).capture("PP-N");
        assertThat(hold(order)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT status FROM topup_orders WHERE id = ?", String.class, order)).isEqualTo("PENDING");

        // Còn giữ: hạn không bị đẩy ra, kể cả sau nhiều lượt đối soát.
        jdbc.update("UPDATE promo_redemptions SET held_until = now() + interval '1 minute' WHERE order_id = ?", order);
        before = hold(order);
        paypalReturn(order, "PP-N");
        paypalReturn(order, "PP-N");
        assertThat(hold(order)).isEqualTo(before);

        // Chưa rõ kết quả (hết giờ chờ): tiền có thể đã đi, phần giữ của lần capture ở lại tới khi tự hết hạn.
        doReturn(PaymentGateway.Result.of(PaymentGateway.Kind.INCONCLUSIVE)).when(paypal).capture("PP-N");
        paypalReturn(order, "PP-N");
        assertThat(captureMinutes(order)).isBetween(9L, 10L);
    }

    @Test
    void twoOverlappingDeclinedCapturesLeaveTheHoldAsItWasInEitherOrder() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US'");
        moovCode(scoped(percent("PP-TWO", 15), "CENTER_CREDIT")).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-T", "https://paypal.example/approve/t")).when(paypal).create(any());
        UUID order = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), "PP-TWO").andExpect(status().isCreated())).get("order").get("id").asText());

        // Lượt đã hết giữ, rồi lượt đã trả lại: hai lần capture chồng nhau đều bị từ chối, đặt lại theo thứ tự nào cũng về như cũ.
        for (boolean released : new boolean[] {false, true}) {
            for (boolean firstRestoresFirst : new boolean[] {true, false}) {
                lapse(order);
                jdbc.update("UPDATE promo_redemptions SET released_at = " + (released ? "now()" : "NULL") + " WHERE order_id = ?", order);
                String before = hold(order);
                TopupService.CaptureHold first = topups.holdForCapture("PP-T");
                TopupService.CaptureHold second = topups.holdForCapture("PP-T");
                assertThat(hold(order)).isNotEqualTo(before);
                (firstRestoresFirst ? first : second).declined().run();
                (firstRestoresFirst ? second : first).declined().run();
                assertThat(hold(order)).as("released=%s firstRestoresFirst=%s", released, firstRestoresFirst).isEqualTo(before);
            }
        }
    }

    @Test
    void aDeclinedCaptureKeepsTheHoldALaterCaptureStillStandsOn() throws Exception {
        jdbc.update("UPDATE centers SET billing_country = 'US'");
        Map<String, Object> once = scoped(percent("PP-AB", 15), "CENTER_CREDIT");
        once.put("maxUses", 1);
        UUID code = id(moovCode(once).andExpect(status().isCreated()));
        doReturn(new PaypalGateway.Checkout("PP-AB", "https://paypal.example/approve/ab")).when(paypal).create(any());
        UUID order = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), "PP-AB").andExpect(status().isCreated())).get("order").get("id").asText());
        lapse(order);

        TopupService.CaptureHold a = topups.holdForCapture("PP-AB");
        TopupService.CaptureHold b = topups.holdForCapture("PP-AB");
        a.declined().run();

        // B còn đang chạy: lượt cuối vẫn thuộc đơn này ở MỌI nơi đọc.
        refused(topup("b", ownerB, UUID.randomUUID(), "PP-AB"), 409, "PROMO_USED_UP");
        String captureUntil = jdbc.queryForObject("SELECT capture_until FROM promo_redemptions WHERE order_id = ?", OffsetDateTime.class, order).toInstant().toString();
        topup("a", ownerA, UUID.randomUUID(), "PP-AB").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROMO_HELD"))
                .andExpect(jsonPath("$.details.until").value(captureUntil));
        moovSend(HttpMethod.GET, "/api/moov-admin/promo-codes/" + code + "/redemptions", null).andExpect(jsonPath("$.items[0].status").value("HELD"));

        topups.settle(order.toString().replace("-", ""), new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, order.toString().replace("-", ""), "CAP-AB",
                jdbc.queryForObject("SELECT amount_minor FROM topup_orders WHERE id = ?", Long.class, order), "COMPLETED"), "PAYPAL_RETURN");
        assertThat(redemptionPaid(order)).isTrue();
        b.declined().run();
        assertThat(redemptionPaid(order)).isTrue();
    }

    @Test
    void aResendDuringACaptureKeepsItsLongerHoldAfterTheCardIsDeclined() throws Exception {
        centerCode("a", ownerA, percent("PPC-R", 10)).andExpect(status().isCreated());
        doReturn(new PaypalGateway.Checkout("PP-R", "https://paypal.example/approve/r")).when(paypal).create(any());
        UUID request = UUID.randomUUID();
        UUID order = id(courseOrder("a", productA, "PAYPAL", request, "PPC-R", "p1@example.com").andExpect(status().isCreated()));
        jdbc.update("UPDATE promo_redemptions SET held_until = now() + interval '1 minute' WHERE order_id = ?", order);

        TopupService.CaptureHold capture = topups.holdForCapture("PP-R");
        courseOrder("a", productA, "PAYPAL", request, "PPC-R", "p1@example.com").andExpect(status().isOk());
        String extended = heldUntil(order);
        capture.declined().run();

        assertThat(heldUntil(order)).isEqualTo(extended);
        assertThat(holdMinutes(order)).isGreaterThan(9L);
        assertThat(jdbc.queryForObject("SELECT capture_until IS NULL FROM promo_redemptions WHERE order_id = ?", Boolean.class, order)).isTrue();
    }

    @Test
    void aResendThatReadTheOrderBeforeItWasCancelledOrPaidDoesNotReviveItsHold() throws Exception {
        centerCode("a", ownerA, percent("STALE-1", 10)).andExpect(status().isCreated());
        for (String changedTo : List.of("CANCELLED", "PAID")) {
            String set = "PAID".equals(changedTo) ? "status = 'PAID', paid_at = now()" : "status = 'CANCELLED'";
            UUID request = UUID.randomUUID();
            String email = changedTo.toLowerCase() + "@example.com";
            UUID order = id(courseOrder("a", productA, "BANK_QR", request, "STALE-1", email).andExpect(status().isCreated()));
            lapse(order);
            String before = heldUntil(order);

            JsonNode replayed = changedUnderTheRequest("UPDATE course_orders SET " + set + " WHERE id = ?", order,
                    () -> body(courseOrder("a", productA, "BANK_QR", request, "STALE-1", email).andExpect(status().isOk())));

            assertThat(replayed.get("status").asText()).isEqualTo(changedTo);
            assertThat(replayed.get("transfer").isNull()).isTrue();
            assertThat(heldUntil(order)).isEqualTo(before);
        }
    }

    @Test
    void aResendNeverExtendsALiveHoldAndWinningALapsedOneBackCountsLikeANewOrder() throws Exception {
        centerCode("a", ownerA, percent("AGAIN-H", 10)).andExpect(status().isCreated());
        setting("shop.orders_per_hour_per_ip", "2");
        String path = "/api/public/shop/orders";
        String ip = "203.0.113.9";
        Map<String, Object> request = orderBody(productA, "BANK_QR", UUID.randomUUID(), "AGAIN-H", "resend@example.com");
        UUID order = id(publicPost("a", path, request, ip).andExpect(status().isCreated()));
        String heldUntil = heldUntil(order);

        // Còn giữ: gửi lặp bao nhiêu lần cũng không gia hạn và không tốn hạn mức.
        for (int i = 0; i < 3; i++) {
            JsonNode again = body(publicPost("a", path, request, ip).andExpect(status().isOk()).andExpect(jsonPath("$.transfer.qrPayload").isNotEmpty()));
            assertThat(Instant.parse(again.get("promoHeldUntil").asText())).isCloseTo(jdbc.queryForObject("SELECT held_until FROM promo_redemptions WHERE order_id = ?",
                    OffsetDateTime.class, order).toInstant(), within(1, ChronoUnit.MILLIS));
        }
        assertThat(heldUntil(order)).isEqualTo(heldUntil);

        // Hết giữ: giành lại tính một lượt đặt đơn theo IP.
        lapse(order);
        publicPost("a", path, request, ip).andExpect(status().isOk()).andExpect(jsonPath("$.transfer.qrPayload").isNotEmpty());
        assertThat(holdMinutes(order)).isBetween(58L, 60L);
        lapse(order);
        String lapsed = heldUntil(order);
        refused(publicPost("a", path, request, ip), 429, "RATE_LIMITED");
        assertThat(heldUntil(order)).isEqualTo(lapsed);

        // Và theo email: đổi IP cũng không qua được.
        setting("shop.orders_per_hour_per_ip", "1000");
        setting("shop.orders_per_day_per_email", "2");
        refused(publicPost("a", path, request, "203.0.113.10"), 429, "RATE_LIMITED");
        assertThat(heldUntil(order)).isEqualTo(lapsed);
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    /**
     * Đổi đơn trong một transaction khác đang giữ khoá dòng: request đọc bản cũ, chờ khoá, rồi mới thấy bản mới. Commit khi request đã đứng chờ.
     */
    private <T> T changedUnderTheRequest(String update, UUID order, Callable<T> request) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (PreparedStatement statement = other.prepareStatement(update)) {
                statement.setObject(1, order);
                statement.executeUpdate();
            }
            Future<T> result = pool.submit(request);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'", Long.class) < 1) {
                assertThat(System.nanoTime()).isLessThan(deadline);
                Thread.onSpinWait();
            }
            other.commit();
            return result.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    /** PayPal từ chối thu (thẻ hỏng). */
    private void declines(String paypalOrder, UUID order) {
        doReturn(new PaymentGateway.Result(PaymentGateway.Kind.FAILED, order.toString().replace("-", ""), null, null, "DECLINED")).when(paypal).capture(paypalOrder);
    }

    private ResultActions publicOrder(String suffix, UUID order, String token) throws Exception {
        return mvc.perform(get("/api/public/shop/orders/" + order).header("X-Forwarded-Host", host(suffix)).header("X-Order-Token", token)).andExpect(status().isOk());
    }

    private String heldUntil(UUID orderId) {
        return jdbc.queryForObject("SELECT held_until::text FROM promo_redemptions WHERE order_id = ?", String.class, orderId);
    }

    /** PayPal đã thu: hỏi hay capture đều báo COMPLETED với đúng số tiền của đơn. */
    private void captures(String paypalOrder, UUID order) {
        PaymentGateway.Result done = new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, order.toString().replace("-", ""), "CAP-" + paypalOrder,
                jdbc.queryForObject("SELECT amount_minor FROM topup_orders WHERE id = ?", Long.class, order), "COMPLETED");
        doReturn(done).when(paypal).capture(paypalOrder);
        doReturn(done).when(paypal).query(paypalOrder);
    }

    /** Khách đã bấm đồng ý ở PayPal nhưng chưa ai capture. */
    private void approvedOnly(String paypalOrder, UUID order) {
        doReturn(new PaymentGateway.Result(PaymentGateway.Kind.INCONCLUSIVE, order.toString().replace("-", ""), null, null, "APPROVED")).when(paypal).query(paypalOrder);
    }

    private void paypalReturn(UUID order, String token) throws Exception {
        mvc.perform(get("/api/public/payments/paypal/return/" + order).param("token", token)).andExpect(status().is3xxRedirection());
    }

    private void lapse(UUID orderId) {
        jdbc.update("UPDATE promo_redemptions SET held_until = now() - interval '1 second' WHERE order_id = ?", orderId);
    }

    /** Hạn giữ, mốc trả lại và hạn của lần capture, như đang ghi. */
    private String hold(UUID orderId) {
        return jdbc.queryForObject("SELECT held_until::text || ' ' || coalesce(released_at::text, '-') || ' ' || coalesce(capture_until::text, '-')"
                + " FROM promo_redemptions WHERE order_id = ?", String.class, orderId);
    }

    private long captureMinutes(UUID orderId) {
        return jdbc.queryForObject("SELECT ceil(extract(epoch FROM capture_until - now()) / 60)::bigint FROM promo_redemptions WHERE order_id = ?", Long.class, orderId);
    }

    private long holdMinutes(UUID orderId) {
        return jdbc.queryForObject("SELECT ceil(extract(epoch FROM held_until - now()) / 60)::bigint FROM promo_redemptions WHERE order_id = ?", Long.class, orderId);
    }

    private UUID connectFeed() throws Exception {
        send(HttpMethod.PUT, "a", ownerA, "/api/admin/payment-accounts/bank-feed", Map.of("provider", "sepay", "secret", FEED_KEY)).andExpect(status().isOk());
        return jdbc.queryForObject("SELECT id FROM center_bank_feeds", UUID.class);
    }

    /** SePay báo một giao dịch tiền vào mang mã của đơn. */
    private void transferred(UUID feed, UUID order, long amount) throws Exception {
        String ref = jdbc.queryForObject("SELECT ref FROM course_orders WHERE id = ?", String.class, order);
        Map<String, Object> tx = new HashMap<>(Map.of("id", 9001, "gateway", "Vietcombank", "transactionDate", "2026-12-10 11:08:33", "accountNumber", "0123456789",
                "content", "MOOV " + ref, "transferType", "in", "transferAmount", amount, "referenceCode", "FT9001"));
        mvc.perform(request(HttpMethod.POST, "/api/public/payments/bank-feed/" + feed).header("Authorization", "Apikey " + FEED_KEY)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(tx))).andExpect(status().isOk());
    }

    private ResultActions buyerCancel(String suffix, UUID order, String token) throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.POST, "/api/public/shop/orders/" + order + "/cancel").header("X-Forwarded-Host", host(suffix))
                .header("Origin", ORIGIN).header("X-Client-IP", "198.51.100." + (ips.incrementAndGet() % 250 + 1));
        return mvc.perform(token == null ? builder : builder.header("X-Order-Token", token));
    }

    private record Parent(StudentFixtures.Browser student, Cookie pm) {
    }

    /** Học sinh có khoá ở trung tâm A, đã mở chế độ phụ huynh. */
    private Parent parent(String email) throws Exception {
        StudentFixtures.Browser student = new StudentFixtures(mvc, jdbc, outbox).login(email, null);
        UUID course = jdbc.queryForObject("SELECT id FROM courses WHERE center_id = ? LIMIT 1", UUID.class, centerA);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), centerA, course);
        jdbc.update("DELETE FROM email_outbox");
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        // Đăng nhập học sinh xoá bộ đếm: đặt lại trần cao cho phần còn lại của test.
        setting("promo.checks_per_minute", "1000");
        return new Parent(student, new Cookie("moov_pm", token));
    }

    private ResultActions asParent(Parent parent, String path, Object body) throws Exception {
        return mvc.perform(request(HttpMethod.POST, path).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(parent.student().access(), parent.student().device(), parent.pm())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions diamonds(Parent parent, int pack, UUID requestId, String code) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("credits", pack, "requestId", requestId));
        if (code != null) {
            body.put("promoCode", code);
        }
        return asParent(parent, "/api/student/parent/ai-credit/orders", body);
    }

    private ResultActions diamondQuote(Parent parent, int pack, String code) throws Exception {
        return asParent(parent, "/api/student/parent/ai-credit/promo-quote", Map.of("credits", pack, "code", code));
    }

    private ResultActions send(HttpMethod method, String suffix, Cookie by, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    private ResultActions moovSend(HttpMethod method, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path).header("Origin", ORIGIN).cookie(admin);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    private ResultActions moovCode(Map<String, Object> body) throws Exception {
        return moovSend(HttpMethod.POST, "/api/moov-admin/promo-codes", body);
    }

    private ResultActions centerCode(String suffix, Cookie by, Map<String, Object> body) throws Exception {
        return send(HttpMethod.POST, suffix, by, "/api/admin/shop/promo-codes", body);
    }

    private static Map<String, Object> percent(String code, int percent) {
        return new HashMap<>(Map.of("code", code, "discountType", "PERCENT", "percent", percent));
    }

    private static Map<String, Object> amountVnd(String code, long amount) {
        return new HashMap<>(Map.of("code", code, "discountType", "AMOUNT", "amountVnd", amount));
    }

    private static Map<String, Object> scoped(Map<String, Object> body, String scope) {
        body.put("scope", scope);
        return body;
    }

    private ResultActions publicPost(String suffix, String path, Object body) throws Exception {
        return publicPost(suffix, path, body, "198.51.100." + (ips.incrementAndGet() % 250 + 1));
    }

    private ResultActions publicPost(String suffix, String path, Object body, String ip) throws Exception {
        return mvc.perform(request(HttpMethod.POST, path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).header("X-Client-IP", ip)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions courseQuote(String suffix, UUID product, String provider, String code) throws Exception {
        return publicPost(suffix, "/api/public/shop/promo-quote", Map.of("productId", product, "provider", provider, "code", code));
    }

    private ResultActions courseQuoteFrom(String suffix, UUID product, String code, String ip) throws Exception {
        return publicPost(suffix, "/api/public/shop/promo-quote", Map.of("productId", product, "provider", "BANK_QR", "code", code), ip);
    }

    private static Map<String, Object> orderBody(UUID product, String provider, UUID requestId, String code, String email) {
        Map<String, Object> body = new HashMap<>(Map.of("productId", product, "email", email, "childName", "Minh An", "locale", "vi", "provider", provider,
                "acceptTerms", true, "requestId", requestId, "country", "VN"));
        if (code != null) {
            body.put("promoCode", code);
        }
        return body;
    }

    private ResultActions courseOrder(String suffix, UUID product, String provider, UUID requestId, String code, String email) throws Exception {
        return publicPost(suffix, "/api/public/shop/orders", orderBody(product, provider, requestId, code, email));
    }

    private ResultActions courseOrderFrom(String suffix, String code, String ip) throws Exception {
        return publicPost(suffix, "/api/public/shop/orders", orderBody(productA, "BANK_QR", UUID.randomUUID(), code, "guess@example.com"), ip);
    }

    private ResultActions markPaid(String suffix, Cookie by, UUID order) throws Exception {
        return send(HttpMethod.POST, suffix, by, "/api/admin/shop/orders/" + order + "/mark-paid", null);
    }

    private ResultActions topup(String suffix, Cookie by, UUID requestId, String code) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("credits", credits, "requestId", requestId));
        if (code != null) {
            body.put("promoCode", code);
        }
        return send(HttpMethod.POST, suffix, by, "/api/admin/topups", body);
    }

    private ResultActions topupQuote(String suffix, Cookie by, String code) throws Exception {
        return send(HttpMethod.POST, suffix, by, "/api/admin/topups/promo-quote", Map.of("credits", credits, "code", code));
    }

    private ResultActions ipn(Map<String, String> params) throws Exception {
        MockHttpServletRequestBuilder builder = get("/api/public/payments/vnpay/ipn").header("X-Client-IP", VNPAY_IP);
        params.forEach(builder::param);
        return mvc.perform(builder);
    }

    /** IPN của cổng VNPAY riêng của trung tâm B, ký bằng khoá của họ. */
    private ResultActions centerIpn(UUID center, UUID payment, long amountMinor) throws Exception {
        Map<String, String> params = new HashMap<>(VnPayTestSupport.signed(payment, amountMinor, "00", "00"));
        params.remove("vnp_SecureHash");
        params.put("vnp_TmnCode", TMN_B);
        String query = VnPayLibrary.signedQuery(params, HASH_B);
        params.put("vnp_SecureHash", query.substring(query.indexOf("vnp_SecureHash=") + "vnp_SecureHash=".length()));
        MockHttpServletRequestBuilder builder = get("/api/public/payments/centers/" + center + "/vnpay/ipn").header("X-Client-IP", VNPAY_IP);
        params.forEach(builder::param);
        return mvc.perform(builder);
    }

    private <T> List<T> parallel(int times, Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(times);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < times; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID product(String suffix, Cookie owner, String sku, String title) throws Exception {
        UUID course = id(send(HttpMethod.POST, suffix, owner, "/api/admin/courses", Map.of("title", title)).andExpect(status().isCreated()));
        Map<String, Object> product = new HashMap<>(Map.of("sku", sku, "kind", "SINGLE", "name", title, "durationMonths", 6, "priceVnd", PRICE_VND,
                "priceUsdCents", 2400, "active", true, "sortOrder", 0, "courseIds", List.of(course)));
        return id(send(HttpMethod.POST, suffix, owner, "/api/admin/shop/products", product).andExpect(status().isCreated()));
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, role, "ACTIVE");
        return staff.login(email);
    }

    private static void refused(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }

    private static void notFound(ResultActions result) throws Exception {
        refused(result, 404, "PROMO_NOT_FOUND");
    }

    private static void invalid(ResultActions result, String field) throws Exception {
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROMO_INVALID")).andExpect(jsonPath("$.details.field").value(field));
    }

    private boolean redemptionPaid(UUID orderId) {
        return jdbc.queryForObject("SELECT paid_at IS NOT NULL FROM promo_redemptions WHERE order_id = ?", Boolean.class, orderId);
    }

    private void setting(String key, String value) {
        jdbc.update("UPDATE platform_settings SET value = ?::jsonb WHERE key = ?", value, key);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private UUID id(ResultActions result) throws Exception {
        return UUID.fromString(body(result).get("id").asText());
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
