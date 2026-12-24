package com.moovpark.moovapp.shop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.QueryCounter;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Trang tìm khoá công khai (V160): khoá nào được bày ở nước nào, và không mua được gói ngoài nước bán. */
@SpringBootTest
@AutoConfigureMockMvc
class CourseStoreIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    CourseStoreService store;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures staff;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        jdbc.update("UPDATE centers SET name = 'Trường Ánh Dương', credit_balance = 100, directory_listed = true, directory_description = 'x', directory_region = 'x' WHERE id = ?", centerA);
        jdbc.update("UPDATE centers SET billing_country = 'SG', credit_balance = 100, directory_listed = true, directory_description = 'x', directory_region = 'x' WHERE id = ?", centerB);
        ownerA = owner(centerA, "owner-a@example.com");
        ownerB = owner(centerB, "owner-b@example.com");
        for (UUID center : List.of(centerA, centerB)) {
            jdbc.update("INSERT INTO center_payment_accounts (center_id, kind, bank_code, bank_bin, account_number, account_name) VALUES (?, 'BANK_QR', 'VCB', '970436', '0123456789', 'TRUNG TAM')", center);
        }
        store.evict();
    }

    @AfterEach
    void cleanUp() {
        clean();
        store.evict();
    }

    private void clean() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key IN ('shop.orders_per_hour_per_ip', 'shop.orders_per_day_per_email', 'shop.public_reads_per_minute', 'shop.trials_per_day_per_ip')");
    }

    @Test
    void eachCountrySeesOnlyTheCoursesSoldThereCountedByCategory() throws Exception {
        UUID coding = course("a", ownerA, "Lập trình nhập môn", "CODING");
        UUID math = course("b", ownerB, "Toán tư duy", "MATH");
        UUID other = course("a", ownerA, "Khoá tổng hợp", "GENERAL");
        sell("a", ownerA, "c", 500_000, coding);
        sell("b", ownerB, "m", 700_000, math);
        sell("a", ownerA, "g", 300_000, other);

        JsonNode vn = catalog("?country=vn");
        assertThat(ids(vn)).containsExactlyInAnyOrder(coding, other);
        assertThat(vn.at("/total").asInt()).isEqualTo(2);
        // Đủ sáu phân hệ, khoá tổng hợp không thuộc phân hệ nào.
        assertThat(vn.at("/categories")).hasSize(6);
        assertThat(count(vn, "coding")).isEqualTo(1);
        assertThat(count(vn, "stem")).isZero();

        JsonNode sg = catalog("?country=SG");
        assertThat(ids(sg)).containsExactly(math);
        assertThat(count(sg, "stem")).isEqualTo(1);
        assertThat(sg.at("/items/0/centerSlug").asText()).isEqualTo("center-b");
        assertThat(sg.at("/items/0/priceVnd").asLong()).isEqualTo(700_000);
        assertThat(sg.at("/items/0").has("centerName")).isFalse();

        // Chưa biết nước hay nước lạ: chỉ khoá bán ở mọi nước.
        assertThat(ids(catalog(""))).isEmpty();
        everywhere(coding);
        assertThat(ids(catalog(""))).containsExactly(coding);
        assertThat(ids(catalog("?country=ZZ"))).containsExactly(coding);
        assertThat(ids(catalog("?country=SG"))).containsExactlyInAnyOrder(coding, math);

        assertThat(ids(catalog("?country=VN&category=coding"))).containsExactly(coding);
        assertThat(ids(catalog("?country=VN&category=sports"))).isEmpty();
        mvc.perform(get("/api/public/shop/catalog?category=cooking")).andExpect(status().isBadRequest());
    }

    @Test
    void theLinkListHasEveryCoursePageWhateverTheCountry() throws Exception {
        UUID coding = course("a", ownerA, "Lập trình nhập môn", "CODING");
        UUID other = course("b", ownerB, "Khoá tổng hợp", "GENERAL");
        course("a", ownerA, "Khoá chưa bán", "MATH");
        sell("a", ownerA, "c", 500_000, coding);
        sell("b", ownerB, "g", 700_000, other);

        JsonNode links = json.readTree(mvc.perform(get("/api/public/shop/catalog/links")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(links).hasSize(2);
        assertThat(links.findValuesAsText("courseId")).containsExactlyInAnyOrder(coding.toString(), other.toString());
        assertThat(links.findValuesAsText("centerSlug")).containsExactlyInAnyOrder("center-a", "center-b");
    }

    @Test
    void searchFindsTitlesAndCenterNamesWithoutDiacriticsAndPages() throws Exception {
        UUID coding = course("a", ownerA, "Lập trình nhập môn", "CODING");
        UUID math = course("b", ownerB, "Toán tư duy", "MATH");
        everywhere(coding);
        everywhere(math);
        sell("a", ownerA, "c", 500_000, coding);
        sell("b", ownerB, "m", 700_000, math);

        assertThat(ids(catalog("?q=lap trinh"))).containsExactly(coding);
        assertThat(ids(catalog("?q=anh duong"))).containsExactly(coding);
        assertThat(ids(catalog("?q=khong co"))).isEmpty();
        JsonNode second = catalog("?size=1&page=1");
        assertThat(second.at("/total").asInt()).isEqualTo(2);
        assertThat(ids(second)).hasSize(1);
    }

    @Test
    void aComboSellsOnlyWhereAllItsCoursesDo() throws Exception {
        UUID wide = course("a", ownerA, "Khoá rộng", "CODING");
        UUID narrow = course("a", ownerA, "Khoá hẹp", "CODING");
        everywhere(wide);
        sell("a", ownerA, "wide", 900_000, wide);
        sell("a", ownerA, "combo", 500_000, wide, narrow);

        // Combo rẻ hơn chỉ bán ở VN (theo khoá hẹp): nước khác thấy giá gói lẻ, khoá hẹp không hiện.
        assertThat(catalog("?country=VN&q=khoa rong").at("/items/0/priceVnd").asLong()).isEqualTo(500_000);
        JsonNode sg = catalog("?country=SG");
        assertThat(ids(sg)).containsExactly(wide);
        assertThat(sg.at("/items/0/priceVnd").asLong()).isEqualTo(900_000);
        JsonNode products = body(mvc.perform(get("/api/public/shop/products").header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()));
        assertThat(products.findValuesAsText("name")).contains("Gói combo", "Gói wide");

        // Hai khoá không còn nước chung: Combo không bán được nữa.
        jdbc.update("UPDATE courses SET sale_countries = '{SG}' WHERE id = ?", wide);
        store.evict();
        products = body(mvc.perform(get("/api/public/shop/products").header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()));
        assertThat(products.findValuesAsText("name")).doesNotContain("Gói combo");
        assertThat(ids(catalog("?country=VN"))).isEmpty();
        mvc.perform(get("/api/admin/shop/products").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name == 'Gói combo')].countries.length()").value(0));
    }

    @Test
    void nothingThatCannotBeBoughtIsShown() throws Exception {
        UUID course = course("a", ownerA, "Khoá", "SPORTS");
        assertThat(ids(catalog("?country=VN"))).as("chưa có gói").isEmpty();
        UUID product = sell("a", ownerA, "s", 500_000, course);
        assertThat(ids(catalog("?country=VN"))).as("chưa làm mới danh sách đã nhớ").isEmpty();
        assertShown(course);

        for (String[] hidden : new String[][]{
                {"UPDATE courses SET published_at = NULL", "UPDATE courses SET published_at = now()"},
                {"UPDATE courses SET archived_at = now()", "UPDATE courses SET archived_at = NULL"},
                {"UPDATE course_products SET active = false", "UPDATE course_products SET active = true"},
                {"UPDATE centers SET directory_listed = false WHERE kind = 'CENTER'", "UPDATE centers SET directory_listed = true WHERE kind = 'CENTER'"},
                {"UPDATE centers SET directory_blocked = true WHERE kind = 'CENTER'", "UPDATE centers SET directory_blocked = false WHERE kind = 'CENTER'"},
                {"UPDATE centers SET status = 'SUSPENDED' WHERE kind = 'CENTER'", "UPDATE centers SET status = 'ACTIVE' WHERE kind = 'CENTER'"}}) {
            jdbc.update(hidden[0]);
            store.evict();
            assertThat(ids(catalog("?country=VN"))).as(hidden[0]).isEmpty();
            jdbc.update(hidden[1]);
            assertShown(course);
        }
        jdbc.update("INSERT INTO course_landings (center_id, course_id, enabled, testimonials) VALUES (?, ?, false, '[]')", centerA, course);
        store.evict();
        assertThat(ids(catalog("?country=VN"))).as("tắt trang giới thiệu").isEmpty();
        jdbc.update("UPDATE course_landings SET enabled = true, intro = 'Vui học'");
        assertShown(course);
        assertThat(catalog("?country=VN").at("/items/0/description").asText()).isEqualTo("Vui học");
        assertThat(product).isNotNull();
    }

    @Test
    void anotherCountryCannotBuyOrTry() throws Exception {
        UUID course = course("a", ownerA, "Khoá", "CODING");
        UUID product = sell("a", ownerA, "s", 500_000, course);
        UUID trial = product("a", ownerA, "TRIAL", "t", 0, course);
        UUID request = UUID.randomUUID();

        order(product, request, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COUNTRY_REQUIRED"));
        order(product, request, "SG").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_IN_COUNTRY"));
        trial(trial, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COUNTRY_REQUIRED"));
        trial(trial, "SG").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_orders", Integer.class)).isZero();

        order(product, request, "vn").andExpect(status().isCreated());
        trial(trial, "VN").andExpect(status().isCreated());
        // Gửi lại đơn đã tạo (mạng lỗi) vẫn ra đơn đó, kể cả sau khi trung tâm đổi nước bán.
        jdbc.update("UPDATE courses SET sale_countries = '{JP}'");
        order(product, request, null).andExpect(status().isOk());
        // Khoá bán ở mọi nước: không cần chọn nước.
        everywhere(course);
        order(product, UUID.randomUUID(), null).andExpect(status().isCreated());
    }

    @Test
    void usdPricesShowOnlyWhereTheCenterCanTakeUsdAndPickTheCheapestInUsd() throws Exception {
        UUID course = course("a", ownerA, "Một", "CODING");
        everywhere(course);
        UUID onlyVnd = sell("a", ownerA, "vnd", 299_000, course);
        UUID first = sell("a", ownerA, "first", 350_000, course);
        UUID second = sell("a", ownerA, "second", 499_000, course);
        jdbc.update("UPDATE course_products SET price_usd_cents = 3600 WHERE id = ?", first);
        jdbc.update("UPDATE course_products SET price_usd_cents = 2000 WHERE id = ?", second);

        // Chưa có cổng thu USD: không nơi công khai nào đưa giá USD, khách nước ngoài thấy giá VND rẻ nhất như trang mua.
        store.evict();
        assertThat(catalog("?country=SG").at("/items/0/priceUsdCents").isNull()).isTrue();
        assertThat(catalog("?country=SG").at("/items/0/priceVnd").asLong()).isEqualTo(299_000);
        assertThat(usdOf(second)).isNull();

        mvc.perform(put("/api/admin/payment-accounts/gateways/paypal").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("clientId", "AStorePaypalClientIdForTests0001", "clientSecret", "store-paypal-client-secret-01"))))
                .andExpect(status().isOk());
        store.evict();
        assertThat(catalog("?country=SG").at("/items/0/priceUsdCents").asInt()).isEqualTo(2000);
        assertThat(catalog("?country=VN").at("/items/0/priceVnd").asLong()).isEqualTo(299_000);
        assertThat(catalog("").at("/items/0/priceVnd").asLong()).isEqualTo(299_000);
        assertThat(usdOf(second)).isEqualTo(2000);
        assertThat(usdOf(onlyVnd)).isNull();

        // Trung tâm bán lẻ của Moov không dùng cổng riêng: PayPal của Moov chưa cấu hình trong test nên không có giá USD.
        jdbc.update("UPDATE centers SET shop_credit_exempt = true WHERE id = ?", centerA);
        store.evict();
        assertThat(catalog("?country=SG").at("/items/0/priceUsdCents").isNull()).isTrue();
        assertThat(usdOf(second)).isNull();
    }

    private Integer usdOf(UUID product) throws Exception {
        for (JsonNode p : body(mvc.perform(get("/api/public/shop/products").header("X-Forwarded-Host", host("a"))).andExpect(status().isOk()))) {
            if (product.toString().equals(p.get("id").asText())) {
                return p.get("priceUsdCents").isNull() ? null : p.get("priceUsdCents").asInt();
            }
        }
        throw new AssertionError("không thấy gói " + product);
    }

    @Test
    void theBuyLinkOpensOnTheVerifiedDomainWhereTheGatewayReturns() throws Exception {
        sell("a", ownerA, "one", 500_000, course("a", ownerA, "Một", "CODING"));
        store.evict();
        assertThat(catalog("?country=VN").at("/items/0/centerOrigin").asText()).endsWith("://center-a.app.moovpark.com");
        jdbc.update("INSERT INTO center_domains (center_id, host, verify_token) VALUES (?, 'hoc.bee.vn', 't')", centerA);
        store.evict();
        assertThat(catalog("?country=VN").at("/items/0/centerOrigin").asText()).endsWith("://center-a.app.moovpark.com");
        jdbc.update("UPDATE center_domains SET status = 'VERIFIED', verified_at = now() WHERE center_id = ?", centerA);
        store.evict();
        assertThat(catalog("?country=VN").at("/items/0/centerOrigin").asText()).endsWith("://hoc.bee.vn");
    }

    @Test
    void theCatalogUsesTheSameNumberOfQueriesForMoreCourses() throws Exception {
        sell("a", ownerA, "one", 500_000, course("a", ownerA, "Một", "CODING"));
        store.evict();
        int one = QueryCounter.count(() -> catalog("?country=VN"));
        sell("a", ownerA, "two", 500_000, course("a", ownerA, "Hai", "MATH"));
        sell("b", ownerB, "three", 500_000, course("b", ownerB, "Ba", "SKILLS"));
        store.evict();
        int three = QueryCounter.count(() -> assertThat(ids(catalog("?country=VN"))).hasSize(2));
        assertThat(three).isEqualTo(one);
    }

    private void assertShown(UUID course) throws Exception {
        store.evict();
        assertThat(ids(catalog("?country=VN"))).containsExactly(course);
    }

    private Cookie owner(UUID centerId, String email) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, "OWNER", "ACTIVE");
        return staff.login(email);
    }

    private static String host(String center) {
        return "center-" + center + ".app.moovpark.com";
    }

    private ResultActions admin(String center, Cookie by, String path, Object body) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host(center)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    /** Khoá tạo qua api (để có nước mặc định của trung tâm) rồi đánh dấu đã xuất bản bằng SQL. */
    private UUID course(String center, Cookie by, String title, String subject) throws Exception {
        UUID id = UUID.fromString(body(admin(center, by, "/api/admin/courses", Map.of("title", title, "subject", subject))
                .andExpect(status().isCreated())).get("id").asText());
        jdbc.update("UPDATE courses SET published_at = now() WHERE id = ?", id);
        return id;
    }

    private void everywhere(UUID course) {
        jdbc.update("UPDATE courses SET sale_countries = NULL WHERE id = ?", course);
        store.evict();
    }

    private UUID sell(String center, Cookie by, String name, long price, UUID... courses) throws Exception {
        return product(center, by, courses.length == 1 ? "SINGLE" : "COMBO", name, price, courses);
    }

    private UUID product(String center, Cookie by, String kind, String name, long price, UUID... courses) throws Exception {
        Map<String, Object> product = new HashMap<>(Map.of("sku", name, "kind", kind, "name", "Gói " + name, "durationMonths", 6, "priceVnd", price,
                "active", true, "sortOrder", 0, "courseIds", List.of(courses)));
        return UUID.fromString(body(admin(center, by, "/api/admin/shop/products", product).andExpect(status().isCreated())).get("id").asText());
    }

    private ResultActions order(UUID product, UUID requestId, String country) throws Exception {
        Map<String, Object> request = buyer(product, requestId, country);
        request.put("provider", "BANK_QR");
        return publicPost("/api/public/shop/orders", request);
    }

    private ResultActions trial(UUID product, String country) throws Exception {
        return publicPost("/api/public/shop/trials", buyer(product, UUID.randomUUID(), country));
    }

    private static Map<String, Object> buyer(UUID product, UUID requestId, String country) {
        Map<String, Object> request = new HashMap<>(Map.of("productId", product, "email", "phuhuynh@example.com", "childName", "An",
                "locale", "vi", "acceptTerms", true, "requestId", requestId));
        if (country != null) {
            request.put("country", country);
        }
        return request;
    }

    private ResultActions publicPost(String path, Object body) throws Exception {
        return mvc.perform(post(path).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode catalog(String query) throws Exception {
        return body(mvc.perform(get("/api/public/shop/catalog" + query)).andExpect(status().isOk()));
    }

    private static List<UUID> ids(JsonNode page) {
        List<UUID> ids = new ArrayList<>();
        page.get("items").forEach(item -> ids.add(UUID.fromString(item.get("courseId").asText())));
        return ids;
    }

    private static long count(JsonNode page, String category) {
        for (JsonNode node : page.get("categories")) {
            if (category.equals(node.get("category").asText())) {
                return node.get("count").asLong();
            }
        }
        throw new AssertionError("Thiếu phân hệ " + category);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
