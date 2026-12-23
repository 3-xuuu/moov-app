package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.payment.VietQr;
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
 * Tài khoản nhận chuyển khoản và đơn VietQR (Nhóm 11, K2): chỉ OWNER đặt, chỉ chọn ngân hàng trong danh sách, trung tâm A không đụng được dữ liệu của B,
 * đơn chuyển khoản chụp tài khoản lúc tạo và có mã QR hợp lệ, chưa đặt tài khoản thì cửa hàng không nhận đơn chuyển khoản.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BankAccountIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID productA;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email', 'shop.public_reads_per_minute')");
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        UUID centerB = staff.createCenter("center-b");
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
    }

    @Test
    void onlyTheOwnerSetsTheAccountFromTheBankListAndItIsPerCenter() throws Exception {
        mvc.perform(get("/api/admin/payment-accounts").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bank").isEmpty()).andExpect(jsonPath("$.banks.length()").value(org.hamcrest.Matchers.greaterThan(20)));

        setBank("a", teacherA, "VCB", "0123456789", "NGUYEN VAN A").andExpect(status().isForbidden());
        setBank("a", ownerB, "VCB", "0123456789", "NGUYEN VAN A").andExpect(status().isForbidden());
        setBank("a", ownerA, "KHONGCO", "0123456789", "NGUYEN VAN A").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BANK_INVALID"));
        setBank("a", ownerA, "VCB", "12ab", "NGUYEN VAN A").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACCOUNT_NUMBER_INVALID"));
        setBank("a", ownerA, "VCB", "0123456789", "x").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACCOUNT_NAME_INVALID"));
        setBank("a", ownerA, "VCB", "0123456789", "xem tai http://x.com").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACCOUNT_NAME_INVALID"));
        assertThat(count("center_payment_accounts")).isZero();

        setBank("a", ownerA, "VCB", "0123 456 789", "NGUYEN VAN A").andExpect(status().isOk())
                .andExpect(jsonPath("$.bankName").value("Vietcombank")).andExpect(jsonPath("$.accountNumber").value("0123456789"));
        setBank("a", ownerA, "ACB", "9876543210", "CONG TY A").andExpect(status().isOk());
        assertThat(count("center_payment_accounts")).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT bank_code, bank_bin, account_number FROM center_payment_accounts"))
                .containsEntry("bank_code", "ACB").containsEntry("bank_bin", "970416").containsEntry("account_number", "9876543210");
        // Nhật ký chỉ có ngân hàng và 4 số cuối, không có số tài khoản.
        List<String> payloads = jdbc.queryForList("SELECT payload::text FROM audit_log WHERE action = 'payment.bank_account_set' ORDER BY id", String.class);
        assertThat(payloads).hasSize(2).allSatisfy(p -> assertThat(p).doesNotContain("9876543210").doesNotContain("0123456789"));
        assertThat(payloads.get(1)).contains("3210");
        // Trung tâm B không thấy tài khoản của A.
        mvc.perform(get("/api/admin/payment-accounts").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(jsonPath("$.bank").isEmpty());

        mvc.perform(delete("/api/admin/payment-accounts/bank").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerB)).andExpect(status().isForbidden());
        assertThat(count("center_payment_accounts")).isEqualTo(1);
        mvc.perform(delete("/api/admin/payment-accounts/bank").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/payment-accounts/bank").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isNoContent());
        assertThat(count("center_payment_accounts")).isZero();
    }

    @Test
    void theShopListsNoMethodWhileTheCenterCannotIssueCodesAndTheRetailCenterAlsoListsTheGateways() throws Exception {
        setBank("a", ownerA, "VCB", "0123456789", "NGUYEN VAN A").andExpect(status().isOk());
        jdbc.update("UPDATE centers SET code_issuing_blocked = true WHERE id = ?", centerA);
        mvc.perform(get("/api/public/shop/payment-methods").header("X-Forwarded-Host", host("a"))).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("UPDATE centers SET code_issuing_blocked = false, credit_balance = 0 WHERE id = ?", centerA);
        mvc.perform(get("/api/public/shop/payment-methods").header("X-Forwarded-Host", host("a"))).andExpect(jsonPath("$.length()").value(0));
        // Trung tâm bán lẻ của Moov không trừ credit: còn mở khi hết credit, và có thêm VNPAY (cổng của Moov đã cấu hình ở test).
        jdbc.update("UPDATE centers SET shop_credit_exempt = true WHERE id = ?", centerA);
        mvc.perform(get("/api/public/shop/payment-methods").header("X-Forwarded-Host", host("a"))).andExpect(jsonPath("$[?(@ == 'BANK_QR')]").exists())
                .andExpect(jsonPath("$[?(@ == 'VNPAY')]").exists());
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        mvc.perform(get("/api/public/shop/payment-methods").header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void theOrderListShowsWhichAccountEachTransferOrderPointsTo() throws Exception {
        setBank("a", ownerA, "VCB", "0123456789", "NGUYEN VAN A").andExpect(status().isOk());
        order(productA, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated());
        setBank("a", ownerA, "ACB", "9876543210", "CONG TY A").andExpect(status().isOk());
        order(productA, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated());
        List<String> labels = jdbc.queryForList("SELECT transfer_bank_name || ' ' || right(transfer_account_no, 4) FROM course_orders ORDER BY created_at", String.class);
        assertThat(labels).containsExactly("Vietcombank 6789", "ACB 3210");
        mvc.perform(get("/api/admin/shop/orders").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(jsonPath("$.items[?(@.transferAccount == 'Vietcombank ••6789')]").exists())
                .andExpect(jsonPath("$.items[?(@.transferAccount == 'ACB ••3210')]").exists());
    }

    @Test
    void changesAreRateLimited() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'payment.bank_account_changes_per_hour'");
        setBank("a", ownerA, "VCB", "0123456789", "A").andExpect(status().isBadRequest());
        setBank("a", ownerA, "VCB", "0123456789", "NGUYEN VAN A").andExpect(status().isOk());
        setBank("a", ownerA, "VCB", "0123456780", "NGUYEN VAN A").andExpect(status().isOk());
        setBank("a", ownerA, "VCB", "0123456781", "NGUYEN VAN A").andExpect(status().isTooManyRequests());
    }

    @Test
    void withoutAnAccountTheShopRefusesBankTransferOrdersAndListsNoMethod() throws Exception {
        mvc.perform(get("/api/public/shop/payment-methods").header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        order(productA, "BANK_QR", UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        assertThat(count("course_orders")).isZero();

        setBank("a", ownerA, "VCB", "0123456789", "NGUYEN VAN A").andExpect(status().isOk());
        mvc.perform(get("/api/public/shop/payment-methods").header("X-Forwarded-Host", host("a"))).andExpect(jsonPath("$[0]").value("BANK_QR")).andExpect(jsonPath("$.length()").value(1));
        order(productA, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated());
    }

    @Test
    void aTransferOrderHasAValidQrAndKeepsTheAccountItWasCreatedWith() throws Exception {
        setBank("a", ownerA, "VCB", "0123456789", "NGUYEN VAN A").andExpect(status().isOk());
        UUID request = UUID.randomUUID();
        JsonNode created = body(order(productA, "BANK_QR", request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.transfer.bankName").value("Vietcombank")).andExpect(jsonPath("$.transfer.accountNumber").value("0123456789"))
                .andExpect(jsonPath("$.transfer.accountName").value("NGUYEN VAN A")).andExpect(jsonPath("$.transfer.amountVnd").value(599_000))
                .andExpect(jsonPath("$.paymentUrl").isEmpty()));
        String ref = created.get("ref").asText();
        JsonNode transfer = created.get("transfer");
        assertThat(transfer.get("content").asText()).isEqualTo("MOOV" + ref);
        // Mã QR: đúng chuỗi VietQR của tài khoản, số tiền và nội dung của đơn.
        assertThat(transfer.get("qrPayload").asText()).isEqualTo(VietQr.payload("970436", "0123456789", 599_000, "MOOV" + ref));

        // Đổi tài khoản sau đó: đơn đang chờ giữ tài khoản cũ, đơn mới dùng tài khoản mới.
        setBank("a", ownerA, "ACB", "9876543210", "CONG TY A").andExpect(status().isOk());
        UUID orderId = UUID.fromString(created.get("id").asText());
        String token = created.get("accessToken").asText();
        mvc.perform(get("/api/public/shop/orders/" + orderId).header("X-Forwarded-Host", host("a")).header("X-Order-Token", token))
                .andExpect(jsonPath("$.transfer.accountNumber").value("0123456789")).andExpect(jsonPath("$.transfer.bankName").value("Vietcombank"));
        JsonNode replay = body(order(productA, "BANK_QR", request).andExpect(status().isOk()));
        assertThat(replay.get("transfer").get("accountNumber").asText()).isEqualTo("0123456789");
        JsonNode second = body(order(productA, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated()));
        assertThat(second.get("transfer").get("accountNumber").asText()).isEqualTo("9876543210");

        // Đã trả thì không còn hiện thông tin chuyển khoản; đơn qua cổng không có.
        mvc.perform(post("/api/admin/shop/orders/" + orderId + "/mark-paid").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)).andExpect(status().isOk());
        mvc.perform(get("/api/public/shop/orders/" + orderId).header("X-Forwarded-Host", host("a")).header("X-Order-Token", token))
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.transfer").isEmpty());
        // Đơn quá hạn không hiện QR.
        jdbc.update("UPDATE course_orders SET expires_at = now() - interval '1 hour' WHERE id = ?", UUID.fromString(second.get("id").asText()));
        mvc.perform(get("/api/public/shop/orders/" + second.get("id").asText()).header("X-Forwarded-Host", host("a")).header("X-Order-Token", second.get("accessToken").asText()))
                .andExpect(jsonPath("$.status").value("EXPIRED")).andExpect(jsonPath("$.transfer").isEmpty());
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
