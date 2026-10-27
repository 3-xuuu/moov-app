package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CenterAdminIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;

    StaffFixtures.Admin admin;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        admin = new StaffFixtures(mvc, jdbc, encoder).newAdmin();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Danh sách ─────────────────────────────────────────────────────────────

    @Test
    void listShowsCentersNewestFirstWithBalancesAndLeavesOutTheMoovCenter() throws Exception {
        UUID old = newCenter("old-center", "Old Center", "ACTIVE", "2026-01-01");
        UUID fresh = newCenter("fresh-center", "Fresh Center", "SUSPENDED", "2026-03-01");
        jdbc.update("UPDATE centers SET credit_balance = 42 WHERE id = ?", fresh);

        mvc.perform(get("/api/moov-admin/centers").cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(fresh.toString()))
                .andExpect(jsonPath("$.items[0].slug").value("fresh-center"))
                .andExpect(jsonPath("$.items[0].status").value("SUSPENDED"))
                .andExpect(jsonPath("$.items[0].creditBalance").value(42))
                .andExpect(jsonPath("$.items[1].id").value(old.toString()))
                .andExpect(jsonPath("$.items[1].creditBalance").value(0));
    }

    @Test
    void searchMatchesNameOrSlugIgnoringCase() throws Exception {
        newCenter("anh-ngu-bee", "English Bee", "ACTIVE", "2026-01-01");
        newCenter("toan-sao", "Toán Sao Sáng", "ACTIVE", "2026-01-02");

        assertThat(slugs("q=BEE")).containsExactly("anh-ngu-bee");
        assertThat(slugs("q=english")).containsExactly("anh-ngu-bee");
        assertThat(slugs("q=toan-")).containsExactly("toan-sao");
        assertThat(slugs("q=sao sáng")).containsExactly("toan-sao");
        assertThat(slugs("q=khong-co")).isEmpty();
    }

    @Test
    void searchTreatsPercentAndUnderscoreAsPlainCharacters() throws Exception {
        newCenter("center-a", "Center 100% Fun", "ACTIVE", "2026-01-01");
        newCenter("center-b", "Center Plain", "ACTIVE", "2026-01-02");

        assertThat(slugsFor("q", "%")).containsExactly("center-a");
        assertThat(slugsFor("q", "_")).isEmpty();
        assertThat(slugsFor("q", "center_")).as("dấu _ không khớp mọi ký tự").isEmpty();
    }

    @Test
    void filterByStatus() throws Exception {
        newCenter("active-one", "A", "ACTIVE", "2026-01-01");
        newCenter("closed-one", "B", "CLOSED", "2026-01-02");
        newCenter("closed-two", "C", "CLOSED", "2026-01-03");

        assertThat(slugs("status=CLOSED")).containsExactly("closed-two", "closed-one");
        assertThat(slugs("status=ACTIVE")).containsExactly("active-one");
        assertThat(slugs("status=CLOSED&q=two")).containsExactly("closed-two");
    }

    @Test
    void pagingAndSizeCap() throws Exception {
        for (int i = 1; i <= 5; i++) {
            newCenter("center-" + i, "Center " + i, "ACTIVE", "2026-01-0" + i);
        }

        mvc.perform(get("/api/moov-admin/centers?size=2&page=1").cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.items[0].slug").value("center-3"))
                .andExpect(jsonPath("$.items[1].slug").value("center-2"));
        mvc.perform(get("/api/moov-admin/centers?size=100000").cookie(admin.cookie())).andExpect(jsonPath("$.size").value(100));
        mvc.perform(get("/api/moov-admin/centers?size=0&page=-4").cookie(admin.cookie()))
                .andExpect(jsonPath("$.size").value(1)).andExpect(jsonPath("$.page").value(0));
    }

    // ── Một trung tâm ─────────────────────────────────────────────────────────

    @Test
    void oneCenterComesWithItsBalanceButNeverTheMoovCenter() throws Exception {
        UUID id = newCenter("bee-center", "Bee", "SUSPENDED", "2026-01-01");
        jdbc.update("UPDATE centers SET credit_balance = 7 WHERE id = ?", id);
        UUID moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);

        mvc.perform(get("/api/moov-admin/centers/" + id).cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("bee-center"))
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.creditBalance").value(7));
        mvc.perform(get("/api/moov-admin/centers/" + moov).cookie(admin.cookie()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        mvc.perform(get("/api/moov-admin/centers/" + UUID.randomUUID()).cookie(admin.cookie())).andExpect(status().isNotFound());
    }

    // ── Đổi trạng thái ────────────────────────────────────────────────────────

    @Test
    void changingStatusUpdatesTheCenterAndWritesAnAuditEntry() throws Exception {
        UUID id = newCenter("bee-center", "Bee", "ACTIVE", "2026-01-01");

        changeStatus(id, "SUSPENDED", "Chậm thanh toán 2 tháng")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUSPENDED"));

        assertThat(jdbc.queryForObject("SELECT status FROM centers WHERE id = ?", String.class, id)).isEqualTo("SUSPENDED");
        assertThat(jdbc.queryForMap("SELECT actor_id, action, target_id, payload->>'from' AS f, payload->>'to' AS t, payload->>'reason' AS r FROM audit_log"))
                .containsEntry("actor_id", admin.id()).containsEntry("action", "center.status_change").containsEntry("target_id", id.toString())
                .containsEntry("f", "ACTIVE").containsEntry("t", "SUSPENDED").containsEntry("r", "Chậm thanh toán 2 tháng");
    }

    @Test
    void settingTheCurrentStatusAgainChangesNothingAndLogsNothing() throws Exception {
        UUID id = newCenter("bee-center", "Bee", "ACTIVE", "2026-01-01");

        changeStatus(id, "ACTIVE", "không đổi").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));

        assertThat(count("audit_log")).isZero();
    }

    @Test
    void invalidRequestsAreRefused() throws Exception {
        UUID id = newCenter("bee-center", "Bee", "ACTIVE", "2026-01-01");

        changeStatus(id, "DELETED", "trạng thái lạ").andExpect(status().isBadRequest());
        changeStatus(id, "active", "viết thường").andExpect(status().isBadRequest());
        changeStatus(id, "CLOSED", "").andExpect(status().isBadRequest());
        changeStatus(id, "CLOSED", "ab").andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT status FROM centers WHERE id = ?", String.class, id)).isEqualTo("ACTIVE");
        assertThat(count("audit_log")).isZero();
    }

    @Test
    void unknownCentersAndTheMoovCenterCannotBeChanged() throws Exception {
        UUID moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);

        changeStatus(UUID.randomUUID(), "CLOSED", "không có").andExpect(status().isNotFound());
        changeStatus(moov, "CLOSED", "đóng MOOV").andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT status FROM centers WHERE id = ?", String.class, moov)).isEqualTo("ACTIVE");
    }

    @Test
    void concurrentChangesLeaveAConsistentAuditTrail() throws Exception {
        UUID id = newCenter("bee-center", "Bee", "ACTIVE", "2026-01-01");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<?> a = pool.submit(() -> {
            start.await();
            return changeStatus(id, "SUSPENDED", "luồng A").andReturn();
        });
        Future<?> b = pool.submit(() -> {
            start.await();
            return changeStatus(id, "CLOSED", "luồng B").andReturn();
        });
        start.countDown();
        a.get();
        b.get();
        pool.shutdown();

        List<Map<String, Object>> trail = jdbc.queryForList("SELECT payload->>'from' AS f, payload->>'to' AS t FROM audit_log ORDER BY id");
        assertThat(trail).hasSize(2);
        assertThat(trail.get(0)).containsEntry("f", "ACTIVE");
        assertThat(trail.get(1).get("f")).as("lần sau bắt đầu từ trạng thái mà lần trước vừa đặt").isEqualTo(trail.get(0).get("t"));
        assertThat(jdbc.queryForObject("SELECT status FROM centers WHERE id = ?", String.class, id)).isEqualTo(trail.get(1).get("t"));
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ResultActions changeStatus(UUID id, String status, String reason) throws Exception {
        return mvc.perform(patch("/api/moov-admin/centers/" + id + "/status").cookie(admin.cookie()).header("Origin", StaffFixtures.ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"%s\",\"reason\":\"%s\"}".formatted(status, reason)));
    }

    private List<String> slugs(String query) throws Exception {
        String body = mvc.perform(get("/api/moov-admin/centers?" + query).cookie(admin.cookie()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).get("items").findValuesAsText("slug");
    }

    /** Như {@link #slugs} nhưng truyền giá trị thô: MockMvc mã hoá lại URL, nên '%' trong query string bị mã hoá hai lần. */
    private List<String> slugsFor(String name, String value) throws Exception {
        String body = mvc.perform(get("/api/moov-admin/centers").param(name, value).cookie(admin.cookie()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).get("items").findValuesAsText("slug");
    }

    private UUID newCenter(String slug, String name, String status, String createdDate) {
        return jdbc.queryForObject("INSERT INTO centers (slug, name, status, created_at) VALUES (?, ?, ?, CAST(? AS date)) RETURNING id",
                UUID.class, slug, name, status, createdDate);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
