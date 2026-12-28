package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.testsupport.StaffNoticeRows;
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
 * Học thử miễn phí (Nhóm 11, K4b): sản phẩm TRIAL giá 0 cho một khoá học thử; phụ huynh chỉ nhập email, đơn chốt ngay và mã gửi vào email; mỗi email một lần cho mỗi
 * sản phẩm; hạn mức theo IP; trung tâm trả credit như mọi mã; đơn học thử không thành khoản trừ khi nâng cấp lên Combo.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TrialIT {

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
    UUID trialCourse;
    UUID fullCourse;
    UUID trial;
    UUID single;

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
        jdbc.update("UPDATE centers SET credit_balance = 10 WHERE id = ?", center);
        trialCourse = createCourse("Sân khấu Khối (học thử)");
        fullCourse = createCourse("Sân khấu Khối");
        trial = createProduct("TRIAL-1", "TRIAL", "Học thử Sân khấu Khối", 1, 0, trialCourse);
        single = createProduct("S-1", "SINGLE", "Sân khấu Khối", 6, 599_000, fullCourse);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
    }

    @Test
    void aTrialProductIsFreeForOneCourseAndNeverMixedWithPrices() throws Exception {
        createProductRaw("T-2", "TRIAL", "xx", 1, 5_000, null, List.of(fullCourse)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PRICE"));
        createProductRaw("T-3", "TRIAL", "xx", 1, 0, 999_000L, List.of(fullCourse)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PRICE"));
        createProductRaw("T-4", "TRIAL", "xx", 1, 0, null, List.of(fullCourse, trialCourse)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_COURSES"));
        createProductRaw("S-9", "SINGLE", "xx", 6, 0, null, List.of(fullCourse)).andExpect(status().isBadRequest());
        // Cửa hàng công khai liệt kê sản phẩm học thử cùng loại để trang mua tách riêng.
        mvc.perform(get("/api/public/shop/products").header("X-Forwarded-Host", HOST)).andExpect(jsonPath("$[?(@.kind == 'TRIAL')].priceVnd").value(0));
    }

    @Test
    void aParentTriesForFreeGetsTheCodeByEmailAndTheCenterPaysOneCredit() throws Exception {
        UUID request = UUID.randomUUID();
        JsonNode created = body(trialOrder(trial, "phuhuynh@example.com", request, true).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.provider").value("FREE")).andExpect(jsonPath("$.amountMinor").value(0)));
        UUID orderId = UUID.fromString(created.get("id").asText());

        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT to_email, template FROM email_outbox")).containsEntry("to_email", "phuhuynh@example.com").containsEntry("template", "activation-code");
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, center)).isEqualTo(9);
        assertThat(jdbc.queryForMap("SELECT kind, provider, status FROM course_orders")).containsEntry("kind", "TRIAL").containsEntry("provider", "FREE").containsEntry("status", "PAID");
        // Trang đơn cho đúng trình duyệt thấy mã.
        mvc.perform(get("/api/public/shop/orders/" + orderId).header("X-Forwarded-Host", HOST).header("X-Order-Token", created.get("accessToken").asText()))
                .andExpect(jsonPath("$.trial").value(true)).andExpect(jsonPath("$.code").isNotEmpty());

        // Gửi lặp: đơn cũ, không mã hay thư thứ hai, không trừ credit lần hai.
        trialOrder(trial, "phuhuynh@example.com", request, true).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(orderId.toString()));
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
        assertThat(StaffNoticeRows.of(jdbc, "ORDER_PAID")).as("đơn học thử không báo").isEmpty();

        // Học sinh kích hoạt mã học thử: chỉ khoá học thử, hạn 1 tháng.
        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        String code = jdbc.queryForObject("SELECT code FROM activation_codes", String.class);
        mvc.perform(post("/api/student/activate").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(mai.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", code, "acceptTerms", true, "confirmRenew", false)))).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT course_id FROM enrollments WHERE student_id = ?", UUID.class, mai.studentId())).containsExactly(trialCourse);
        assertThat(jdbc.queryForObject("SELECT access_end < now() + interval '1 month 2 days' FROM enrollments WHERE student_id = ?", Boolean.class, mai.studentId())).isTrue();

        // Đơn học thử không thành khoản trừ khi nâng cấp.
        UUID combo = createProduct("COMBO", "COMBO", "Combo", 12, 1_650_000, fullCourse, trialCourse);
        assertThat(combo).isNotNull();
        mvc.perform(get("/api/student/parent/shop/upgrade").header("X-Forwarded-Host", HOST).cookie(mai.cookies()).cookie(unlocked(mai))).andExpect(jsonPath("$.options.length()").value(0));
    }

    @Test
    void oneTrialPerChildSoTwoSiblingsOnOneEmailBothGetOne() throws Exception {
        trialOrder(trial, "ba@example.com", UUID.randomUUID(), true, "Minh An").andExpect(status().isCreated());
        trialOrder(trial, "ba@example.com", UUID.randomUUID(), true, "  minh an ").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRIAL_ALREADY_USED"));
        trialOrder(trial, "ba@example.com", UUID.randomUUID(), true, "Bảo Nam").andExpect(status().isCreated());
        assertThat(count("activation_codes")).isEqualTo(2);
    }

    @Test
    void oneTrialPerEmailPerProductAndTheRulesOfTheEndpointHold() throws Exception {
        trialOrder(trial, "phuhuynh@example.com", UUID.randomUUID(), true).andExpect(status().isCreated());
        trialOrder(trial, "PhuHuynh@Example.com", UUID.randomUUID(), true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRIAL_ALREADY_USED"));
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, center)).isEqualTo(9);
        trialOrder(trial, "khac@example.com", UUID.randomUUID(), true).andExpect(status().isCreated());

        trialOrder(trial, "x@example.com", UUID.randomUUID(), false).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
        trialOrder(trial, "not-an-email", UUID.randomUUID(), true).andExpect(status().isBadRequest());
        trialOrder(single, "x@example.com", UUID.randomUUID(), true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOT_A_TRIAL"));
        // Sản phẩm học thử không đi đường mua.
        Map<String, Object> order = new HashMap<>();
        order.put("productId", trial);
        order.put("email", "x@example.com");
        order.put("provider", "BANK_QR");
        order.put("acceptTerms", true);
        order.put("requestId", UUID.randomUUID());
        order.put("country", "VN");
        mvc.perform(post("/api/public/shop/orders").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(order)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PRODUCT_IS_TRIAL"));

        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'shop.trials_per_day_per_ip'");
        jdbc.update("DELETE FROM rate_limits");
        trialOrder(trial, "a1@example.com", UUID.randomUUID(), true).andExpect(status().isCreated());
        trialOrder(trial, "a2@example.com", UUID.randomUUID(), true).andExpect(status().isCreated());
        trialOrder(trial, "a3@example.com", UUID.randomUUID(), true).andExpect(status().isCreated());
        trialOrder(trial, "a4@example.com", UUID.randomUUID(), true).andExpect(status().isTooManyRequests());
    }

    @Test
    void aTrialThatCannotIssueACodeIsRefusedWithoutLeavingAnOrderBehind() throws Exception {
        jdbc.update("UPDATE centers SET credit_balance = 0 WHERE id = ?", center);
        trialOrder(trial, "phuhuynh@example.com", UUID.randomUUID(), true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_UNAVAILABLE"));
        assertThat(count("course_orders")).isZero();
        // Trung tâm hết credit rồi có lại: email đó học thử được (đơn lỗi không giữ chỗ).
        jdbc.update("UPDATE centers SET credit_balance = 5 WHERE id = ?", center);
        trialOrder(trial, "phuhuynh@example.com", UUID.randomUUID(), true).andExpect(status().isCreated());
    }

    @Test
    void aChildOnATrialCanStillBuyAndActivateThePaidPackageOfTheSameCourse() throws Exception {
        UUID sameCourse = createProduct("TRIAL-2", "TRIAL", "Học thử khoá đầy đủ", 1, 0, fullCourse);
        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        trialOrder(sameCourse, "phuhuynh@example.com", UUID.randomUUID(), true).andExpect(status().isCreated());
        trialOrder(sameCourse, "khac@example.com", UUID.randomUUID(), true).andExpect(status().isCreated());
        List<String> trials = jdbc.queryForList("SELECT code FROM activation_codes", String.class);
        activate(mai, trials.get(0), false).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT trial FROM enrollments", Boolean.class)).isTrue();

        // Còn cả tháng học thử: vẫn mua được, nhưng không cộng thêm lượt học thử thứ hai.
        held(mai).andExpect(jsonPath("$.length()").value(0));
        activate(mai, trials.get(1), true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_OWNED"));
        jdbc.update("INSERT INTO center_payment_accounts (center_id, kind, bank_code, bank_bin, account_number, account_name) VALUES (?, 'BANK_QR', 'VCB', '970436', '0123456789', 'TRUNG TAM A')", center);
        UUID order = UUID.fromString(body(signedInOrder(mai, single).andExpect(status().isCreated())).get("id").asText());
        mvc.perform(post("/api/admin/shop/orders/" + order + "/mark-paid").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(owner)).andExpect(status().isOk());
        String paid = jdbc.queryForObject("SELECT c.code FROM activation_codes c JOIN course_orders o ON o.code_id = c.id WHERE o.id = ?", String.class, order);
        activate(mai, paid, false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_ACTIVE"));
        activate(mai, paid, true).andExpect(status().isOk());

        // Đã là gói trả tiền: từ đây tính là đã có khoá.
        assertThat(jdbc.queryForObject("SELECT trial FROM enrollments", Boolean.class)).isFalse();
        held(mai).andExpect(jsonPath("$.length()").value(1));
        signedInOrder(mai, single).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_OWNED"));
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private ResultActions activate(StudentFixtures.Browser by, String code, boolean confirmRenew) throws Exception {
        return mvc.perform(post("/api/student/activate").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", code, "acceptTerms", true, "confirmRenew", confirmRenew))));
    }

    private ResultActions held(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(get("/api/student/course-store/held").header("X-Forwarded-Host", HOST).cookie(by.cookies())).andExpect(status().isOk());
    }

    private ResultActions signedInOrder(StudentFixtures.Browser by, UUID product) throws Exception {
        Map<String, Object> order = new HashMap<>();
        order.put("productId", product);
        order.put("email", "phuhuynh@example.com");
        order.put("provider", "BANK_QR");
        order.put("acceptTerms", true);
        order.put("requestId", UUID.randomUUID());
        order.put("country", "VN");
        return mvc.perform(post("/api/student/course-store/orders").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(order)));
    }

    private ResultActions trialOrder(UUID product, String email, UUID requestId, boolean terms) throws Exception {
        return trialOrder(product, email, requestId, terms, "Minh An");
    }

    private ResultActions trialOrder(UUID product, String email, UUID requestId, boolean terms, String childName) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("productId", product);
        body.put("email", email);
        body.put("childName", childName);
        body.put("locale", "vi");
        body.put("acceptTerms", terms);
        body.put("requestId", requestId);
        body.put("country", "VN"); // khoá mới chỉ bán ở nước của trung tâm (V160)
        return mvc.perform(post("/api/public/shop/trials").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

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
        return UUID.fromString(json.readTree(body).get("id").asText());
    }

    private UUID createProduct(String sku, String kind, String name, int months, long price, UUID... courseIds) throws Exception {
        String created = createProductRaw(sku, kind, name, months, price, null, List.of(courseIds)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(created).get("id").asText());
    }

    private ResultActions createProductRaw(String sku, String kind, String name, int months, long price, Long listPrice, List<UUID> courseIds) throws Exception {
        Map<String, Object> product = new HashMap<>();
        product.put("sku", sku);
        product.put("kind", kind);
        product.put("name", name);
        product.put("durationMonths", months);
        product.put("priceVnd", price);
        product.put("listPriceVnd", listPrice);
        product.put("active", true);
        product.put("sortOrder", 0);
        product.put("courseIds", courseIds);
        return mvc.perform(post("/api/admin/shop/products").header("X-Forwarded-Host", HOST).header("Origin", ORIGIN).cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(product)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
