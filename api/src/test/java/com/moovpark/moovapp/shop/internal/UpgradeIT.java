package com.moovpark.moovapp.shop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Nâng cấp lẻ lên Combo (Nhóm 11, K4a): giá = giá Combo trừ số tiền đã trả cho gói lẻ còn hạn của CHÍNH em đó, chỉ trong chế độ phụ huynh (PIN), mỗi gói lẻ
 * chỉ trừ cho một đơn nâng cấp còn sống, trả xong thì mã Combo được kích hoạt luôn cho em và mọi khoá có hạn tối thiểu là ngày nâng cấp cộng 12 tháng.
 */
@SpringBootTest
@AutoConfigureMockMvc
class UpgradeIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String HOST = "center-a.app.moovpark.com";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    StudentFixtures students;
    UUID center;
    Cookie owner;
    List<UUID> courses = new ArrayList<>();
    List<UUID> singles = new ArrayList<>();
    UUID combo;
    StudentFixtures.Browser mai;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email', 'shop.public_reads_per_minute')");
        staff = new StaffFixtures(mvc, jdbc, encoder);
        students = new StudentFixtures(mvc, jdbc, outbox);
        center = staff.createCenter("center-a");
        UUID ownerId = staff.createStaff("owner-a@example.com", "NONE");
        staff.addMember(center, ownerId, "OWNER", "ACTIVE");
        owner = staff.login("owner-a@example.com");
        // Trung tâm bán lẻ của Moov (không trừ credit) có tài khoản nhận chuyển khoản.
        jdbc.update("UPDATE centers SET shop_credit_exempt = true WHERE id = ?", center);
        jdbc.update("INSERT INTO center_payment_accounts (center_id, kind, bank_code, bank_bin, account_number, account_name) VALUES (?, 'BANK_QR', 'VCB', '970436', '0123456789', 'FE')", center);
        for (String title : List.of("Sân khấu Bé", "Sân khấu Khối", "Xưởng App")) {
            courses.add(createCourse(title));
        }
        for (int i = 0; i < 3; i++) {
            singles.add(createProduct("S-" + i, "SINGLE", courses.get(i).toString(), 6, 599_000, List.of(courses.get(i))));
        }
        combo = createProduct("COMBO", "COMBO", "Combo", 12, 1_650_000, courses);
        mai = students.login("student1@example.com", null);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
    }

    @Test
    void aParentUpgradesFromASingleCourseAndPaysTheDifferenceThenEveryCourseOpensForTwelveMonths() throws Exception {
        buyAndActivate(singles.get(0));

        // Báo giá: Combo 1.650.000 trừ 599.000 đã trả.
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options.length()").value(1)).andExpect(jsonPath("$.options[0].productId").value(combo.toString()))
                .andExpect(jsonPath("$.options[0].creditVnd").value(599_000)).andExpect(jsonPath("$.options[0].payableVnd").value(1_051_000))
                .andExpect(jsonPath("$.options[0].newCourses.length()").value(2)).andExpect(jsonPath("$.methods[?(@ == 'BANK_QR')]").exists()).andExpect(jsonPath("$.methods[?(@ == 'PAYPAL')]").doesNotExist());

        UUID request = UUID.randomUUID();
        JsonNode created = body(upgradeOrder(combo, "BANK_QR", request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.amountMinor").value(105_100_000)).andExpect(jsonPath("$.transfer.amountVnd").value(1_051_000)));
        UUID orderId = UUID.fromString(created.get("id").asText());
        assertThat(jdbc.queryForMap("SELECT kind, student_id, credit_minor FROM course_orders WHERE id = ?", orderId))
                .containsEntry("kind", "UPGRADE").containsEntry("student_id", mai.studentId()).containsEntry("credit_minor", 59_900_000L);
        // Gửi lặp cùng requestId: đơn cũ, không tạo thêm.
        upgradeOrder(combo, "BANK_QR", request).andExpect(status().isOk());
        assertThat(count("course_orders")).isEqualTo(2);

        // Khoản trừ đang được đơn này giữ: không có đơn nâng cấp thứ hai, và báo giá trống.
        upgradeOrder(combo, "BANK_QR", UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("UPGRADE_NOT_AVAILABLE"));
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai))).andExpect(jsonPath("$.options.length()").value(0));

        int emailsBefore = (int) count("email_outbox");
        markPaid(orderId).andExpect(status().isOk());

        // Mã tạo xong và kích hoạt luôn; cả ba khoá mở tới ít nhất 12 tháng; không gửi email mã.
        assertThat(jdbc.queryForObject("SELECT ac.status FROM activation_codes ac JOIN course_orders o ON o.code_id = ac.id WHERE o.id = ?", String.class, orderId)).isEqualTo("ACTIVATED");
        assertThat(jdbc.queryForObject("SELECT activated_by FROM activation_codes ac JOIN course_orders o ON o.code_id = ac.id WHERE o.id = ?", UUID.class, orderId)).isEqualTo(mai.studentId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM enrollments WHERE student_id = ? AND access_end > now() + interval '364 days'", Long.class, mai.studentId())).isEqualTo(3L);
        assertThat(count("email_outbox")).isEqualTo(emailsBefore);
        mvc.perform(get("/api/public/shop/orders/" + orderId).header("X-Forwarded-Host", HOST).header("X-Order-Token", created.get("accessToken").asText()))
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.upgrade").value(true)).andExpect(jsonPath("$.code").isEmpty());
        // Đã có đủ cả ba khoá: hết nâng cấp.
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai))).andExpect(jsonPath("$.options.length()").value(0));
    }

    @Test
    void anUpgradeKeepsALongerExistingExpiryAndTwoSinglesGiveALargerDiscount() throws Exception {
        buyAndActivate(singles.get(0));
        buyAndActivate(singles.get(1));
        // Khoá đầu đang có hạn dài hơn 12 tháng (nhiều lần gia hạn): nâng cấp không rút ngắn.
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '30 months' WHERE student_id = ? AND course_id = ?", mai.studentId(), courses.get(0));

        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai)))
                .andExpect(jsonPath("$.options[0].creditVnd").value(1_198_000)).andExpect(jsonPath("$.options[0].payableVnd").value(452_000))
                .andExpect(jsonPath("$.options[0].newCourses.length()").value(1));
        UUID orderId = UUID.fromString(body(upgradeOrder(combo, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated())).get("id").asText());
        markPaid(orderId).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT access_end > now() + interval '29 months' FROM enrollments WHERE student_id = ? AND course_id = ?", Boolean.class, mai.studentId(), courses.get(0))).isTrue();
        assertThat(jdbc.queryForObject("SELECT access_end BETWEEN now() + interval '11 months 28 days' AND now() + interval '12 months 2 days' FROM enrollments WHERE student_id = ? AND course_id = ?",
                Boolean.class, mai.studentId(), courses.get(2))).isTrue();
    }

    @Test
    void cancellingOrLettingAnUpgradeOrderLapseFreesTheCreditAndOnlyTheOwnStudentCanUpgrade() throws Exception {
        buyAndActivate(singles.get(0));
        UUID orderId = UUID.fromString(body(upgradeOrder(combo, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated())).get("id").asText());
        mvc.perform(post("/api/admin/shop/orders/" + orderId + "/cancel").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(owner)).andExpect(status().isOk());
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai))).andExpect(jsonPath("$.options.length()").value(1));

        UUID second = UUID.fromString(body(upgradeOrder(combo, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated())).get("id").asText());
        jdbc.update("UPDATE course_orders SET expires_at = now() - interval '1 hour' WHERE id = ?", second);
        upgradeOrder(combo, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated());

        // Em khác (chưa mua gì) không có nâng cấp, kể cả khi gọi thẳng.
        StudentFixtures.Browser lan = students.login("student2@example.com", null);
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(lan.cookies()).cookie(unlocked(lan))).andExpect(jsonPath("$.options.length()").value(0));
        mvc.perform(post("/api/student/parent/shop/upgrade-orders").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(lan.cookies()).cookie(unlocked(lan))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(upgradeBody(combo, "BANK_QR", UUID.randomUUID()))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("UPGRADE_NOT_AVAILABLE"));
    }

    @Test
    void theUpgradeNeedsTheParentPinAndNeverUsesPaypalOrACodeTheCenterIssuedByHand() throws Exception {
        buyAndActivate(singles.get(0));
        // Chưa mở khoá chế độ phụ huynh: 403.
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        mvc.perform(post("/api/student/parent/shop/upgrade-orders").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(mai.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(upgradeBody(combo, "BANK_QR", UUID.randomUUID())))).andExpect(status().isForbidden());
        upgradeOrder(combo, "PAYPAL", UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        // Sản phẩm lẻ không phải nâng cấp.
        upgradeOrder(singles.get(1), "BANK_QR", UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("UPGRADE_NOT_AVAILABLE"));

        // Mã do trung tâm phát tay (không qua cửa hàng) không tạo khoản trừ: em chưa mua gì qua cửa hàng thì không có nâng cấp.
        jdbc.update("DELETE FROM course_orders");
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai))).andExpect(jsonPath("$.options.length()").value(0));
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private void buyAndActivate(UUID product) throws Exception {
        Map<String, Object> order = new HashMap<>();
        order.put("productId", product);
        order.put("email", "phuhuynh@example.com");
        order.put("locale", "vi");
        order.put("provider", "BANK_QR");
        order.put("acceptTerms", true);
        order.put("requestId", UUID.randomUUID());
        order.put("country", "VN"); // khoá mới chỉ bán ở nước của trung tâm (V160)
        UUID id = UUID.fromString(body(mvc.perform(post("/api/public/shop/orders").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(order))).andExpect(status().isCreated())).get("id").asText());
        markPaid(id).andExpect(status().isOk());
        String code = jdbc.queryForObject("SELECT ac.code FROM activation_codes ac JOIN course_orders o ON o.code_id = ac.id WHERE o.id = ?", String.class, id);
        mvc.perform(post("/api/student/activate").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(mai.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", code, "acceptTerms", true, "confirmRenew", false)))).andExpect(status().isOk());
    }

    private ResultActions markPaid(UUID orderId) throws Exception {
        return mvc.perform(post("/api/admin/shop/orders/" + orderId + "/mark-paid").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(owner));
    }

    @Test
    void theUpgradeOptionFollowsTheViewerLanguageButTheOrderKeepsTheOriginalName() throws Exception {
        jdbc.update("INSERT INTO course_product_texts (product_id, lang, name) VALUES (?, 'en', 'Full bundle')", combo);
        buyAndActivate(singles.get(0));
        mvc.perform(get("/api/student/parent/shop/upgrade").param("lang", "en").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options[0].name").value("Full bundle"));
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai)))
                .andExpect(jsonPath("$.options[0].name").value("Combo"));
        upgradeOrder(combo, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated()).andExpect(jsonPath("$.productName").value("Combo"));
    }

    @Test
    void theBuyerCannotCancelAnUpgradeOrderButTheCenterStillCan() throws Exception {
        buyAndActivate(singles.get(0));
        JsonNode created = body(upgradeOrder(combo, "BANK_QR", UUID.randomUUID()).andExpect(status().isCreated()));
        UUID orderId = UUID.fromString(created.get("id").asText());

        // Huỷ rồi đặt đơn nâng cấp mới sẽ trừ gói lẻ hai lần khi cả hai cùng được trả.
        mvc.perform(post("/api/public/shop/orders/" + orderId + "/cancel").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).header("X-Client-IP", "198.51.100.77")
                        .header("X-Order-Token", created.get("accessToken").asText()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_CANCELLABLE"));
        assertThat(jdbc.queryForObject("SELECT status FROM course_orders WHERE id = ?", String.class, orderId)).isEqualTo("PENDING");
        mvc.perform(post("/api/admin/shop/orders/" + orderId + "/cancel").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(owner)).andExpect(status().isOk());
    }

    private Map<String, Object> upgradeBody(UUID product, String provider, UUID requestId) {
        Map<String, Object> body = new HashMap<>();
        body.put("productId", product);
        body.put("email", "phuhuynh@example.com");
        body.put("locale", "vi");
        body.put("provider", provider);
        body.put("acceptTerms", true);
        body.put("requestId", requestId);
        return body;
    }

    private ResultActions upgradeOrder(UUID product, String provider, UUID requestId) throws Exception {
        return mvc.perform(post("/api/student/parent/shop/upgrade-orders").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(mai.cookies()).cookie(unlocked(mai))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(upgradeBody(product, provider, requestId))));
    }

    /** Phiên mở khoá dựng thẳng trong DB (luồng PIN đã có ParentModeIT): cookie là token thô, DB chỉ có hash của nó. */
    private Cookie unlocked(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }

    private UUID createCourse(String title) throws Exception {
        String body = mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(json.readTree(body).get("id").asText());
        return id;
    }

    private UUID createProduct(String sku, String kind, String name, int months, long price, List<UUID> courseIds) throws Exception {
        Map<String, Object> product = new HashMap<>();
        product.put("sku", sku);
        product.put("kind", kind);
        product.put("name", name);
        product.put("durationMonths", months);
        product.put("priceVnd", price);
        product.put("active", true);
        product.put("sortOrder", 0);
        product.put("courseIds", courseIds);
        String created = mvc.perform(post("/api/admin/shop/products").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(product)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(created).get("id").asText());
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
