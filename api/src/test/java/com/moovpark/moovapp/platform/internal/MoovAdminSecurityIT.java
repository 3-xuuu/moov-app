package com.moovpark.moovapp.platform.internal;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ai được vào {@code /api/moov-admin/**}: quy tắc nằm một chỗ ở SecurityConfig, kiểm tra trên mọi endpoint của khu này. */
@SpringBootTest
@AutoConfigureMockMvc
class MoovAdminSecurityIT {

    private static final UUID SOME_ID = UUID.randomUUID();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    StaffFixtures fixtures;

    /** Mọi endpoint của khu Moov admin, kể cả ghi: thêm endpoint mới thì thêm vào đây. */
    private final List<Function<Cookie, MockHttpServletRequestBuilder>> endpoints = List.of(
            c -> withCookie(get("/api/moov-admin/centers"), c),
            c -> withCookie(get("/api/moov-admin/centers/" + SOME_ID), c),
            c -> withCookie(patch("/api/moov-admin/centers/" + SOME_ID + "/status").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"CLOSED\",\"reason\":\"test\"}"), c),
            c -> withCookie(patch("/api/moov-admin/centers/" + SOME_ID + "/min-topup-exempt").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"exempt\":true,\"reason\":\"test\"}"), c),
            c -> withCookie(patch("/api/moov-admin/centers/" + SOME_ID + "/shop-credit-exempt").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"exempt\":true,\"reason\":\"test\"}"), c),
            c -> withCookie(get("/api/moov-admin/centers/" + SOME_ID + "/credit-ledger"), c),
            c -> withCookie(post("/api/moov-admin/centers/" + SOME_ID + "/credit-adjustments").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"delta\":5,\"note\":\"test\",\"requestId\":\"" + UUID.randomUUID() + "\"}"), c),
            c -> withCookie(get("/api/moov-admin/notifications"), c),
            c -> withCookie(get("/api/moov-admin/notifications/unread-count"), c),
            c -> withCookie(post("/api/moov-admin/notifications/read"), c),
            c -> withCookie(get("/api/moov-admin/announcements"), c),
            c -> withCookie(post("/api/moov-admin/announcements").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"requestId\":\"" + UUID.randomUUID() + "\",\"audience\":\"ALL_CENTERS\",\"ownersOnly\":false,"
                            + "\"title\":\"test\",\"body\":\"test\",\"titleEn\":\"test\",\"bodyEn\":\"test\"}"), c),
            c -> withCookie(post("/api/moov-admin/announcements/audience-count").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"audience\":\"ALL_CENTERS\",\"ownersOnly\":false}"), c),
            c -> withCookie(post("/api/moov-admin/announcements/" + SOME_ID + "/withdraw"), c),
            c -> withCookie(get("/api/moov-admin/settings"), c),
            c -> withCookie(put("/api/moov-admin/settings/device.max_active").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"value\":3}"), c),
            c -> withCookie(get("/api/moov-admin/rewards"), c),
            c -> withCookie(put("/api/moov-admin/rewards/quests/lessons-2").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"target\":2,\"rewardEnergy\":20,\"enabled\":true}"), c),
            c -> withCookie(put("/api/moov-admin/rewards/items/outfit-dj").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"price\":250,\"requiredLevel\":2,\"enabled\":true}"), c),
            c -> withCookie(get("/api/moov-admin/audit-log"), c),
            c -> withCookie(get("/api/moov-admin/overview"), c),
            c -> withCookie(get("/api/moov-admin/topups"), c),
            c -> withCookie(get("/api/moov-admin/promo-codes"), c),
            c -> withCookie(post("/api/moov-admin/promo-codes").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"scope\":\"STUDENT_AI\",\"code\":\"SEC-TEST\",\"discountType\":\"PERCENT\",\"percent\":10}"), c),
            c -> withCookie(patch("/api/moov-admin/promo-codes/" + SOME_ID).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"active\":false}"), c),
            c -> withCookie(delete("/api/moov-admin/promo-codes/" + SOME_ID), c),
            c -> withCookie(get("/api/moov-admin/promo-codes/" + SOME_ID + "/redemptions"), c),
            c -> withCookie(get("/api/moov-admin/invoices"), c),
            c -> withCookie(get("/api/moov-admin/invoices/" + SOME_ID), c),
            c -> withCookie(post("/api/moov-admin/invoices/" + SOME_ID + "/issue").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"invoiceNo\":\"SEC-1\"}"), c),
            c -> withCookie(post("/api/moov-admin/invoices/" + SOME_ID + "/reject").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"test\"}"), c),
            c -> withCookie(get("/api/moov-admin/templates"), c),
            c -> withCookie(get("/api/moov-admin/templates/" + SOME_ID), c),
            c -> withCookie(get("/api/moov-admin/templates/source-courses"), c),
            c -> withCookie(get("/api/moov-admin/templates/from-course/" + SOME_ID), c),
            c -> withCookie(post("/api/moov-admin/templates/" + SOME_ID + "/publish"), c),
            c -> withCookie(delete("/api/moov-admin/templates/" + SOME_ID), c),
            c -> withCookie(get("/api/moov-admin/centers/" + SOME_ID + "/wallet"), c),
            c -> withCookie(get("/api/moov-admin/content/courses").param("center", SOME_ID.toString()), c),
            c -> withCookie(get("/api/moov-admin/content/media").param("center", SOME_ID.toString()), c),
            c -> withCookie(post("/api/moov-admin/content/courses/" + SOME_ID + "/remove").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"test\"}"), c),
            c -> withCookie(post("/api/moov-admin/content/media/" + SOME_ID + "/remove").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"test\"}"), c));

    @BeforeEach
    void setUp() {
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        TestDb.resetStaffAndCenters(jdbc);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void withoutLoginEveryEndpointIs401() throws Exception {
        for (var endpoint : endpoints) {
            mvc.perform(endpoint.apply(null)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
    }

    @Test
    void anOrdinaryStaffMemberIs403OnEveryEndpoint() throws Exception {
        fixtures.createStaff("owner@sec.test", "NONE");
        Cookie owner = fixtures.login("owner@sec.test");

        for (var endpoint : endpoints) {
            mvc.perform(endpoint.apply(owner)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
    }

    @Test
    void aMoovAdminGetsThrough() throws Exception {
        fixtures.createStaff("boss@sec.test", "MOOV_ADMIN");
        Cookie admin = fixtures.login("boss@sec.test");

        mvc.perform(get("/api/moov-admin/centers").cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/moov-admin/settings").cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/moov-admin/audit-log").cookie(admin)).andExpect(status().isOk());
    }

    @Test
    void takingAdminRightsAwayWorksImmediatelyWithoutWaitingForTheTokenToExpire() throws Exception {
        fixtures.createStaff("boss@sec.test", "MOOV_ADMIN");
        Cookie admin = fixtures.login("boss@sec.test");
        mvc.perform(get("/api/moov-admin/settings").cookie(admin)).andExpect(status().isOk());

        jdbc.update("UPDATE staff_users SET platform_role = 'NONE' WHERE email = 'boss@sec.test'");

        mvc.perform(get("/api/moov-admin/settings").cookie(admin)).andExpect(status().isForbidden());
    }

    @Test
    void aDisabledAccountLosesEverythingImmediately() throws Exception {
        fixtures.createStaff("boss@sec.test", "MOOV_ADMIN");
        Cookie admin = fixtures.login("boss@sec.test");

        jdbc.update("UPDATE staff_users SET disabled_at = now() WHERE email = 'boss@sec.test'");

        mvc.perform(get("/api/moov-admin/settings").cookie(admin)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(admin)).andExpect(status().isUnauthorized());
    }

    @Test
    void aTokenForADeletedAccountIsRefused() throws Exception {
        fixtures.createStaff("ghost@sec.test", "MOOV_ADMIN");
        Cookie ghost = fixtures.login("ghost@sec.test");
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM center_members");
        jdbc.update("DELETE FROM staff_users WHERE email = 'ghost@sec.test'");

        mvc.perform(get("/api/moov-admin/settings").cookie(ghost)).andExpect(status().isUnauthorized());
    }

    private static MockHttpServletRequestBuilder withCookie(MockHttpServletRequestBuilder request, Cookie cookie) {
        request.header("Origin", StaffFixtures.ORIGIN);
        return cookie == null ? request : request.cookie(cookie);
    }
}
