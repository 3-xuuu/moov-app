package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.testsupport.CourseTranslations;
import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cửa hàng khoá (Nhóm 11, K1): sản phẩm (quyền, luật khoá, công khai chỉ thấy sản phẩm đang bán), tạo đơn của phụ huynh (hạn mức,
 * gửi lặp, token), xác nhận đã nhận tiền (đúng một mã dù xác nhận nhiều lần, kể cả song song; credit trừ một lần; email mã hoá),
 * Combo kích hoạt cấp cả các khoá, trung tâm bán lẻ của Moov không trừ credit, trung tâm A không đụng được dữ liệu của B.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ShopIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String PARENT = "phuhuynh.minhan@example.com";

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
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID courseJr;
    UUID courseStage;
    UUID courseB;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        staff = new StaffFixtures(mvc, jdbc, encoder);
        students = new StudentFixtures(mvc, jdbc, outbox);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        jdbc.update("UPDATE centers SET credit_balance = 100 WHERE id IN (?, ?)", centerA, centerB);
        courseJr = createCourse("a", ownerA, "Sân khấu Bé");
        courseStage = createCourse("a", ownerA, "Sân khấu Khối");
        courseB = createCourse("b", ownerB, "STEAM 1");
        jdbc.update("INSERT INTO center_payment_accounts (center_id, kind, bank_code, bank_bin, account_number, account_name) VALUES (?, 'BANK_QR', 'VCB', '970436', '0123456789', 'TRUNG TAM A') ON CONFLICT DO NOTHING", centerA);
        jdbc.update("INSERT INTO center_payment_accounts (center_id, kind, bank_code, bank_bin, account_number, account_name) VALUES (?, 'BANK_QR', 'VCB', '970436', '0123456789', 'TRUNG TAM A') ON CONFLICT DO NOTHING", centerB);
    }

    @AfterEach
    void cleanUp() {
        clean();
    }

    private void clean() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email', 'shop.public_reads_per_minute')");
    }

    // ── Sản phẩm ──────────────────────────────────────────────────────────────

    @Test
    void anOwnerCreatesProductsAndATeacherOrOutsiderCannot() throws Exception {
        createProduct("a", ownerA, single("JR-6", courseJr, true)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("JR-6")).andExpect(jsonPath("$.courses[0].title").value("Sân khấu Bé"))
                .andExpect(jsonPath("$.priceVnd").value(599000)).andExpect(jsonPath("$.listPriceVnd").value(999000));
        createProduct("a", teacherA, single("JR-6B", courseJr, true)).andExpect(status().isForbidden());
        // Chủ trung tâm B đăng nhập ở host của A: không phải thành viên.
        createProduct("a", ownerB, single("JR-6C", courseJr, true)).andExpect(status().isForbidden());
        // Khoá của trung tâm B không bán được ở trung tâm A.
        createProduct("a", ownerA, single("B-6", courseB, true)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));

        assertThat(count("course_products")).isEqualTo(1);
        // Trung tâm B không thấy sản phẩm của A.
        mvc.perform(get("/api/admin/shop/products").header("X-Forwarded-Host", host("b")).cookie(ownerB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aLegacyProductRequestCannotIncludeFreeAiTurns() throws Exception {
        Map<String, Object> product = single("JR-BUDDY", courseJr, true);
        product.put("aiBuddyIncluded", true);
        product.put("aiBuddyDailyCap", 30);
        createProduct("a", ownerA, product).andExpect(status().isCreated())
                .andExpect(jsonPath("$.aiBuddyIncluded").value(false))
                .andExpect(jsonPath("$.aiBuddyDailyCap").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT ai_buddy_included FROM course_products WHERE sku = 'JR-BUDDY'", Boolean.class)).isFalse();
        mvc.perform(get("/api/public/shop/products").header("X-Forwarded-Host", host("a")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].aiBuddyIncluded").value(false));
    }

    @Test
    void productRulesAreEnforced() throws Exception {
        createProduct("a", ownerA, single("JR-6", courseJr, true)).andExpect(status().isCreated());
        createProduct("a", ownerA, single("JR-6", courseStage, true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SKU_TAKEN"));
        // Lẻ có đúng một khoá, Combo có từ hai khoá.
        Map<String, Object> twoCourses = single("X1", courseJr, true);
        twoCourses.put("courseIds", List.of(courseJr, courseStage));
        createProduct("a", ownerA, twoCourses).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_COURSES"));
        Map<String, Object> oneCourseCombo = combo("X2", List.of(courseJr), true);
        createProduct("a", ownerA, oneCourseCombo).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_COURSES"));
        Map<String, Object> duplicated = combo("X3", List.of(courseJr, courseJr), true);
        createProduct("a", ownerA, duplicated).andExpect(status().isBadRequest());
        // Niêm yết không thấp hơn giá bán, thời hạn trong 1/3/6/9/12.
        Map<String, Object> lowList = single("X4", courseJr, true);
        lowList.put("listPriceVnd", 100000);
        createProduct("a", ownerA, lowList).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_LIST_PRICE"));
        Map<String, Object> badMonths = single("X5", courseJr, true);
        badMonths.put("durationMonths", 5);
        createProduct("a", ownerA, badMonths).andExpect(status().isBadRequest());
        // Trần số sản phẩm theo setting.
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'shop.max_products_per_center'");
        try {
            createProduct("a", ownerA, single("JR-9", courseJr, true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRODUCT_LIMIT"));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'shop.max_products_per_center'");
        }
    }

    @Test
    void theStorefrontShowsOnlyActiveProductsWithoutInternalFields() throws Exception {
        createProduct("a", ownerA, single("JR-6", courseJr, true)).andExpect(status().isCreated());
        createProduct("a", ownerA, single("ST-6", courseStage, false)).andExpect(status().isCreated());

        mvc.perform(get("/api/public/shop/products").header("X-Forwarded-Host", host("a")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Sân khấu Bé"))
                .andExpect(jsonPath("$[0].courses[0]").value("Sân khấu Bé")).andExpect(jsonPath("$[0].sku").doesNotExist())
                .andExpect(jsonPath("$[0].active").doesNotExist());
        // Trung tâm B không có sản phẩm nào.
        mvc.perform(get("/api/public/shop/products").header("X-Forwarded-Host", host("b"))).andExpect(jsonPath("$.length()").value(0));
    }

    // ── Tên và mô tả gói theo ngôn ngữ ────────────────────────────────────────

    @Test
    void productTextsAreSavedReplacedKeptWhenAbsentAndBlanksAreDropped() throws Exception {
        Map<String, Object> product = single("JR-6", courseJr, true);
        product.put("texts", Map.of("en", Map.of("name", "  Junior pack  ", "description", " "), "fr", Map.of("description", "Description FR"),
                "zh", Map.of("name", " ", "description", "")));
        UUID id = productId(createProduct("a", ownerA, product).andExpect(jsonPath("$.texts.en.name").value("Junior pack"))
                .andExpect(jsonPath("$.texts.en.description").isEmpty()).andExpect(jsonPath("$.texts.fr.description").value("Description FR"))
                .andExpect(jsonPath("$.texts.zh").doesNotExist()));
        mvc.perform(get("/api/admin/shop/products/" + id).header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(jsonPath("$.texts.length()").value(2)).andExpect(jsonPath("$.texts.en.name").value("Junior pack"));
        mvc.perform(get("/api/admin/shop/products").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(jsonPath("$[0].texts.fr.description").value("Description FR"));

        // Không gửi texts (hay gửi null) thì giữ nguyên.
        product.remove("texts");
        updateProduct("a", ownerA, id, product).andExpect(status().isOk()).andExpect(jsonPath("$.texts.length()").value(2));
        product.put("texts", null);
        updateProduct("a", ownerA, id, product).andExpect(status().isOk()).andExpect(jsonPath("$.texts.length()").value(2));
        // Gửi thì thay toàn bộ; map rỗng là xoá hết.
        product.put("texts", Map.of("es", Map.of("name", "Paquete")));
        updateProduct("a", ownerA, id, product).andExpect(status().isOk()).andExpect(jsonPath("$.texts.length()").value(1))
                .andExpect(jsonPath("$.texts.es.name").value("Paquete"));
        product.put("texts", Map.of());
        updateProduct("a", ownerA, id, product).andExpect(status().isOk()).andExpect(jsonPath("$.texts.length()").value(0));
        assertThat(count("course_product_texts")).isZero();
    }

    @Test
    void productTextsInAnUnsupportedLanguageOrTooLongAreRefused() throws Exception {
        Map<String, Object> product = single("JR-6", courseJr, true);
        for (Map<String, Object> texts : List.<Map<String, Object>>of(Map.of("ja", Map.of("name", "x")), Map.of("EN", Map.of("name", "x")),
                Map.of("en", Map.of("name", "x".repeat(121))), Map.of("en", Map.of("description", "x".repeat(501))))) {
            product.put("texts", texts);
            createProduct("a", ownerA, product).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TEXTS"));
        }
        assertThat(count("course_products")).isZero();
        product.put("texts", Map.of("en", Map.of("name", "x".repeat(120), "description", "y".repeat(500))));
        createProduct("a", ownerA, product).andExpect(status().isCreated());
    }

    @Test
    void anotherCenterCannotReadOrChangeProductTexts() throws Exception {
        Map<String, Object> product = single("JR-6", courseJr, true);
        product.put("texts", Map.of("en", Map.of("name", "Junior pack")));
        UUID id = productId(createProduct("a", ownerA, product));
        mvc.perform(get("/api/admin/shop/products/" + id).header("X-Forwarded-Host", host("b")).cookie(ownerB))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        mvc.perform(get("/api/admin/shop/products").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/public/shop/products").param("lang", "en").header("X-Forwarded-Host", host("b"))).andExpect(jsonPath("$.length()").value(0));

        Map<String, Object> mine = single("B-6", courseB, true);
        mine.put("texts", Map.of("en", Map.of("name", "Taken over")));
        updateProduct("b", ownerB, id, mine).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        updateProduct("a", ownerB, id, mine).andExpect(status().isForbidden());
        assertThat(jdbc.queryForList("SELECT name FROM course_product_texts WHERE product_id = ?", String.class, id)).containsExactly("Junior pack");
    }

    @Test
    void thePackageTextFollowsTheViewerThenEnglishThenTheOriginalPerFieldAndOrdersKeepTheOriginal() throws Exception {
        jdbc.update("UPDATE centers SET locale = 'vi' WHERE id = ?", centerA);
        Map<String, Object> product = single("JR-6", courseJr, true);
        product.put("name", "Gói Bé");
        product.put("description", "Mô tả gốc");
        product.put("texts", Map.of("en", Map.of("name", "Junior pack"), "fr", Map.of("description", "Description FR")));
        UUID id = productId(createProduct("a", ownerA, product));

        // Trung tâm tiếng Việt: người xem tiếng Việt đọc chữ gốc, không bị đẩy sang tiếng Anh.
        storefront("vi", "Gói Bé", "Mô tả gốc");
        storefront("en", "Junior pack", "Mô tả gốc");
        storefront("fr", "Junior pack", "Description FR");
        storefront("zh", "Junior pack", "Mô tả gốc");
        storefront("xx", "Gói Bé", "Mô tả gốc");
        mvc.perform(get("/api/public/shop/products").header("X-Forwarded-Host", host("a"))).andExpect(jsonPath("$[0].name").value("Gói Bé"));
        mvc.perform(get("/api/public/shop/centers/center-a/products").param("lang", "fr").header("X-Forwarded-Host", "app.moovpark.com"))
                .andExpect(jsonPath("$[0].name").value("Junior pack")).andExpect(jsonPath("$[0].description").value("Description FR"));

        // Trung tâm đổi ngôn ngữ app: gói cũ vẫn là tiếng Việt. Gói tạo SAU đó mới có chữ gốc là tiếng Anh.
        jdbc.update("UPDATE centers SET locale = 'en' WHERE id = ?", centerA);
        storefront("vi", "Gói Bé", "Mô tả gốc");
        storefront("fr", "Junior pack", "Description FR");
        createProduct("a", ownerA, single("ST-6", courseStage, false)).andExpect(status().isCreated());
        assertThat(jdbc.queryForList("SELECT name_lang FROM course_products ORDER BY sku", String.class)).containsExactly("vi", "en");

        // Đặt lại tên thì tên mới là tiếng của trung tâm lúc này; sửa ô khác thì không.
        product.put("priceVnd", 580_000);
        updateProduct("a", ownerA, id, product).andExpect(status().isOk());
        storefront("vi", "Gói Bé", "Mô tả gốc");
        product.put("name", "Kids pack");
        updateProduct("a", ownerA, id, product).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT name_lang FROM course_products WHERE id = ?", String.class, id)).isEqualTo("en");
        product.put("name", "Gói Bé");
        updateProduct("a", ownerA, id, product).andExpect(status().isOk());

        // Đơn chụp tên gốc dù phụ huynh đặt bằng tiếng Anh.
        createOrder("a", id, PARENT, UUID.randomUUID()).andExpect(status().isCreated()).andExpect(jsonPath("$.productName").value("Gói Bé"));
        assertThat(jdbc.queryForObject("SELECT product_name FROM course_orders", String.class)).isEqualTo("Gói Bé");
    }

    // ── Đơn của phụ huynh ─────────────────────────────────────────────────────

    @Test
    void aParentCreatesAnOrderAndASecondSendWithTheSameRequestIdReturnsTheSameOrder() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID request = UUID.randomUUID();

        JsonNode first = body(createOrder("a", product, PARENT, request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.amountMinor").value(59_900_000))
                .andExpect(jsonPath("$.currency").value("VND")).andExpect(jsonPath("$.ref").value(org.hamcrest.Matchers.matchesPattern("[23456789A-HJ-NP-Z]{6}"))));
        JsonNode second = body(createOrder("a", product, PARENT, request).andExpect(status().isOk()));

        assertThat(second.get("id").asText()).isEqualTo(first.get("id").asText());
        assertThat(second.get("accessToken").asText()).isEqualTo(first.get("accessToken").asText());
        assertThat(count("course_orders")).isEqualTo(1);
        // Email người mua không nằm bản rõ trong DB.
        assertThat(jdbc.queryForObject("SELECT buyer_email_enc FROM course_orders", byte[].class)).isNotEmpty();
        assertThat(new String(jdbc.queryForObject("SELECT buyer_email_enc FROM course_orders", byte[].class), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("phuhuynh");
        // Cùng requestId cho sản phẩm khác là lỗi của người gọi.
        UUID other = productId(createProduct("a", ownerA, single("ST-6", courseStage, true)));
        createOrder("a", other, PARENT, request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void orderCreationValidatesTermsEmailProviderAndProduct() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID inactive = productId(createProduct("a", ownerA, single("ST-6", courseStage, false)));

        order("a", product, PARENT, UUID.randomUUID(), false, "BANK_QR").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
        order("a", product, "not-an-email", UUID.randomUUID(), true, "BANK_QR").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EMAIL"));
        order("a", product, "a b@x.com", UUID.randomUUID(), true, "BANK_QR").andExpect(status().isBadRequest());
        order("a", product, PARENT, UUID.randomUUID(), true, "VNPAY").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PROVIDER_NOT_AVAILABLE"));
        createOrder("a", inactive, PARENT, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        // Sản phẩm của A đặt ở host của B: không có.
        createOrder("b", product, PARENT, UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        assertThat(count("course_orders")).isZero();
    }

    @Test
    void ordersAreRateLimitedPerIpAndPerBuyer() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'shop.orders_per_day_per_email'");
        createOrder("a", product, PARENT, UUID.randomUUID()).andExpect(status().isCreated());
        createOrder("a", product, PARENT, UUID.randomUUID()).andExpect(status().isCreated());
        createOrder("a", product, PARENT, UUID.randomUUID()).andExpect(status().isTooManyRequests());
        createOrder("a", product, "khac@example.com", UUID.randomUUID()).andExpect(status().isCreated());

        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'shop.orders_per_hour_per_ip'");
        jdbc.update("DELETE FROM rate_limits");
        for (int i = 0; i < 3; i++) {
            createOrder("a", product, "p" + i + "@example.com", UUID.randomUUID(), "10.0.0.9").andExpect(status().isCreated());
        }
        createOrder("a", product, "p9@example.com", UUID.randomUUID(), "10.0.0.9").andExpect(status().isTooManyRequests());
    }

    @Test
    void theShopRefusesOrdersWhenTheCenterCannotIssueTheCode() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));

        jdbc.update("UPDATE centers SET credit_balance = 0 WHERE id = ?", centerA);
        createOrder("a", product, PARENT, UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_UNAVAILABLE"));
        jdbc.update("UPDATE centers SET credit_balance = 5, code_issuing_blocked = true WHERE id = ?", centerA);
        createOrder("a", product, PARENT, UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_UNAVAILABLE"));
        jdbc.update("UPDATE centers SET code_issuing_blocked = false, status = 'SUSPENDED' WHERE id = ?", centerA);
        createOrder("a", product, PARENT, UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_UNAVAILABLE"));
        assertThat(count("course_orders")).isZero();
    }

    // ── Xác nhận đã nhận tiền ─────────────────────────────────────────────────

    @Test
    void revenueUsesVietnamPaymentMonthAndKeepsCurrenciesAndCentersSeparate() throws Exception {
        UUID productA = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID productB = productId(createProduct("b", ownerB, single("B-6", courseB, true)));
        UUID first = UUID.fromString(body(createOrder("a", productA, PARENT, UUID.randomUUID())).path("id").asText());
        UUID dollars = UUID.fromString(body(createOrder("a", productA, PARENT, UUID.randomUUID())).path("id").asText());
        UUID nextMonth = UUID.fromString(body(createOrder("a", productA, PARENT, UUID.randomUUID())).path("id").asText());
        UUID free = UUID.fromString(body(createOrder("a", productA, PARENT, UUID.randomUUID())).path("id").asText());
        createOrder("a", productA, PARENT, UUID.randomUUID()).andExpect(status().isCreated()); // chưa trả tiền
        UUID otherCenter = UUID.fromString(body(createOrder("b", productB, PARENT, UUID.randomUUID())).path("id").asText());

        markPaid("a", ownerA, first).andExpect(status().isOk());
        OffsetDateTime monthStart = OffsetDateTime.parse("2025-07-31T17:00:00Z"); // 00:00 ngày 1/8 ở Việt Nam
        jdbc.update("UPDATE course_orders SET paid_at = ? WHERE id = ?", monthStart, first);
        jdbc.update("UPDATE course_orders SET status = 'PAID', paid_at = ?, currency = 'USD', amount_minor = 1500 WHERE id = ?", monthStart, dollars);
        jdbc.update("UPDATE course_orders SET status = 'PAID', paid_at = ?, provider = 'FREE', kind = 'TRIAL', amount_minor = 0 WHERE id = ?", monthStart, free);
        jdbc.update("UPDATE course_orders SET status = 'PAID', paid_at = ? WHERE id = ?", monthStart, otherCenter);
        jdbc.update("UPDATE course_orders SET status = 'PAID', paid_at = ? WHERE id = ?", OffsetDateTime.parse("2025-08-31T17:00:00Z"), nextMonth);

        String path = "/api/admin/shop/orders/revenue/summary";
        // Đúng 00:00 ngày 1/8 giờ Việt Nam thuộc tháng 8; đúng 00:00 ngày 1/9 thì không.
        mvc.perform(get(path).param("from", "2025-08-01").param("to", "2025-08-31").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.group").value("DAY"))
                .andExpect(jsonPath("$.totals.length()").value(2))
                .andExpect(jsonPath("$.totals[0].currency").value("USD")).andExpect(jsonPath("$.totals[0].amountMinor").value(1500))
                .andExpect(jsonPath("$.totals[1].currency").value("VND")).andExpect(jsonPath("$.totals[1].amountMinor").value(59900000))
                .andExpect(jsonPath("$.products[1].productId").value(productA.toString())).andExpect(jsonPath("$.products[1].orderCount").value(1))
                .andExpect(jsonPath("$.methods.length()").value(2)).andExpect(jsonPath("$.methods[1].provider").value("BANK_QR"))
                // Đủ 31 cột ngày, ngày không có đơn để trống.
                .andExpect(jsonPath("$.series.length()").value(31)).andExpect(jsonPath("$.series[0].start").value("2025-08-01"))
                .andExpect(jsonPath("$.series[0].totals.length()").value(2)).andExpect(jsonPath("$.series[1].totals.length()").value(0))
                .andExpect(jsonPath("$.previousFrom").value("2025-07-01")).andExpect(jsonPath("$.previousTo").value("2025-07-31"))
                .andExpect(jsonPath("$.previousTotals.length()").value(0))
                .andExpect(jsonPath("$.cards.all.length()").value(2)).andExpect(jsonPath("$.cards.today.length()").value(0));
        // Ngày 31/8 của kỳ trước nằm đúng trước ranh giới.
        mvc.perform(get(path).param("from", "2025-09-01").param("to", "2025-09-30").param("group", "MONTH").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.series.length()").value(1)).andExpect(jsonPath("$.series[0].start").value("2025-09-01"))
                .andExpect(jsonPath("$.totals[0].orderCount").value(1)).andExpect(jsonPath("$.previousTotals.length()").value(2));
        // Tất cả: từ đơn trả tiền đầu tiên, không có kỳ trước.
        mvc.perform(get(path).param("group", "YEAR").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.from").value("2025-08-01")).andExpect(jsonPath("$.previousFrom").doesNotExist())
                .andExpect(jsonPath("$.series[0].start").value("2025-01-01")).andExpect(jsonPath("$.totals[1].orderCount").value(2));
        // Đơn trả hôm nay vào thẻ Hôm nay, Tháng này, Năm nay.
        jdbc.update("UPDATE course_orders SET paid_at = now() WHERE id = ?", nextMonth);
        mvc.perform(get(path).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.cards.today[0].amountMinor").value(59900000)).andExpect(jsonPath("$.cards.month[0].orderCount").value(1))
                .andExpect(jsonPath("$.cards.year[0].orderCount").value(1)).andExpect(jsonPath("$.cards.all[1].orderCount").value(2));
        // Trung tâm B chỉ thấy đơn của mình và không xem được của A.
        mvc.perform(get(path).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk())
                .andExpect(jsonPath("$.cards.all.length()").value(1)).andExpect(jsonPath("$.cards.all[0].orderCount").value(1));
        mvc.perform(get(path).header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isForbidden());
        mvc.perform(get(path).header("X-Forwarded-Host", host("a")).cookie(ownerB)).andExpect(status().isForbidden());
        for (String[] bad : new String[][]{{"from", "2025-99-01"}, {"to", "2999-01-01"}, {"group", "WEEK"}}) {
            mvc.perform(get(path).param(bad[0], bad[1]).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isBadRequest());
        }
        mvc.perform(get(path).param("from", "2024-01-01").param("to", "2025-08-31").param("group", "DAY").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REVENUE_RANGE_TOO_LONG"));
        mvc.perform(get(path).param("from", "1999-01-01").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REVENUE_RANGE_INVALID"));
    }

    @Test
    void thePreviousPeriodMatchesMonthToDateAndYearToDate() {
        assertThat(ShopRevenue.previous(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-22"), null))
                .containsExactly(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-22"));
        assertThat(ShopRevenue.previous(LocalDate.parse("2026-03-01"), LocalDate.parse("2026-03-31"), null))
                .containsExactly(LocalDate.parse("2026-02-01"), LocalDate.parse("2026-02-28"));
        assertThat(ShopRevenue.previous(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-22"), null))
                .containsExactly(LocalDate.parse("2025-01-01"), LocalDate.parse("2025-12-22"));
        assertThat(ShopRevenue.previous(LocalDate.parse("2026-12-16"), LocalDate.parse("2026-12-22"), null))
                .containsExactly(LocalDate.parse("2026-12-09"), LocalDate.parse("2026-12-15"));
        // "7 ngày gần nhất" tình cờ bắt đầu từ mùng 1 vẫn so với 7 ngày ngay trước.
        assertThat(ShopRevenue.previous(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-07"), ShopRevenue.Compare.DAYS))
                .containsExactly(LocalDate.parse("2026-11-24"), LocalDate.parse("2026-11-30"));
            // Trong tháng 1, "năm nay" và "tháng này" là cùng một khoảng: năm nay so cùng kỳ năm trước, tháng này so tháng 12.
        assertThat(ShopRevenue.previous(LocalDate.parse("2027-01-01"), LocalDate.parse("2027-01-15"), ShopRevenue.Compare.YEAR))
                .containsExactly(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-15"));
        assertThat(ShopRevenue.previous(LocalDate.parse("2027-01-01"), LocalDate.parse("2027-01-15"), null))
                .containsExactly(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-15"));
    }

    @Test
    void markingPaidIssuesOneCodeChargesCreditAndEmailsItEncrypted() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        JsonNode created = body(createOrder("a", product, PARENT, UUID.randomUUID()).andExpect(status().isCreated()));
        UUID orderId = UUID.fromString(created.get("id").asText());
        String token = created.get("accessToken").asText();

        // Chưa trả tiền: trang cảm ơn chưa có mã.
        orderStatus("a", orderId, token).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.code").doesNotExist());

        markPaid("a", ownerA, orderId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.paidAt").isNotEmpty())
                .andExpect(jsonPath("$.buyerEmail").value("ph***an@example.com"));

        assertThat(count("code_batches")).isEqualTo(1);
        assertThat(count("activation_codes")).isEqualTo(1);
        Map<String, Object> batch = jdbc.queryForMap("SELECT created_by, source_ref, quantity, credit_per_code, duration_months, course_id FROM code_batches");
        assertThat(batch).containsEntry("created_by", null).containsEntry("source_ref", "shop-order:" + orderId).containsEntry("quantity", 1)
                .containsEntry("credit_per_code", 1).containsEntry("duration_months", 6).containsEntry("course_id", courseJr);
        assertThat(balance(centerA)).isEqualTo(99);
        assertThat(jdbc.queryForMap("SELECT delta, ref_id FROM credit_ledger WHERE entry_type = 'CODE_ISSUE'")).containsEntry("delta", -1);

        // Email: mẫu activation-code, mã mã hoá trong payload, địa chỉ đúng của phụ huynh.
        Map<String, Object> mail = jdbc.queryForMap("SELECT to_email, template, locale, payload::text AS payload FROM email_outbox");
        String plain = jdbc.queryForObject("SELECT code FROM activation_codes", String.class);
        assertThat(mail).containsEntry("to_email", PARENT).containsEntry("template", "activation-code").containsEntry("locale", "vi");
        assertThat((String) mail.get("payload")).contains("\"code\": \"enc:").doesNotContain(plain).contains("center-a")
                .contains("\"courseTitle\": \"Sân khấu Bé\"");

        // Trang cảm ơn hiện mã cho đúng token; token sai hay thiếu thì 404.
        orderStatus("a", orderId, token).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.code").value(display(plain)));
        orderStatus("a", orderId, "0".repeat(32)).andExpect(status().isNotFound());
        orderStatus("a", orderId, null).andExpect(status().isNotFound());
        orderStatus("b", orderId, token).andExpect(status().isNotFound());
        assertThat(jdbc.queryForMap("SELECT actor_type, center_id FROM audit_log WHERE action = 'shop.order_paid'")).containsEntry("actor_type", "STAFF").containsEntry("center_id", centerA);
        // Hộp thư nhân sự: chỉ chủ trung tâm, không có email hay tên người mua.
        assertThat(StaffNoticeRows.of(jdbc, "ORDER_PAID")).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "owner-a@example.com").containsEntry("owner_only", true).containsEntry("center_id", centerA)
                    .containsEntry("dedupe_key", "order:" + orderId);
            assertThat(row.get("params").toString()).contains("\"orderId\"", "\"ref\"", "\"productName\"", "\"amountMinor\"", "\"currency\"").doesNotContain("@");
        });
    }

    @Test
    void theCodeEmailNamesTheCourseInTheBuyersLanguage() throws Exception {
        CourseTranslations.publish(jdbc, courseJr, Map.of("en", "Junior stage"));
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID french = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID()).andExpect(status().isCreated())).get("id").asText());
        jdbc.update("UPDATE course_orders SET locale = 'fr' WHERE id = ?", french);

        markPaid("a", ownerA, french).andExpect(status().isOk());

        // Khoá chưa có tên tiếng Pháp: người mua đọc tiếng Anh, không phải tên gốc.
        assertThat(jdbc.queryForObject("SELECT payload ->> 'courseTitle' FROM email_outbox WHERE template = 'activation-code' AND locale = 'fr'", String.class)).isEqualTo("Junior stage");
    }

    @Test
    void markingPaidTwiceOrInParallelStillIssuesExactlyOneCode() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID orderId = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());

        markPaid("a", ownerA, orderId).andExpect(status().isOk());
        markPaid("a", ownerA, orderId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
        assertThat(count("activation_codes")).isEqualTo(1);

        UUID second = UUID.fromString(body(createOrder("a", product, "khac@example.com", UUID.randomUUID())).get("id").asText());
        List<Integer> statuses = inParallel(6, () -> markPaid("a", ownerA, second).andReturn().getResponse().getStatus());
        assertThat(statuses).containsOnly(200);

        assertThat(count("activation_codes")).isEqualTo(2);
        assertThat(count("code_batches")).isEqualTo(2);
        assertThat(count("email_outbox")).isEqualTo(2);
        assertThat(balance(centerA)).isEqualTo(98);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credit_ledger WHERE entry_type = 'CODE_ISSUE'", Long.class)).isEqualTo(2);
        assertThat(StaffNoticeRows.of(jdbc, "ORDER_PAID")).as("xác nhận lặp hay song song vẫn một thông báo mỗi đơn").hasSize(2);
    }

    @Test
    void aCancelledOrderCannotBePaidAndAPaidOrderCannotBeCancelled() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID cancelled = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());
        UUID paid = UUID.fromString(body(createOrder("a", product, "khac@example.com", UUID.randomUUID())).get("id").asText());

        postAs("a", ownerA, "/api/admin/shop/orders/" + cancelled + "/cancel").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        postAs("a", ownerA, "/api/admin/shop/orders/" + cancelled + "/cancel").andExpect(status().isOk());
        markPaid("a", ownerA, cancelled).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_CANCELLED"));
        markPaid("a", ownerA, paid).andExpect(status().isOk());
        postAs("a", ownerA, "/api/admin/shop/orders/" + paid + "/cancel").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_ALREADY_PAID"));
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void anOrderThatExpiredStillPaysBecauseTheMoneyAlreadyArrived() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID orderId = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());
        jdbc.update("UPDATE course_orders SET expires_at = now() - interval '1 hour'");

        mvc.perform(get("/api/admin/shop/orders?status=EXPIRED").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].status").value("EXPIRED"));
        markPaid("a", ownerA, orderId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
        assertThat(count("activation_codes")).isEqualTo(1);
    }

    @Test
    void notEnoughCreditWhenTheMoneyArrivesLeavesTheOrderPendingAndChangesNothing() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID orderId = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());
        jdbc.update("UPDATE centers SET credit_balance = 0 WHERE id = ?", centerA);

        markPaid("a", ownerA, orderId).andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT status FROM course_orders", String.class)).isEqualTo("PENDING");
        assertThat(count("code_batches")).isZero();
        assertThat(count("activation_codes")).isZero();
        assertThat(count("email_outbox")).isZero();
        assertThat(StaffNoticeRows.of(jdbc, "ORDER_PAID")).as("rollback thì không còn thông báo").isEmpty();
        // Nạp credit rồi xác nhận lại thì ra đúng một mã.
        jdbc.update("UPDATE centers SET credit_balance = 5 WHERE id = ?", centerA);
        markPaid("a", ownerA, orderId).andExpect(status().isOk());
        assertThat(count("activation_codes")).isEqualTo(1);
        assertThat(StaffNoticeRows.of(jdbc, "ORDER_PAID")).hasSize(1);
    }

    @Test
    void onlyTheOwnerOfTheCenterManagesItsOrders() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID orderId = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());

        markPaid("a", teacherA, orderId).andExpect(status().isForbidden());
        // Chủ trung tâm B ở host của B: đơn của A không tồn tại. Ở host của A: không phải thành viên.
        markPaid("b", ownerB, orderId).andExpect(status().isNotFound());
        markPaid("a", ownerB, orderId).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/shop/orders").header("X-Forwarded-Host", host("b")).cookie(ownerB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/shop/orders/" + orderId).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        assertThat(count("activation_codes")).isZero();
    }

    @Test
    void resendingTheCodeIsLimitedAndOnlyForUnusedCodes() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID orderId = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());

        postAs("a", ownerA, "/api/admin/shop/orders/" + orderId + "/resend").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_PAID"));
        markPaid("a", ownerA, orderId).andExpect(status().isOk());
        for (int i = 0; i < 3; i++) {
            postAs("a", ownerA, "/api/admin/shop/orders/" + orderId + "/resend").andExpect(status().isNoContent());
        }
        postAs("a", ownerA, "/api/admin/shop/orders/" + orderId + "/resend").andExpect(status().isTooManyRequests());
        assertThat(count("email_outbox")).isEqualTo(4);

        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE activation_codes SET status = 'CANCELLED', cancelled_at = now()");
        postAs("a", ownerA, "/api/admin/shop/orders/" + orderId + "/resend").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODE_NOT_SENDABLE"));
    }

    // ── Combo và trung tâm bán lẻ của Moov ────────────────────────────────────

    @Test
    void aComboCodeGrantsEveryCourseWithTheSameExpiryAndChargesCreditPerCourse() throws Exception {
        UUID product = productId(createProduct("a", ownerA, combo("CB-12", List.of(courseJr, courseStage), true)));
        UUID orderId = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());
        markPaid("a", ownerA, orderId).andExpect(status().isOk());

        // Hai khoá, mỗi khoá 1 credit.
        assertThat(balance(centerA)).isEqualTo(98);
        assertThat(jdbc.queryForList("SELECT course_id FROM code_batch_extra_courses", UUID.class)).containsExactly(courseStage);
        String code = jdbc.queryForObject("SELECT code FROM activation_codes", String.class);

        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        activate("a", mai, code).andExpect(status().isOk());

        List<Map<String, Object>> rows = jdbc.queryForList("SELECT course_id, access_end FROM enrollments ORDER BY course_id");
        assertThat(rows).extracting(r -> r.get("course_id")).containsExactlyInAnyOrder(courseJr, courseStage);
        assertThat(rows.get(0).get("access_end")).isEqualTo(rows.get(1).get("access_end"));
        assertThat(jdbc.queryForObject("SELECT (access_end - access_start) > interval '364 days' FROM enrollments LIMIT 1", Boolean.class)).isTrue();
        // Mã đã dùng: trang cảm ơn không hiện lại, danh sách đơn ghi mã đã kích hoạt.
        mvc.perform(get("/api/admin/shop/orders").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(jsonPath("$.items[0].codeActivated").value(true));
    }

    @Test
    void aComboCodeAddsToAnAlreadyActiveCourseWithoutAskingForConfirmation() throws Exception {
        UUID soloProduct = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID comboProduct = productId(createProduct("a", ownerA, combo("CB-12", List.of(courseJr, courseStage), true)));
        UUID solo = UUID.fromString(body(createOrder("a", soloProduct, PARENT, UUID.randomUUID())).get("id").asText());
        UUID combo = UUID.fromString(body(createOrder("a", comboProduct, PARENT, UUID.randomUUID())).get("id").asText());
        markPaid("a", ownerA, solo).andExpect(status().isOk());
        markPaid("a", ownerA, combo).andExpect(status().isOk());
        List<String> codes = jdbc.queryForList("SELECT c.code FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id ORDER BY b.number", String.class);

        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        activate("a", mai, codes.get(0)).andExpect(status().isOk());
        activate("a", mai, codes.get(1)).andExpect(status().isOk());

        // Khoá lẻ (6 tháng) cộng thêm 12 tháng của Combo: dài hơn 17 tháng. Khoá thứ hai chỉ 12 tháng.
        assertThat(jdbc.queryForObject("SELECT (access_end - access_start) > interval '540 days' FROM enrollments WHERE course_id = ?", Boolean.class, courseJr)).isTrue();
        assertThat(jdbc.queryForObject("SELECT (access_end - access_start) < interval '370 days' FROM enrollments WHERE course_id = ?", Boolean.class, courseStage)).isTrue();
    }

    @Test
    void aSignedInStudentCannotBuyACourseTheyAlreadyHaveWhateverTheEmail() throws Exception {
        UUID soloProduct = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        UUID otherProduct = productId(createProduct("a", ownerA, single("ST-6", courseStage, true)));
        UUID comboProduct = productId(createProduct("a", ownerA, combo("CB-12", List.of(courseJr, courseStage), true)));
        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        held(mai).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        UUID solo = UUID.fromString(body(signedInOrder(mai, soloProduct, PARENT).andExpect(status().isCreated())).get("id").asText());
        markPaid("a", ownerA, solo).andExpect(status().isOk());
        activate("a", mai, jdbc.queryForObject("SELECT code FROM activation_codes", String.class)).andExpect(status().isOk());

        held(mai).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].courseId").value(courseJr.toString()))
                .andExpect(jsonPath("$[0].accessEnd").isNotEmpty()).andExpect(jsonPath("$[0].renewFrom").isNotEmpty());
        signedInOrder(mai, soloProduct, "email-khac@example.com").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_OWNED"))
                .andExpect(jsonPath("$.details.currentEnd").isNotEmpty()).andExpect(jsonPath("$.details.renewFrom").isNotEmpty());
        assertThat(count("course_orders")).isEqualTo(1);

        // Khoá chưa có, Combo còn khoá chưa có, em khác, và người mua không đăng nhập: vẫn mua được.
        signedInOrder(mai, otherProduct, PARENT).andExpect(status().isCreated());
        signedInOrder(mai, comboProduct, PARENT).andExpect(status().isCreated());
        signedInOrder(students.login("student2@example.com", null), soloProduct, PARENT).andExpect(status().isCreated());
        createOrder("a", soloProduct, PARENT, UUID.randomUUID()).andExpect(status().isCreated());

        // Sắp hết hạn (cửa sổ của thư nhắc): mua gia hạn được.
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '6 days'");
        held(mai).andExpect(jsonPath("$.length()").value(0));
        signedInOrder(mai, soloProduct, PARENT).andExpect(status().isCreated());

        // Có đủ mọi khoá của Combo: không mua Combo được nữa.
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '60 days'");
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) SELECT student_id, center_id, ?, access_start, access_end FROM enrollments", courseStage);
        signedInOrder(mai, comboProduct, PARENT).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_OWNED"));

        mvc.perform(get("/api/student/course-store/held").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void resendingAnUnpaidOrderIsRefusedOnceTheStudentHasTheCourse() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        UUID request = UUID.randomUUID();
        UUID waiting = UUID.fromString(body(signedInOrder(mai, product, PARENT, request).andExpect(status().isCreated())).get("id").asText());
        signedInOrder(mai, product, PARENT, request).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(waiting.toString()));

        // Khoá vào từ một mã khác trong lúc đơn còn chờ trả: không đưa lại chỗ trả tiền.
        UUID other = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());
        markPaid("a", ownerA, other).andExpect(status().isOk());
        activate("a", mai, jdbc.queryForObject("SELECT code FROM activation_codes", String.class)).andExpect(status().isOk());
        signedInOrder(mai, product, PARENT, request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_OWNED"));

        // Đơn đã trả thì gửi lặp vẫn trả đơn cũ như trước.
        markPaid("a", ownerA, waiting).andExpect(status().isOk());
        signedInOrder(mai, product, PARENT, request).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    void theSignedInStoreSharesThePerIpLimitOfThePublicStore() throws Exception {
        UUID product = productId(createProduct("a", ownerA, single("JR-6", courseJr, true)));
        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        UUID request = UUID.randomUUID();
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'shop.public_reads_per_minute'");
        held(mai).andExpect(status().isOk());
        signedInOrder(mai, product, PARENT, request).andExpect(status().isCreated());
        signedInOrder(mai, product, PARENT, request).andExpect(status().isOk());
        signedInOrder(mai, product, PARENT, request).andExpect(status().isTooManyRequests());
        held(mai).andExpect(status().isTooManyRequests());
    }

    @Test
    void aComboCodeIsRefusedWhenTheStudentAlreadyHasEveryCourseInIt() throws Exception {
        UUID product = productId(createProduct("a", ownerA, combo("CB-12", List.of(courseJr, courseStage), true)));
        for (int i = 0; i < 2; i++) {
            markPaid("a", ownerA, UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText())).andExpect(status().isOk());
        }
        List<String> codes = jdbc.queryForList("SELECT code FROM activation_codes", String.class);
        StudentFixtures.Browser mai = students.login("student1@example.com", null);
        activate("a", mai, codes.get(0)).andExpect(status().isOk());
        List<Map<String, Object>> before = jdbc.queryForList("SELECT course_id, access_end FROM enrollments ORDER BY course_id");

        activate("a", mai, codes.get(1)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ALREADY_OWNED"));

        assertThat(jdbc.queryForList("SELECT course_id, access_end FROM enrollments ORDER BY course_id")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT status FROM activation_codes WHERE code = ?", String.class, codes.get(1))).isEqualTo("AVAILABLE");
    }

    @Test
    void theRetailCenterOfMoovIssuesCodesWithoutChargingCredit() throws Exception {
        UUID product = productId(createProduct("a", ownerA, combo("CB-12", List.of(courseJr, courseStage), true)));
        UUID orderId = UUID.fromString(body(createOrder("a", product, PARENT, UUID.randomUUID())).get("id").asText());
        jdbc.update("UPDATE centers SET credit_balance = 0 WHERE id = ?", centerA);

        // Trung tâm hết credit mà không được miễn: cửa hàng từ chối nhận đơn mới.
        createOrder("a", product, "khac@example.com", UUID.randomUUID()).andExpect(status().isConflict());

        Cookie moovAdmin = moovAdmin();
        mvc.perform(patch("/api/moov-admin/centers/" + centerA + "/shop-credit-exempt").header("X-Forwarded-Host", "app.moovpark.com").header("Origin", ORIGIN)
                        .cookie(moovAdmin).contentType(MediaType.APPLICATION_JSON).content("{\"exempt\":true,\"reason\":\"Trung tâm bán lẻ của Moov\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.exempt").value(true));
        createOrder("a", product, "khac@example.com", UUID.randomUUID()).andExpect(status().isCreated());
        markPaid("a", ownerA, orderId).andExpect(status().isOk());

        assertThat(balance(centerA)).isZero();
        assertThat(count("credit_ledger")).isZero();
        assertThat(jdbc.queryForObject("SELECT credit_per_code FROM code_batches", Integer.class)).isZero();
        assertThat(jdbc.queryForMap("SELECT actor_type, payload->>'exempt' AS exempt FROM audit_log WHERE action = 'center.shop_credit_exempt'"))
                .containsEntry("actor_type", "STAFF").containsEntry("exempt", "true");
        // Chỉ Moov admin đặt cờ: chủ trung tâm không tự miễn credit.
        mvc.perform(patch("/api/moov-admin/centers/" + centerA + "/shop-credit-exempt").header("X-Forwarded-Host", "app.moovpark.com").header("Origin", ORIGIN)
                        .cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content("{\"exempt\":false,\"reason\":\"thử\"}"))
                .andExpect(status().isForbidden());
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

    private Cookie moovAdmin() throws Exception {
        UUID id = staff.createStaff("moov-admin@example.com", "MOOV_ADMIN");
        return staff.login("moov-admin@example.com");
    }

    private UUID createCourse(String suffix, Cookie by, String title) throws Exception {
        String body = mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asText());
    }

    private Map<String, Object> single(String sku, UUID course, boolean active) {
        Map<String, Object> m = new HashMap<>();
        m.put("sku", sku);
        m.put("kind", "SINGLE");
        m.put("name", title(course));
        m.put("durationMonths", 6);
        m.put("priceVnd", 599_000);
        m.put("listPriceVnd", 999_000);
        m.put("active", active);
        m.put("sortOrder", 0);
        m.put("courseIds", List.of(course));
        return m;
    }

    private Map<String, Object> combo(String sku, List<UUID> courses, boolean active) {
        Map<String, Object> m = single(sku, courses.getFirst(), active);
        m.put("kind", "COMBO");
        m.put("name", "Combo");
        m.put("durationMonths", 12);
        m.put("priceVnd", 1_650_000);
        m.put("listPriceVnd", 2_997_000);
        m.put("courseIds", courses);
        return m;
    }

    private String title(UUID course) {
        return jdbc.queryForObject("SELECT title FROM courses WHERE id = ?", String.class, course);
    }

    private ResultActions createProduct(String suffix, Cookie by, Map<String, Object> product) throws Exception {
        return mvc.perform(post("/api/admin/shop/products").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(product)));
    }

    private ResultActions updateProduct(String suffix, Cookie by, UUID id, Map<String, Object> product) throws Exception {
        return mvc.perform(put("/api/admin/shop/products/" + id).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(product)));
    }

    /** Tên và mô tả của gói đầu tiên ở cửa hàng của trung tâm A, cho một ngôn ngữ người xem. */
    private void storefront(String lang, String name, String description) throws Exception {
        mvc.perform(get("/api/public/shop/products").param("lang", lang).header("X-Forwarded-Host", host("a")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value(name)).andExpect(jsonPath("$[0].description").value(description))
                .andExpect(jsonPath("$[0].texts").doesNotExist());
    }

    private UUID productId(ResultActions created) throws Exception {
        return UUID.fromString(body(created.andExpect(status().isCreated())).get("id").asText());
    }

    private ResultActions createOrder(String suffix, UUID product, String email, UUID requestId) throws Exception {
        return order(suffix, product, email, requestId, true, "BANK_QR");
    }

    private ResultActions createOrder(String suffix, UUID product, String email, UUID requestId, String ip) throws Exception {
        return perform(orderRequest(suffix, product, email, requestId, true, "BANK_QR").header("X-Client-IP", ip));
    }

    private ResultActions order(String suffix, UUID product, String email, UUID requestId, boolean terms, String provider) throws Exception {
        return perform(orderRequest(suffix, product, email, requestId, terms, provider));
    }

    private MockHttpServletRequestBuilder orderRequest(String suffix, UUID product, String email, UUID requestId, boolean terms, String provider) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("productId", product);
        request.put("email", email);
        request.put("childName", "Minh An");
        request.put("locale", "vi");
        request.put("provider", provider);
        request.put("acceptTerms", terms);
        request.put("requestId", requestId);
        request.put("country", "VN"); // khoá mới chỉ bán ở nước của trung tâm (V160)
        return post("/api/public/shop/orders").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request));
    }

    private ResultActions held(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(get("/api/student/course-store/held").header("X-Forwarded-Host", host("a")).cookie(by.cookies()));
    }

    private ResultActions signedInOrder(StudentFixtures.Browser by, UUID product, String email) throws Exception {
        return signedInOrder(by, product, email, UUID.randomUUID());
    }

    private ResultActions signedInOrder(StudentFixtures.Browser by, UUID product, String email, UUID requestId) throws Exception {
        Map<String, Object> request = Map.of("productId", product, "email", email, "locale", "vi", "provider", "BANK_QR", "acceptTerms", true,
                "requestId", requestId, "country", "VN");
        return mvc.perform(post("/api/student/course-store/orders").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    private ResultActions orderStatus(String suffix, UUID orderId, String token) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/public/shop/orders/" + orderId).header("X-Forwarded-Host", host(suffix));
        if (token != null) {
            request.header("X-Order-Token", token);
        }
        return mvc.perform(request);
    }

    private ResultActions markPaid(String suffix, Cookie by, UUID orderId) throws Exception {
        return postAs(suffix, by, "/api/admin/shop/orders/" + orderId + "/mark-paid");
    }

    private ResultActions postAs(String suffix, Cookie by, String path) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
    }

    private ResultActions activate(String suffix, StudentFixtures.Browser by, String code) throws Exception {
        return mvc.perform(post("/api/student/activate").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", code, "acceptTerms", true, "confirmRenew", false))));
    }

    private static String display(String code) {
        return code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8, 12) + "-" + code.substring(12);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private int balance(UUID centerId) {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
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
            pool.shutdownNow();
        }
    }
}
