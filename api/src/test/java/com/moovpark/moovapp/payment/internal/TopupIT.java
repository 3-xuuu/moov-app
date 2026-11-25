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
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tạo đơn nạp credit (B8): chỉ OWNER, giá và gói đọc từ setting, link VNPAY ký đúng, gửi lặp không tạo đơn thứ hai, hạn mức,
 * trung tâm A không đụng được đơn của B.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TopupIT {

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
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        centerB = staff.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
    }

    @AfterEach
    void cleanUp() {
        clean();
    }

    private void clean() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'topup.vnd_per_credit'");
        jdbc.update("UPDATE platform_settings SET value = '[50, 100, 200, 500, 1000]' WHERE key = 'topup.packages'");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'topup.orders_per_hour'");
    }

    @Test
    void creatingAnOrderSnapshotsThePriceAndReturnsASignedVnPayLink() throws Exception {
        UUID requestId = UUID.randomUUID();

        JsonNode created = body(create("a", ownerA, 100, requestId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(true)).andExpect(jsonPath("$.order.status").value("PENDING"))
                .andExpect(jsonPath("$.order.credits").value(100)).andExpect(jsonPath("$.order.amountVnd").value(100_000)));
        UUID orderId = UUID.fromString(created.at("/order/id").asText());

        assertThat(jdbc.queryForMap("SELECT center_id, credits, amount_vnd, provider, currency, amount_minor, provider_ref, status, request_id, paid_at FROM topup_orders WHERE id = ?", orderId))
                .containsEntry("center_id", centerA).containsEntry("credits", 100).containsEntry("amount_vnd", 100_000L)
                .containsEntry("provider", "VNPAY").containsEntry("currency", "VND").containsEntry("amount_minor", 10_000_000L)
                .containsEntry("provider_ref", VnPayTestSupport.ref(orderId))
                .containsEntry("status", "PENDING").containsEntry("request_id", requestId).containsEntry("paid_at", null);
        Map<String, String> query = query(created.get("paymentUrl").asText());
        assertThat(query).containsEntry("vnp_Amount", "10000000").containsEntry("vnp_TxnRef", VnPayTestSupport.ref(orderId))
                .containsEntry("vnp_TmnCode", VnPayTestSupport.TMN)
                // Khách được chuyển về trang Moov (một tên miền cố định cho cấu hình merchant), không về subdomain trung tâm.
                .containsEntry("vnp_ReturnUrl", "https://app.moovpark.com/payments/topup/" + orderId);
        assertThat(VnPayLibrary.validate(query, VnPayTestSupport.SECRET)).isTrue();
        // Tạo đơn chưa đổi số dư và chưa có dòng sổ.
        assertThat(jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, centerA)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credit_ledger", Long.class)).isZero();
        assertThat(jdbc.queryForMap("SELECT actor_type, center_id, payload->>'amountVnd' AS amount FROM audit_log WHERE action = 'credit.topup_create'"))
                .containsEntry("actor_type", "STAFF").containsEntry("center_id", centerA).containsEntry("amount", "100000");
    }

    @Test
    void thePriceAndPackagesComeFromSettings() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2500' WHERE key = 'topup.vnd_per_credit'");
        jdbc.update("UPDATE platform_settings SET value = '[10, 20]' WHERE key = 'topup.packages'");

        create("a", ownerA, 10, UUID.randomUUID()).andExpect(status().isCreated()).andExpect(jsonPath("$.order.amountVnd").value(25_000));
        create("a", ownerA, 100, UUID.randomUUID())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PACKAGE"));
        getAs("a", ownerA, "/api/admin/topups/options").andExpect(status().isOk()).andExpect(jsonPath("$.packages[0]").value(10))
                .andExpect(jsonPath("$.packages.length()").value(2)).andExpect(jsonPath("$.vndPerCredit").value(2500))
                .andExpect(jsonPath("$.available").value(true));

        // Quá thấp so với mức tối thiểu của VNPAY.
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'topup.vnd_per_credit'");
        create("a", ownerA, 10, UUID.randomUUID()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
        assertThat(count("topup_orders")).isEqualTo(1);
    }

    @Test
    void theSameRequestIdGivesTheSameOrderAndNoSecondOne() throws Exception {
        UUID requestId = UUID.randomUUID();
        JsonNode first = body(create("a", ownerA, 100, requestId).andExpect(status().isCreated()));

        JsonNode again = body(create("a", ownerA, 100, requestId).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false)));

        assertThat(again.at("/order/id").asText()).isEqualTo(first.at("/order/id").asText());
        assertThat(again.get("paymentUrl").asText()).isNotBlank();
        assertThat(count("topup_orders")).isEqualTo(1);
        // Cùng requestId mà mức nạp khác là lỗi của người gọi.
        create("a", ownerA, 200, requestId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        // Đơn đã hết hạn hay đã trả: gửi lặp không đưa link thanh toán nữa.
        jdbc.update("UPDATE topup_orders SET expires_at = now() - interval '1 minute'");
        create("a", ownerA, 100, requestId).andExpect(status().isOk()).andExpect(jsonPath("$.paymentUrl").isEmpty());
    }

    @Test
    void parallelRequestsWithTheSameRequestIdCreateOneOrder() throws Exception {
        UUID requestId = UUID.randomUUID();

        java.util.List<Integer> statuses = inParallel(6, () -> create("a", ownerA, 100, requestId).andReturn().getResponse().getStatus());

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 200).hasSize(5);
        assertThat(count("topup_orders")).isEqualTo(1);
    }

    @Test
    void onlyOwnersCanTopUp() throws Exception {
        create("a", teacherA, 100, UUID.randomUUID()).andExpect(status().isForbidden());
        getAs("a", teacherA, "/api/admin/topups").andExpect(status().isForbidden());
        getAs("a", teacherA, "/api/admin/topups/options").andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/topups").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"credits\":100,\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(count("topup_orders")).isZero();
    }

    @Test
    void centerBCannotSeeOrCreateOnBehalfOfCenterA() throws Exception {
        UUID orderA = UUID.fromString(body(create("a", ownerA, 100, UUID.randomUUID()).andExpect(status().isCreated())).at("/order/id").asText());
        create("b", ownerB, 50, UUID.randomUUID()).andExpect(status().isCreated());

        // Đơn của A xem qua host của B: 404 như không tồn tại.
        getAs("b", ownerB, "/api/admin/topups/" + orderA).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TOPUP_NOT_FOUND"));
        getAs("a", ownerA, "/api/admin/topups/" + orderA).andExpect(status().isOk()).andExpect(jsonPath("$.credits").value(100));
        // Danh sách chỉ có đơn của chính trung tâm.
        getAs("a", ownerA, "/api/admin/topups").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(orderA.toString()));
        getAs("b", ownerB, "/api/admin/topups").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].credits").value(50));
        // Chủ A đăng nhập ở host của B: không phải thành viên.
        create("b", ownerA, 100, UUID.randomUUID()).andExpect(status().isForbidden());
        // Trung tâm lấy từ host, không từ body: gửi centerId trong body không đổi được gì.
        mvc.perform(post("/api/admin/topups").header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credits\":100,\"requestId\":\"" + UUID.randomUUID() + "\",\"centerId\":\"" + centerA + "\"}"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM topup_orders WHERE center_id = ?", Long.class, centerA)).isEqualTo(1);
    }

    @Test
    void ordersPerHourAreLimitedPerCenter() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'topup.orders_per_hour'");

        create("a", ownerA, 100, UUID.randomUUID()).andExpect(status().isCreated());
        create("a", ownerA, 100, UUID.randomUUID()).andExpect(status().isCreated());
        create("a", ownerA, 100, UUID.randomUUID()).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        create("b", ownerB, 100, UUID.randomUUID()).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM topup_orders WHERE center_id = ?", Long.class, centerA)).isEqualTo(2);
    }

    @Test
    void aCenterThatIsNotActiveCannotCreateAnOrder() throws Exception {
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);

        create("a", ownerA, 100, UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"))
                // Thông báo chung cho mọi thao tác cần trung tâm ACTIVE, không nhắc "mã".
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("mã"))));
        assertThat(count("topup_orders")).isZero();
    }

    @Test
    void badRequestsAreRejected() throws Exception {
        create("a", ownerA, 0, UUID.randomUUID()).andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/topups").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content("{\"credits\":100}")).andExpect(status().isBadRequest());
        assertThat(count("topup_orders")).isZero();
    }

    // ── Hỗ trợ ───────────────────────────────────────────────────────────────

    private ResultActions create(String suffix, Cookie by, int credits, UUID requestId) throws Exception {
        return mvc.perform(post("/api/admin/topups").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("credits", credits, "requestId", requestId))));
    }

    private ResultActions getAs(String suffix, Cookie by, String path) throws Exception {
        return mvc.perform(get(path).header("X-Forwarded-Host", host(suffix)).cookie(by));
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = staff.createStaff(email, "NONE");
        staff.addMember(centerId, id, role, "ACTIVE");
        return staff.login(email);
    }

    private interface Task<T> {
        T call() throws Exception;
    }

    private <T> java.util.List<T> inParallel(int threads, Task<T> task) throws Exception {
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        try {
            java.util.List<java.util.concurrent.Future<T>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            java.util.List<T> results = new java.util.ArrayList<>();
            for (java.util.concurrent.Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdown();
        }
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static Map<String, String> query(String url) {
        Map<String, String> result = new HashMap<>();
        UriComponentsBuilder.fromUriString(url).build().getQueryParams().forEach((k, v) ->
                result.put(k, URLDecoder.decode(v.getFirst(), StandardCharsets.UTF_8)));
        return result;
    }
}
