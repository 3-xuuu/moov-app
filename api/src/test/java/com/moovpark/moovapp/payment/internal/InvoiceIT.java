package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.invoice.InvoiceBuyer;
import com.moovpark.moovapp.invoice.InvoiceDetails;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Yêu cầu xuất hoá đơn (Nhóm 16, P2): điền lúc tạo đơn hay sau khi trả ở cả ba loại đơn; người bán chỉ thấy đơn đã trả và chỉ đơn của mình; thư; dữ
 * liệu người mua không nằm bản rõ ở đâu. Trung tâm A là trung tâm bán lẻ của Moov (cổng Moov), trung tâm B bán bằng chuyển khoản.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class InvoiceIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String VNPAY_IP = "203.0.113.10";
    private static final long PRICE_VND = 599_000;
    private static final String NAME = "Cong ty TNHH Bi Mat Zeta";
    private static final String TAX = "0312345678-001";
    private static final String ADDRESS = "99 Duong Rieng Tu";
    private static final String BUYER = "ketoan-zeta@example.com";
    private static final String NOTE = "ghi chu kin cua zeta";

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
    UUID productB;
    int credits;
    long topupVnd;
    private List<Map<String, Object>> defaults;

    @BeforeEach
    void setUp() throws Exception {
        defaults = jdbc.queryForList("SELECT key, value::text AS value FROM platform_settings WHERE key LIKE 'invoice.%' OR key LIKE 'promo.%'"
                + " OR key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email', 'shop.public_reads_per_minute', 'topup.orders_per_hour', 'ai.orders_per_hour')");
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        // Các test dùng chung một email người mua: bộ đếm theo người nhận không được mang sang test sau.
        jdbc.update("DELETE FROM rate_limits WHERE limit_key LIKE 'invoice-%'");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email',"
                + " 'shop.public_reads_per_minute', 'topup.orders_per_hour', 'ai.orders_per_hour', 'promo.checks_per_minute', 'invoice.saves_per_hour')");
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
        productA = product("a", ownerA, "P-1", "Sân khấu Khối");
        productB = product("b", ownerB, "P-1", "STEAM 1");
        credits = json.readTree(jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'topup.packages'", String.class)).get(0).asInt();
        topupVnd = credits * Long.parseLong(jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = 'topup.vnd_per_credit'", String.class));
        jdbc.update("DELETE FROM email_outbox");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        defaults.forEach(row -> setting((String) row.get("key"), (String) row.get("value")));
    }

    // ── Đơn mua khoá: trung tâm là người bán ──────────────────────────────────

    @Test
    void theSellerSeesACourseRequestOnlyOnceTheOrderIsPaidAndIsToldOnce() throws Exception {
        Order order = courseOrder("a", productA, "BANK_QR", company());
        publicOrder("a", order).andExpect(jsonPath("$.invoice.status").value("REQUESTED")).andExpect(jsonPath("$.invoice.canRequest").value(true));
        sellerList("a", ownerA).andExpect(jsonPath("$.total").value(0));
        assertThat(mails("invoice-requested")).isEmpty();
        UUID request = requestId(order.id());
        refused(sellerGet("a", ownerA, request), 404, "INVOICE_NOT_FOUND");
        refused(issue("a", ownerA, request, "1C26/1", null), 404, "INVOICE_NOT_FOUND");
        refused(reject("a", ownerA, request, "Sai tên"), 404, "INVOICE_NOT_FOUND");

        markPaid("a", ownerA, order.id()).andExpect(status().isOk());
        markPaid("a", ownerA, order.id()).andExpect(status().isOk());
        sellerList("a", ownerA).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].orderId").value(order.id().toString()))
                .andExpect(jsonPath("$.items[0].amountMinor").value(PRICE_VND * 100)).andExpect(jsonPath("$.items[0].status").value("REQUESTED"))
                .andExpect(jsonPath("$.items[0].description").value("Sân khấu Khối")).andExpect(jsonPath("$.items[0].name").doesNotExist());
        sellerGet("a", ownerA, request).andExpect(jsonPath("$.buyer.name").value(NAME)).andExpect(jsonPath("$.buyer.taxCode").value(TAX))
                .andExpect(jsonPath("$.buyer.address").value(ADDRESS)).andExpect(jsonPath("$.buyer.email").value(BUYER)).andExpect(jsonPath("$.buyer.note").value(NOTE));
        assertThat(mails("invoice-requested")).singleElement().satisfies(mail -> {
            assertThat(mail.get("to_email")).isEqualTo("owner-a@example.com");
            assertThat(payload(mail).get("orderRef").asText()).isEqualTo(order.ref());
            assertThat(payload(mail).get("adminUrl").asText()).startsWith("https://center-a.").endsWith("/admin/shop/invoices");
        });
        // Trung tâm A trống không có thư nào ở trung tâm khác; Moov không thấy đơn của trung tâm.
        sellerList("b", ownerB).andExpect(jsonPath("$.total").value(0));
        moov(HttpMethod.GET, "/api/moov-admin/invoices", null).andExpect(jsonPath("$.total").value(0));
        refused(moov(HttpMethod.GET, "/api/moov-admin/invoices/" + request, null), 404, "INVOICE_NOT_FOUND");
        refused(moov(HttpMethod.POST, "/api/moov-admin/invoices/" + request + "/issue", Map.of("invoiceNo", "1C26/1", "detailsVersion", 1)), 404, "INVOICE_NOT_FOUND");
    }

    @Test
    void aBuyerWithdrawsTheRequestOfAnUnpaidCourseOrderAndTheSellerNeverHearsOfIt() throws Exception {
        Order order = courseOrder("b", productB, "BANK_QR", company());

        withdraw("b", new Order(order.id(), order.ref(), "sai-token")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        withdraw("b", new Order(order.id(), order.ref(), null)).andExpect(status().isNotFound());
        withdraw("a", order).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        assertThat(count("invoice_requests")).isEqualTo(1);

        withdraw("b", order).andExpect(status().isNoContent()).andExpect(header().string("Cache-Control", "no-store"));
        assertThat(count("invoice_requests")).isZero();
        withdraw("b", order).andExpect(status().isNoContent());

        markPaid("b", ownerB, order.id()).andExpect(status().isOk());
        sellerList("b", ownerB).andExpect(jsonPath("$.total").value(0));
        assertThat(mails("invoice-requested")).isEmpty();
    }

    @Test
    void theRequestOfAPaidOrCancelledOrderCannotBeWithdrawn() throws Exception {
        Order paid = courseOrder("b", productB, "BANK_QR", company());
        markPaid("b", ownerB, paid.id()).andExpect(status().isOk());
        refused(withdraw("b", paid), 409, "ORDER_ALREADY_PAID");

        Order cancelled = courseOrder("b", productB, "BANK_QR", company());
        send(HttpMethod.POST, "b", ownerB, "/api/admin/shop/orders/" + cancelled.id() + "/cancel", null).andExpect(status().isOk());
        refused(withdraw("b", cancelled), 409, "INVOICE_NOT_AVAILABLE");

        assertThat(count("invoice_requests")).isEqualTo(2);
        sellerList("b", ownerB).andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void aBuyerCanAskAfterPayingButOnlyInsideTheWindow() throws Exception {
        Order order = courseOrder("a", productA, "BANK_QR", null);
        publicOrder("a", order).andExpect(jsonPath("$.invoice.status").doesNotExist()).andExpect(jsonPath("$.invoice.canRequest").value(true));
        markPaid("a", ownerA, order.id()).andExpect(status().isOk());
        assertThat(mails("invoice-requested")).isEmpty();

        save("a", order, company()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(jsonPath("$.canRequest").value(true)).andExpect(jsonPath("$.name").doesNotExist());
        sellerList("a", ownerA).andExpect(jsonPath("$.total").value(1));
        assertThat(mails("invoice-requested")).hasSize(1);
        // Sửa yêu cầu đang chờ: ghi đè, không báo lại.
        Map<String, Object> changed = company();
        changed.put("name", "Ten moi");
        save("a", order, changed).andExpect(status().isOk());
        sellerGet("a", ownerA, requestId(order.id())).andExpect(jsonPath("$.buyer.name").value("Ten moi"));
        assertThat(mails("invoice-requested")).hasSize(1);
        assertThat(count("invoice_requests")).isEqualTo(1);

        jdbc.update("UPDATE course_orders SET paid_at = now() - interval '8 days' WHERE id = ?", order.id());
        publicOrder("a", order).andExpect(jsonPath("$.invoice.canRequest").value(false));
        refused(save("a", order, company()), 409, "INVOICE_WINDOW_CLOSED");
        setting("invoice.request_window_days", "9");
        save("a", order, company()).andExpect(status().isOk());
    }

    @Test
    void anIssuedRequestIsLockedAndARejectedOneComesBack() throws Exception {
        Order order = courseOrder("a", productA, "BANK_QR", company());
        markPaid("a", ownerA, order.id()).andExpect(status().isOk());
        UUID request = requestId(order.id());

        refused(reject("a", ownerA, request, "Xem https://evil.example/x"), 400, "INVOICE_DETAILS_INVALID");
        refused(reject("a", ownerA, request, "Gọi 0901234567"), 400, "INVOICE_DETAILS_INVALID");
        refused(reject("a", ownerA, request, "  "), 400, "INVOICE_DETAILS_INVALID");
        reject("a", ownerA, request, "Sai mã số thuế").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        reject("a", ownerA, request, "Sai mã số thuế").andExpect(status().isOk());
        assertThat(mails("invoice-rejected")).singleElement().satisfies(mail -> {
            assertThat(mail.get("to_email")).isEqualTo(BUYER);
            assertThat(payload(mail).get("reason").asText()).isEqualTo("Sai mã số thuế");
            assertThat(payload(mail).get("centerName").asText()).isNotBlank();
        });
        publicOrder("a", order).andExpect(jsonPath("$.invoice.status").value("REJECTED")).andExpect(jsonPath("$.invoice.rejectReason").value("Sai mã số thuế"))
                .andExpect(jsonPath("$.invoice.canRequest").value(true));

        save("a", order, company()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REQUESTED")).andExpect(jsonPath("$.rejectReason").doesNotExist());
        assertThat(mails("invoice-requested")).hasSize(2);

        refused(issue("a", ownerA, request, "1C26 <b>", null), 400, "INVOICE_DETAILS_INVALID");
        refused(issue("a", ownerA, request, "x".repeat(33), null), 400, "INVOICE_DETAILS_INVALID");
        refused(issue("a", ownerA, request, "1C26/1", "http://example.com/i"), 400, "INVOICE_DETAILS_INVALID");
        refused(issue("a", ownerA, request, "1C26/1", "javascript:alert(1)"), 400, "INVOICE_DETAILS_INVALID");
        refused(issue("a", ownerA, request, "1C26/1", "https://user@evil.example/i"), 400, "INVOICE_DETAILS_INVALID");
        refused(issue("a", ownerA, request, "1C26/1", "https://example.com/" + "a".repeat(500)), 400, "INVOICE_DETAILS_INVALID");
        issue("a", ownerA, request, "1C26/0001", "https://einvoice.example/i?id=1").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ISSUED"));
        issue("a", ownerA, request, "1C26/0001", "https://einvoice.example/i?id=1").andExpect(status().isOk());
        // Link chỉ ở trang đơn, không bao giờ vào thư của đơn do trung tâm bán.
        publicOrder("a", order).andExpect(jsonPath("$.invoice.invoiceNo").value("1C26/0001"))
                .andExpect(jsonPath("$.invoice.invoiceUrl").value("https://einvoice.example/i?id=1")).andExpect(jsonPath("$.invoice.canRequest").value(false));
        assertThat(mails("invoice-issued")).singleElement().satisfies(mail -> {
            assertThat(payload(mail).get("invoiceNo").asText()).isEqualTo("1C26/0001");
            assertThat(payload(mail).has("invoiceUrl")).isFalse();
            assertThat(mail.get("payload").toString()).doesNotContain("einvoice.example");
        });
        refused(save("a", order, company()), 409, "INVOICE_ALREADY_ISSUED");
        refused(reject("a", ownerA, request, "Đổi ý"), 409, "INVOICE_ALREADY_ISSUED");
        // Sửa số gõ nhầm: người mua nhận thư mới.
        issue("a", ownerA, request, "1C26/0002", null).andExpect(jsonPath("$.invoiceNo").value("1C26/0002")).andExpect(jsonPath("$.invoiceUrl").doesNotExist());
        assertThat(mails("invoice-issued")).hasSize(2);

        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_type = 'invoice_request' ORDER BY id", String.class))
                .containsExactly("invoice.reject", "invoice.issue", "invoice.issue");
    }

    @Test
    void aCenterCannotFloodOneAddressWithResultMails() throws Exception {
        setting("invoice.mails_per_recipient_per_hour", "2");
        Order first = courseOrder("a", productA, "BANK_QR", company());
        Order second = courseOrder("b", productB, "BANK_QR", company());
        markPaid("a", ownerA, first.id()).andExpect(status().isOk());
        markPaid("b", ownerB, second.id()).andExpect(status().isOk());
        reject("a", ownerA, requestId(first.id()), "Lần một").andExpect(status().isOk());
        reject("a", ownerA, requestId(first.id()), "Lần hai").andExpect(status().isOk());
        // Đếm theo người nhận, nên đổi đơn hay trung tâm cũng không gửi thêm được; lần đó vẫn được ghi, chỉ không có thư và phản hồi nói rõ.
        reject("b", ownerB, requestId(second.id()), "Lần ba").andExpect(status().isOk()).andExpect(jsonPath("$.buyerNotified").value(false));
        issue("a", ownerA, requestId(first.id()), "1C26/1", null).andExpect(status().isOk()).andExpect(jsonPath("$.buyerNotified").value(false));
        assertThat(jdbc.queryForList("SELECT status FROM invoice_requests ORDER BY status", String.class)).containsExactly("ISSUED", "REJECTED");
        assertThat(mails("invoice-rejected")).hasSize(2);
        assertThat(mails("invoice-issued")).isEmpty();
    }

    @Test
    void everyResultIsSavedButOnlyTenMailsAnHourReachOneBuyer() throws Exception {
        Order order = courseOrder("a", productA, "BANK_QR", company());
        markPaid("a", ownerA, order.id()).andExpect(status().isOk());
        UUID request = requestId(order.id());
        for (int i = 1; i <= 11; i++) {
            reject("a", ownerA, request, "Cần sửa, lần " + (char) ('a' + i)).andExpect(status().isOk()).andExpect(jsonPath("$.buyerNotified").value(i <= 10));
        }
        assertThat(jdbc.queryForObject("SELECT reject_reason FROM invoice_requests", String.class)).isEqualTo("Cần sửa, lần l");
        assertThat(mails("invoice-rejected")).hasSize(10);
        // Danh sách và chi tiết không nói gì về thư: chỉ phản hồi của chính lần xử lý.
        sellerGet("a", ownerA, request).andExpect(jsonPath("$.request.buyerNotified").isEmpty());
    }

    @Test
    void theSellerCannotHandleDetailsTheBuyerChangedSinceTheyLooked() throws Exception {
        Order order = courseOrder("a", productA, "BANK_QR", company());
        markPaid("a", ownerA, order.id()).andExpect(status().isOk());
        UUID request = requestId(order.id());
        sellerGet("a", ownerA, request).andExpect(jsonPath("$.detailsVersion").value(1));
        Map<String, Object> changed = company();
        changed.put("name", "Ten moi");
        save("a", order, changed).andExpect(status().isOk());
        sellerGet("a", ownerA, request).andExpect(jsonPath("$.detailsVersion").value(2));

        refused(handle("a", ownerA, request, "issue", Map.of("invoiceNo", "1C26/1", "detailsVersion", 1)), 409, "INVOICE_CHANGED");
        refused(handle("a", ownerA, request, "reject", Map.of("reason", "Sai tên", "detailsVersion", 1)), 409, "INVOICE_CHANGED");
        handle("a", ownerA, request, "issue", Map.of("invoiceNo", "1C26/1")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForMap("SELECT status, invoice_no, reject_reason FROM invoice_requests"))
                .containsEntry("status", "REQUESTED").containsEntry("invoice_no", null).containsEntry("reject_reason", null);
        assertThat(mails("invoice-issued")).isEmpty();
        assertThat(mails("invoice-rejected")).isEmpty();

        handle("a", ownerA, request, "issue", Map.of("invoiceNo", "1C26/1", "detailsVersion", 2)).andExpect(status().isOk());
    }

    @Test
    void theOtherCenterAndTeachersCannotTouchARequest() throws Exception {
        Order order = courseOrder("a", productA, "BANK_QR", company());
        markPaid("a", ownerA, order.id()).andExpect(status().isOk());
        UUID request = requestId(order.id());

        refused(sellerGet("b", ownerB, request), 404, "INVOICE_NOT_FOUND");
        refused(issue("b", ownerB, request, "B-1", null), 404, "INVOICE_NOT_FOUND");
        refused(reject("b", ownerB, request, "Không"), 404, "INVOICE_NOT_FOUND");
        // Chủ trung tâm B gọi qua host của A không phải thành viên.
        sellerList("a", ownerB).andExpect(status().isForbidden());
        sellerList("a", teacherA).andExpect(status().isForbidden());
        sellerGet("a", teacherA, request).andExpect(status().isForbidden());
        send(HttpMethod.GET, "a", teacherA, "/api/admin/shop/invoices/settings", null).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT status FROM invoice_requests", String.class)).isEqualTo("REQUESTED");

        // Trạng thái lọc: hai trung tâm không lẫn, trạng thái lạ bị từ chối.
        send(HttpMethod.GET, "a", ownerA, "/api/admin/shop/invoices?status=ISSUED", null).andExpect(jsonPath("$.total").value(0));
        send(HttpMethod.GET, "a", ownerA, "/api/admin/shop/invoices?status=REQUESTED", null).andExpect(jsonPath("$.total").value(1));
        refused(send(HttpMethod.GET, "a", ownerA, "/api/admin/shop/invoices?status=X", null), 400, "INVALID_STATUS");
    }

    @Test
    void aWrongTokenIsAPlain404AndSavingIsRateLimitedPerOrder() throws Exception {
        Order order = courseOrder("a", productA, "BANK_QR", null);
        refused(save("a", new Order(order.id(), order.ref(), "x".repeat(32)), company()), 404, "ORDER_NOT_FOUND");
        refused(save("a", new Order(order.id(), order.ref(), null), company()), 404, "ORDER_NOT_FOUND");
        refused(save("b", order, company()), 404, "ORDER_NOT_FOUND");
        refused(save("a", new Order(UUID.randomUUID(), order.ref(), order.token()), company()), 404, "ORDER_NOT_FOUND");
        assertThat(count("invoice_requests")).isZero();

        setting("invoice.saves_per_hour", "2");
        save("a", order, company()).andExpect(status().isOk());
        refused(save("a", order, Map.of("buyerType", "NOBODY")), 400, "INVOICE_DETAILS_INVALID");
        refused(save("a", order, company()), 429, "RATE_LIMITED");
        // Đơn khác không bị ảnh hưởng.
        save("a", courseOrder("a", productA, "BANK_QR", null), company()).andExpect(status().isOk());
    }

    @Test
    void theCenterSwitchAndTheGlobalSwitchStopNewRequestsButNotExistingOnes() throws Exception {
        Order old = courseOrder("a", productA, "BANK_QR", company());
        markPaid("a", ownerA, old.id()).andExpect(status().isOk());
        send(HttpMethod.GET, "a", ownerA, "/api/admin/shop/invoices/settings", null).andExpect(jsonPath("$.enabled").value(true));
        send(HttpMethod.PUT, "a", ownerA, "/api/admin/shop/invoices/settings", Map.of("enabled", false)).andExpect(jsonPath("$.enabled").value(false));
        send(HttpMethod.GET, "a", ownerA, "/api/admin/shop/invoices/settings", null).andExpect(jsonPath("$.enabled").value(false));
        send(HttpMethod.GET, "b", ownerB, "/api/admin/shop/invoices/settings", null).andExpect(jsonPath("$.enabled").value(true));
        assertThat(jdbc.queryForObject("SELECT payload->>'enabled' FROM audit_log WHERE action = 'invoice.settings'", String.class)).isEqualTo("false");

        refused(courseOrderRaw("a", productA, "BANK_QR", UUID.randomUUID(), company(), null), 409, "INVOICE_NOT_AVAILABLE");
        Order plain = courseOrder("a", productA, "BANK_QR", null);
        publicOrder("a", plain).andExpect(jsonPath("$.invoice.canRequest").value(false));
        refused(save("a", plain, company()), 409, "INVOICE_NOT_AVAILABLE");
        courseOrder("b", productB, "BANK_QR", company());
        issue("a", ownerA, requestId(old.id()), "1C26/9", null).andExpect(status().isOk());

        setting("invoice.enabled", "false");
        refused(courseOrderRaw("b", productB, "BANK_QR", UUID.randomUUID(), company(), null), 409, "INVOICE_NOT_AVAILABLE");
        refused(topup("a", ownerA, UUID.randomUUID(), company(), null), 409, "INVOICE_NOT_AVAILABLE");
    }

    @Test
    void theWebCanAskBeforeThereIsAnOrderWhetherInvoicesAreOffered() throws Exception {
        Parent parent = parent("kid1@example.com");
        setting("invoice.request_window_days", "9");
        invoiceOptions(shopOptions("a"), true).andExpect(jsonPath("$.windowDays").value(9))
                .andExpect(header().string("Cache-Control", "no-store"));
        invoiceOptions(asParent(parent, HttpMethod.GET, "/api/student/parent/ai-credit/invoice-options", null), true)
                .andExpect(jsonPath("$.windowDays").value(9));
        send(HttpMethod.GET, "a", ownerA, "/api/admin/topups/options", null).andExpect(jsonPath("$.invoice.available").value(true))
                .andExpect(jsonPath("$.invoice.windowDays").value(9));

        // Công tắc của trung tâm chỉ tắt hoá đơn của đơn mua khoá ở chính trung tâm đó; hoá đơn do Moov xuất vẫn nhận.
        send(HttpMethod.PUT, "a", ownerA, "/api/admin/shop/invoices/settings", Map.of("enabled", false)).andExpect(status().isOk());
        invoiceOptions(shopOptions("a"), false);
        invoiceOptions(shopOptions("b"), true);
        invoiceOptions(asParent(parent, HttpMethod.GET, "/api/student/parent/ai-credit/invoice-options", null), true);
        send(HttpMethod.GET, "a", ownerA, "/api/admin/topups/options", null).andExpect(jsonPath("$.invoice.available").value(true));

        setting("invoice.enabled", "false");
        invoiceOptions(shopOptions("b"), false);
        invoiceOptions(asParent(parent, HttpMethod.GET, "/api/student/parent/ai-credit/invoice-options", null), false);
        send(HttpMethod.GET, "a", ownerA, "/api/admin/topups/options", null).andExpect(jsonPath("$.invoice.available").value(false));
    }

    @Test
    void theParentInvoiceOptionsNeedParentModeUnlocked() throws Exception {
        Parent parent = parent("kid1@example.com");
        refused(mvc.perform(get("/api/student/parent/ai-credit/invoice-options").header("X-Forwarded-Host", host("a"))
                .cookie(parent.student().access(), parent.student().device())), 403, "PARENT_LOCKED");
    }

    @Test
    void aBadInvoiceCreatesNoOrderAndHoldsNoPromoUseAndAReplayIgnoresTheField() throws Exception {
        send(HttpMethod.POST, "a", ownerA, "/api/admin/shop/promo-codes", Map.of("code", "SALE-10", "discountType", "PERCENT", "percent", 10))
                .andExpect(status().isCreated());
        moov(HttpMethod.POST, "/api/moov-admin/promo-codes", Map.of("code", "NAP-10", "scope", "CENTER_CREDIT", "discountType", "PERCENT", "percent", 10))
                .andExpect(status().isCreated());
        Map<String, Object> bad = company();
        bad.put("taxCode", "123");
        refused(courseOrderRaw("a", productA, "BANK_QR", UUID.randomUUID(), bad, "SALE-10"), 400, "INVOICE_TAX_CODE_INVALID");
        refused(topup("a", ownerA, UUID.randomUUID(), bad, "NAP-10"), 400, "INVOICE_TAX_CODE_INVALID");
        assertThat(count("course_orders")).isZero();
        assertThat(count("topup_orders")).isZero();
        assertThat(count("promo_redemptions")).isZero();
        assertThat(count("invoice_requests")).isZero();

        // Mã giảm giá và hoá đơn cùng lúc: số tiền trên yêu cầu là số thực trả.
        UUID requestId = UUID.randomUUID();
        courseOrderRaw("a", productA, "BANK_QR", requestId, company(), "SALE-10").andExpect(status().isCreated());
        assertThat(jdbc.queryForMap("SELECT amount_minor, discount_minor, seller, order_kind FROM invoice_requests"))
                .containsEntry("amount_minor", PRICE_VND * 90).containsEntry("discount_minor", PRICE_VND * 10)
                .containsEntry("seller", "CENTER").containsEntry("order_kind", "COURSE");
        // Gửi lặp cùng requestId: bỏ qua trường invoice, kể cả khi sai.
        courseOrderRaw("a", productA, "BANK_QR", requestId, bad, "SALE-10").andExpect(status().isOk());
        courseOrderRaw("a", productA, "BANK_QR", requestId, null, "SALE-10").andExpect(status().isOk());
        assertThat(count("invoice_requests")).isEqualTo(1);

        UUID topupRequest = UUID.randomUUID();
        topup("a", ownerA, topupRequest, company(), "NAP-10").andExpect(status().isCreated()).andExpect(jsonPath("$.order.invoice").doesNotExist());
        topup("a", ownerA, topupRequest, bad, "NAP-10").andExpect(status().isOk());
        assertThat(count("invoice_requests")).isEqualTo(2);
    }

    @Test
    void taxCodesAndRequiredFieldsFollowTheBuyerType() throws Exception {
        Order order = courseOrder("a", productA, "BANK_QR", null);
        for (String vn : List.of("0312345678", "0312345678-001", "012345678901")) {
            save("a", order, with("taxCode", vn)).andExpect(status().isOk());
        }
        for (String vn : List.of("031234567", "0312345678-1", "01234567890", "ABC1234567", "0312 345 678")) {
            refused(save("a", order, with("taxCode", vn)), 400, "INVOICE_TAX_CODE_INVALID");
        }
        Map<String, Object> foreign = with("taxCode", "GB 123.456/78-A");
        foreign.put("country", "gb");
        save("a", order, foreign).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT country FROM invoice_requests", String.class)).isEqualTo("GB");
        foreign.put("taxCode", "<script>");
        refused(save("a", order, foreign), 400, "INVOICE_TAX_CODE_INVALID");

        for (String field : List.of("name", "taxCode", "address", "email")) {
            save("a", order, with(field, " ")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVOICE_DETAILS_INVALID"))
                    .andExpect(jsonPath("$.details.field").value(field));
        }
        save("a", order, with("country", "ZZ")).andExpect(jsonPath("$.details.field").value("country"));
        save("a", order, with("email", "a@b")).andExpect(jsonPath("$.details.field").value("email"));
        save("a", order, with("name", "n".repeat(201))).andExpect(jsonPath("$.details.field").value("name"));

        Map<String, Object> person = new HashMap<>(Map.of("buyerType", "PERSONAL", "country", "VN", "name", "Nguyen Van A", "email", "a@example.com"));
        save("a", order, person).andExpect(status().isOk());
        person.put("taxCode", "12");
        refused(save("a", order, person), 400, "INVOICE_TAX_CODE_INVALID");
    }

    @Test
    void trialsHaveNoInvoiceAndCancelledOrdersCannotAskButLateMoneyStillCounts() throws Exception {
        UUID course = id(send(HttpMethod.POST, "a", ownerA, "/api/admin/courses", Map.of("title", "Học thử")).andExpect(status().isCreated()));
        Map<String, Object> product = new HashMap<>(Map.of("sku", "TRY-1", "kind", "TRIAL", "name", "Học thử", "durationMonths", 1, "priceVnd", 0,
                "active", true, "sortOrder", 0, "courseIds", List.of(course)));
        UUID trialProduct = id(send(HttpMethod.POST, "a", ownerA, "/api/admin/shop/products", product).andExpect(status().isCreated()));
        JsonNode trial = body(publicPost("a", "/api/public/shop/trials", Map.of("productId", trialProduct, "email", "p1@example.com", "childName", "An",
                "acceptTerms", true, "requestId", UUID.randomUUID(), "country", "VN")).andExpect(status().isCreated()));
        Order trialOrder = order(trial);
        publicOrder("a", trialOrder).andExpect(jsonPath("$.invoice.canRequest").value(false));
        refused(save("a", trialOrder, company()), 409, "INVOICE_NOT_AVAILABLE");

        // Đơn cổng bị người mua huỷ: không xin được nữa, nhưng tiền về sau đó thì yêu cầu có từ trước hiện với người bán.
        Order gateway = courseOrder("a", productA, "VNPAY", company());
        send(HttpMethod.POST, "a", ownerA, "/api/admin/shop/orders/" + gateway.id() + "/cancel", null).andExpect(status().isOk());
        refused(save("a", gateway, company()), 409, "INVOICE_NOT_AVAILABLE");
        sellerList("a", ownerA).andExpect(jsonPath("$.total").value(0));
        UUID payment = jdbc.queryForObject("SELECT id FROM topup_orders WHERE course_order_id = ?", UUID.class, gateway.id());
        ipn(VnPayTestSupport.success(payment, PRICE_VND)).andExpect(jsonPath("$.RspCode").value("00"));
        ipn(VnPayTestSupport.success(payment, PRICE_VND)).andExpect(jsonPath("$.RspCode").value("02"));
        sellerList("a", ownerA).andExpect(jsonPath("$.total").value(1));
        assertThat(mails("invoice-requested")).hasSize(1);
        // Đơn cổng (vỏ thanh toán) không bao giờ có yêu cầu riêng.
        assertThat(jdbc.queryForList("SELECT order_kind FROM invoice_requests", String.class)).containsExactly("COURSE");
    }

    // ── Đơn nạp code và Kim cương: Moov là người bán ─────────────────────────

    @Test
    void aTopupRequestGoesToMoovAndOnlyToMoov() throws Exception {
        UUID order = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), company(), null).andExpect(status().isCreated())).at("/order/id").asText());
        send(HttpMethod.GET, "a", ownerA, "/api/admin/topups/" + order, null).andExpect(jsonPath("$.invoice.status").value("REQUESTED"));
        moov(HttpMethod.GET, "/api/moov-admin/invoices", null).andExpect(jsonPath("$.total").value(0));

        // Chưa đặt địa chỉ nhận thư thì không gửi, yêu cầu vẫn hiện.
        ipn(VnPayTestSupport.success(order, topupVnd)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(mails("invoice-requested")).isEmpty();
        moov(HttpMethod.GET, "/api/moov-admin/invoices?status=REQUESTED", null).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].description").value("Nạp " + credits + " code Moov App"));
        sellerList("a", ownerA).andExpect(jsonPath("$.total").value(0));
        UUID request = requestId(order);
        refused(sellerGet("a", ownerA, request), 404, "INVOICE_NOT_FOUND");
        refused(issue("a", ownerA, request, "A-1", null), 404, "INVOICE_NOT_FOUND");
        moov(HttpMethod.GET, "/api/moov-admin/invoices/" + request, null).andExpect(jsonPath("$.buyer.taxCode").value(TAX));
        moov(HttpMethod.POST, "/api/moov-admin/invoices/" + request + "/issue", Map.of("invoiceNo", "1C26/7", "invoiceUrl", "https://einvoice.example/7", "detailsVersion", 1))
                .andExpect(status().isOk());
        assertThat(mails("invoice-issued")).singleElement().satisfies(mail -> {
            assertThat(mail.get("to_email")).isEqualTo(BUYER);
            assertThat(payload(mail).get("invoiceUrl").asText()).isEqualTo("https://einvoice.example/7");
            assertThat(payload(mail).has("centerName")).isFalse();
        });
        send(HttpMethod.GET, "a", ownerA, "/api/admin/topups", null).andExpect(jsonPath("$.items[0].invoice.invoiceNo").value("1C26/7"))
                .andExpect(jsonPath("$.items[0].invoice.canRequest").value(false));
    }

    @Test
    void theOwnerAsksAfterPayingForTheirOwnTopupOnlyAndMoovIsToldAtTheConfiguredAddress() throws Exception {
        moov(HttpMethod.PUT, "/api/moov-admin/settings/invoice.moov_notify_email", Map.of("value", "not-an-email")).andExpect(status().isBadRequest());
        moov(HttpMethod.PUT, "/api/moov-admin/settings/invoice.moov_notify_email", Map.of("value", "ketoan@moov.example")).andExpect(status().isOk());
        UUID order = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), null, null).andExpect(status().isCreated())).at("/order/id").asText());
        ipn(VnPayTestSupport.success(order, topupVnd)).andExpect(jsonPath("$.RspCode").value("00"));
        assertThat(mails("invoice-requested")).isEmpty();

        refused(send(HttpMethod.PUT, "b", ownerB, "/api/admin/topups/" + order + "/invoice", company()), 404, "TOPUP_NOT_FOUND");
        send(HttpMethod.PUT, "a", teacherA, "/api/admin/topups/" + order + "/invoice", company()).andExpect(status().isForbidden());
        send(HttpMethod.PUT, "a", ownerA, "/api/admin/topups/" + order + "/invoice", company()).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REQUESTED"));
        assertThat(mails("invoice-requested")).singleElement().satisfies(mail -> {
            assertThat(mail.get("to_email")).isEqualTo("ketoan@moov.example");
            assertThat(payload(mail).get("adminUrl").asText()).endsWith("/moov-admin/invoices");
        });
        jdbc.update("UPDATE topup_orders SET paid_at = now() - interval '8 days' WHERE id = ?", order);
        refused(send(HttpMethod.PUT, "a", ownerA, "/api/admin/topups/" + order + "/invoice", company()), 409, "INVOICE_WINDOW_CLOSED");
        send(HttpMethod.GET, "a", ownerA, "/api/admin/topups/" + order, null).andExpect(jsonPath("$.invoice.canRequest").value(false));
    }

    @Test
    void aParentAsksForTheirOwnDiamondOrderOnly() throws Exception {
        Parent parent = parent("kid1@example.com");
        Parent other = parent("kid2@example.com");
        int pack = wallets.packs().getFirst().credits();
        long vnd = wallets.packs().getFirst().vnd();
        UUID withDetails = UUID.fromString(body(diamonds(parent, pack, UUID.randomUUID(), company()).andExpect(status().isCreated())).at("/order/id").asText());
        UUID later = UUID.fromString(body(diamonds(parent, pack, UUID.randomUUID(), null).andExpect(status().isCreated())).at("/order/id").asText());
        Map<String, Object> bad = company();
        bad.put("taxCode", "1");
        refused(diamonds(parent, pack, UUID.randomUUID(), bad), 400, "INVOICE_TAX_CODE_INVALID");
        assertThat(count("topup_orders")).isEqualTo(2);

        ipn(VnPayTestSupport.success(withDetails, vnd)).andExpect(jsonPath("$.RspCode").value("00"));
        ipn(VnPayTestSupport.success(later, vnd)).andExpect(jsonPath("$.RspCode").value("00"));
        moov(HttpMethod.GET, "/api/moov-admin/invoices", null).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].description").value("Nạp " + pack + " Kim cương Moov App"));

        refused(parentSave(other, later, company()), 404, "TOPUP_NOT_FOUND");
        refused(parentSave(parent, UUID.randomUUID(), company()), 404, "TOPUP_NOT_FOUND");
        // Đơn nạp code của trung tâm không phải của phụ huynh, và ngược lại.
        UUID centerTopup = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), null, null).andExpect(status().isCreated())).at("/order/id").asText());
        refused(parentSave(parent, centerTopup, company()), 404, "TOPUP_NOT_FOUND");
        refused(send(HttpMethod.PUT, "a", ownerA, "/api/admin/topups/" + later + "/invoice", company()), 404, "TOPUP_NOT_FOUND");
        parentSave(parent, later, company()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REQUESTED"));
        moov(HttpMethod.GET, "/api/moov-admin/invoices", null).andExpect(jsonPath("$.total").value(2));
        asParent(parent, HttpMethod.GET, "/api/student/parent/ai-credit/orders", null).andExpect(jsonPath("$.items[0].invoice.status").value("REQUESTED"))
                .andExpect(jsonPath("$.items[1].invoice.status").value("REQUESTED"));
        asParent(other, HttpMethod.GET, "/api/student/parent/ai-credit/orders", null).andExpect(jsonPath("$.total").value(0));
    }

    // ── Không lộ bản rõ ──────────────────────────────────────────────────────

    @Test
    void buyerDetailsAreNeverStoredOrLoggedInPlainText(CapturedOutput output) throws Exception {
        setting("invoice.moov_notify_email", "\"ketoan@moov.example\"");
        Order order = courseOrder("a", productA, "BANK_QR", company());
        markPaid("a", ownerA, order.id()).andExpect(status().isOk());
        UUID topup = UUID.fromString(body(topup("a", ownerA, UUID.randomUUID(), company(), null).andExpect(status().isCreated())).at("/order/id").asText());
        ipn(VnPayTestSupport.success(topup, topupVnd)).andExpect(jsonPath("$.RspCode").value("00"));
        UUID request = requestId(order.id());
        reject("a", ownerA, request, "Sai dia chi").andExpect(status().isOk());
        save("a", order, company()).andExpect(status().isOk());
        issue("a", ownerA, request, "1C26/5", null).andExpect(status().isOk());

        String publicView = publicOrder("a", order).andReturn().getResponse().getContentAsString();
        String stored = String.join("\n", jdbc.queryForList(
                "SELECT row_to_json(i)::text || encode(details_enc, 'escape') FROM invoice_requests i", String.class))
                + jdbc.queryForList("SELECT payload::text FROM audit_log", String.class)
                + jdbc.queryForList("SELECT payload::text FROM email_outbox", String.class)
                + jdbc.queryForList("SELECT row_to_json(o)::text FROM course_orders o", String.class)
                + jdbc.queryForList("SELECT row_to_json(t)::text FROM topup_orders t", String.class);
        for (String secret : List.of(NAME, TAX, ADDRESS, NOTE, BUYER)) {
            assertThat(stored).doesNotContain(secret);
            assertThat(publicView).doesNotContain(secret);
            assertThat(output.getAll()).doesNotContain(secret);
        }
        InvoiceDetails details = new InvoiceDetails("COMPANY", "VN", "vi", NAME, TAX, ADDRESS, BUYER, NOTE);
        assertThat(details.toString() + new InvoiceBuyer(NAME, TAX, ADDRESS, BUYER, NOTE)).doesNotContain(NAME, TAX, ADDRESS, BUYER, NOTE);
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private record Order(UUID id, String ref, String token) {
    }

    private record Parent(StudentFixtures.Browser student, Cookie pm) {
    }

    private static Map<String, Object> company() {
        return new HashMap<>(Map.of("buyerType", "COMPANY", "country", "VN", "name", NAME, "taxCode", TAX, "address", ADDRESS, "email", BUYER, "note", NOTE));
    }

    private static Map<String, Object> with(String field, Object value) {
        Map<String, Object> details = company();
        details.put(field, value);
        return details;
    }

    private ResultActions courseOrderRaw(String suffix, UUID product, String provider, UUID requestId, Map<String, Object> invoice, String code) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("productId", product, "email", "p" + ips.incrementAndGet() + "@example.com", "childName", "Minh An",
                "locale", "vi", "provider", provider, "acceptTerms", true, "requestId", requestId, "country", "VN"));
        // Gửi lặp phải cùng người mua: email theo requestId.
        body.put("email", "p-" + requestId + "@example.com");
        if (invoice != null) {
            body.put("invoice", invoice);
        }
        if (code != null) {
            body.put("promoCode", code);
        }
        return publicPost(suffix, "/api/public/shop/orders", body);
    }

    private Order courseOrder(String suffix, UUID product, String provider, Map<String, Object> invoice) throws Exception {
        return order(body(courseOrderRaw(suffix, product, provider, UUID.randomUUID(), invoice, null).andExpect(status().isCreated())));
    }

    private static Order order(JsonNode created) {
        return new Order(UUID.fromString(created.get("id").asText()), created.get("ref").asText(), created.get("accessToken").asText());
    }

    private ResultActions publicPost(String suffix, String path, Object body) throws Exception {
        return mvc.perform(request(HttpMethod.POST, path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).header("X-Client-IP", nextIp())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions shopOptions(String suffix) throws Exception {
        return mvc.perform(get("/api/public/shop/invoice-options").header("X-Forwarded-Host", host(suffix)).header("X-Client-IP", nextIp()));
    }

    private static ResultActions invoiceOptions(ResultActions result, boolean available) throws Exception {
        return result.andExpect(status().isOk()).andExpect(jsonPath("$.available").value(available));
    }

    private ResultActions publicOrder(String suffix, Order order) throws Exception {
        return mvc.perform(get("/api/public/shop/orders/" + order.id()).header("X-Forwarded-Host", host(suffix)).header("X-Client-IP", nextIp())
                .header("X-Order-Token", order.token()));
    }

    private ResultActions save(String suffix, Order order, Object details) throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.PUT, "/api/public/shop/orders/" + order.id() + "/invoice")
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).header("X-Client-IP", nextIp())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(details));
        return mvc.perform(order.token() == null ? builder : builder.header("X-Order-Token", order.token()));
    }

    private ResultActions withdraw(String suffix, Order order) throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.DELETE, "/api/public/shop/orders/" + order.id() + "/invoice")
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).header("X-Client-IP", nextIp());
        return mvc.perform(order.token() == null ? builder : builder.header("X-Order-Token", order.token()));
    }

    private String nextIp() {
        return "198.51.100." + (ips.incrementAndGet() % 250 + 1);
    }

    private ResultActions send(HttpMethod method, String suffix, Cookie by, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    private ResultActions moov(HttpMethod method, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path).header("Origin", ORIGIN).cookie(admin);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    private ResultActions sellerList(String suffix, Cookie by) throws Exception {
        return send(HttpMethod.GET, suffix, by, "/api/admin/shop/invoices", null);
    }

    private ResultActions sellerGet(String suffix, Cookie by, UUID request) throws Exception {
        return send(HttpMethod.GET, suffix, by, "/api/admin/shop/invoices/" + request, null);
    }

    private ResultActions issue(String suffix, Cookie by, UUID request, String number, String url) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("invoiceNo", number, "detailsVersion", version(request)));
        if (url != null) {
            body.put("invoiceUrl", url);
        }
        return handle(suffix, by, request, "issue", body);
    }

    private ResultActions reject(String suffix, Cookie by, UUID request, String reason) throws Exception {
        return handle(suffix, by, request, "reject", Map.of("reason", reason, "detailsVersion", version(request)));
    }

    private ResultActions handle(String suffix, Cookie by, UUID request, String action, Object body) throws Exception {
        return send(HttpMethod.POST, suffix, by, "/api/admin/shop/invoices/" + request + "/" + action, body);
    }

    private int version(UUID request) {
        return jdbc.queryForObject("SELECT details_version FROM invoice_requests WHERE id = ?", Integer.class, request);
    }

    private ResultActions markPaid(String suffix, Cookie by, UUID order) throws Exception {
        return send(HttpMethod.POST, suffix, by, "/api/admin/shop/orders/" + order + "/mark-paid", null);
    }

    private ResultActions topup(String suffix, Cookie by, UUID requestId, Map<String, Object> invoice, String code) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("credits", credits, "requestId", requestId));
        if (invoice != null) {
            body.put("invoice", invoice);
        }
        if (code != null) {
            body.put("promoCode", code);
        }
        return send(HttpMethod.POST, suffix, by, "/api/admin/topups", body);
    }

    private ResultActions ipn(Map<String, String> params) throws Exception {
        MockHttpServletRequestBuilder builder = get("/api/public/payments/vnpay/ipn").header("X-Client-IP", VNPAY_IP);
        params.forEach(builder::param);
        return mvc.perform(builder);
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
        return new Parent(student, new Cookie("moov_pm", token));
    }

    private ResultActions asParent(Parent parent, HttpMethod method, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(parent.student().access(), parent.student().device(), parent.pm());
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    private ResultActions diamonds(Parent parent, int pack, UUID requestId, Map<String, Object> invoice) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("credits", pack, "requestId", requestId));
        if (invoice != null) {
            body.put("invoice", invoice);
        }
        return asParent(parent, HttpMethod.POST, "/api/student/parent/ai-credit/orders", body);
    }

    private ResultActions parentSave(Parent parent, UUID order, Object details) throws Exception {
        return asParent(parent, HttpMethod.PUT, "/api/student/parent/ai-credit/orders/" + order + "/invoice", details);
    }

    private UUID requestId(UUID order) {
        return jdbc.queryForObject("SELECT id FROM invoice_requests WHERE order_id = ?", UUID.class, order);
    }

    private List<Map<String, Object>> mails(String template) {
        return jdbc.queryForList("SELECT to_email, payload::text AS payload FROM email_outbox WHERE template = ? ORDER BY created_at", template);
    }

    private JsonNode payload(Map<String, Object> mail) {
        try {
            return json.readTree((String) mail.get("payload"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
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
