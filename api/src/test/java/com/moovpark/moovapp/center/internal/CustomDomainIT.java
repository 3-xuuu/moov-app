package com.moovpark.moovapp.center.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.AppUrls;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tên miền riêng của trung tâm (C5): xác minh bằng DNS (giả), phân giải tenant theo host riêng, Origin, cookie không có Domain, câu hỏi {@code ask} của Caddy, kiểm lại định kỳ, và cách ly giữa các
 * trung tâm. DNS thật bị thay bằng {@link DnsLookup} giả: test không bao giờ gọi mạng.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CustomDomainIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String HOST_A = "center-a.app.moovpark.com";
    private static final String HOST_B = "center-b.app.moovpark.com";
    private static final String VM_IP = "203.0.113.10";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    CustomDomainService domains;
    @Autowired
    CustomHostIndex index;
    @Autowired
    AppUrls urls;
    @Autowired
    DomainRecheckJob job;
    @Autowired
    com.moovpark.moovapp.center.CenterLookup lookup;
    @MockitoBean
    DnsLookup dns;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures fixtures;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    Cookie teacherA;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'domain.checks_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'domain.changes_per_day'");
        index.evict();
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        when(dns.txt(anyString())).thenReturn(List.of());
        when(dns.addresses(anyString())).thenReturn(List.of());
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        index.evict();
    }

    // ── Thêm và xác minh ──────────────────────────────────────────────────────

    @Test
    void anOwnerAddsADomainAndGetsTheDnsInstructionsWhileItIsPending() throws Exception {
        JsonNode domain = body(set(ownerA, HOST_A, "Hocvien.Bee.VN.").andExpect(status().isOk()).andExpect(jsonPath("$.host").value("hocvien.bee.vn")).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.txtName").value("_moov-verify.hocvien.bee.vn")).andExpect(jsonPath("$.cnameTarget").value("domains.app.moovpark.com"))
                .andExpect(jsonPath("$.apex").value(false)));
        assertThat(domain.get("txtValue").asText()).hasSizeGreaterThanOrEqualTo(30);
        assertThat(domain.get("ips").get(0).asText()).isEqualTo(VM_IP);
        // Tên miền gốc (hai nhãn): CNAME không đặt được ở gốc nên màn hình chỉ cho bản ghi A.
        set(ownerA, HOST_A, "bee.vn").andExpect(jsonPath("$.apex").value(true));
        // Đặt lại đúng tên miền hiện có thì giữ nguyên token (không buộc chủ trung tâm đặt lại bản ghi TXT).
        String token = body(adminGet("/api/admin/domain", ownerA, HOST_A).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true))).get("domain").get("txtValue").asText();
        assertThat(body(set(ownerA, HOST_A, "BEE.vn")).get("txtValue").asText()).isEqualTo(token);
    }

    @Test
    void onlyTheOwnerManagesTheDomainAndEachCenterHasItsOwn() throws Exception {
        set(teacherA, HOST_A, "hocvien.bee.vn").andExpect(status().isForbidden());
        adminGet("/api/admin/domain", teacherA, HOST_A).andExpect(status().isForbidden());
        check(teacherA, HOST_A).andExpect(status().isForbidden());
        remove(teacherA, HOST_A).andExpect(status().isForbidden());

        set(ownerA, HOST_A, "hocvien.bee.vn").andExpect(status().isOk());
        // Chủ trung tâm B không thấy và không đổi được tên miền của A (trung tâm lấy từ host, không từ tham số).
        adminGet("/api/admin/domain", ownerB, HOST_B).andExpect(jsonPath("$.domain").doesNotExist());
        adminGet("/api/admin/domain", ownerB, HOST_A).andExpect(status().isForbidden());
        set(ownerB, HOST_A, "khac.example.com").andExpect(status().isForbidden());
    }

    @Test
    void hostsThatCouldImpersonateMoovOrAreNotPlainDomainNamesAreRefused() throws Exception {
        for (String bad : new String[]{"", "   ", "https://hocvien.bee.vn", "hocvien.bee.vn/path", "hocvien.bee.vn:8443", "user@bee.vn", "bee", "1.2.3.4", "a b.vn", "under_score.vn",
                "*.bee.vn", "-bad.bee.vn", "bee..vn", "app.moovpark.com", "center-b.app.moovpark.com", "moovpark.com", "www.moovpark.com", "domains.app.moovpark.com", "x".repeat(64) + ".vn"}) {
            set(ownerA, HOST_A, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.either(org.hamcrest.Matchers.is("DOMAIN_INVALID"))
                    .or(org.hamcrest.Matchers.is("VALIDATION_FAILED"))));
        }
        assertThat(count("center_domains")).isZero();
        // Tên có dấu đổi sang punycode.
        set(ownerA, HOST_A, "hocviên.bee.vn").andExpect(status().isOk()).andExpect(jsonPath("$.host").value("xn--hocvin-mva.bee.vn"));
    }

    @Test
    void checkVerifiesOnlyWhenTheTxtTokenAndTheVmIpAreBothThere() throws Exception {
        String token = body(set(ownerA, HOST_A, "hocvien.bee.vn")).get("txtValue").asText();

        check(ownerA, HOST_A).andExpect(status().isOk()).andExpect(jsonPath("$.txtOk").value(false)).andExpect(jsonPath("$.pointsOk").value(false)).andExpect(jsonPath("$.domain.status").value("PENDING"));
        // Chỉ TXT: chưa đủ. Chỉ IP: chưa đủ. TXT sai token: chưa đủ.
        when(dns.txt("_moov-verify.hocvien.bee.vn")).thenReturn(List.of(token));
        check(ownerA, HOST_A).andExpect(jsonPath("$.txtOk").value(true)).andExpect(jsonPath("$.pointsOk").value(false)).andExpect(jsonPath("$.domain.status").value("PENDING"));
        when(dns.txt("_moov-verify.hocvien.bee.vn")).thenReturn(List.of("token-cua-nguoi-khac"));
        when(dns.addresses("hocvien.bee.vn")).thenReturn(List.of("198.51.100.7"));
        check(ownerA, HOST_A).andExpect(jsonPath("$.txtOk").value(false)).andExpect(jsonPath("$.pointsOk").value(false));
        when(dns.txt("_moov-verify.hocvien.bee.vn")).thenReturn(List.of("v=spf1 -all", token));
        when(dns.addresses("hocvien.bee.vn")).thenReturn(List.of("198.51.100.7", VM_IP));
        check(ownerA, HOST_A).andExpect(jsonPath("$.txtOk").value(true)).andExpect(jsonPath("$.pointsOk").value(true)).andExpect(jsonPath("$.domain.status").value("VERIFIED"))
                .andExpect(jsonPath("$.domain.verifiedAt").exists());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'center.domain_verified'", Integer.class)).isEqualTo(1);
    }

    @Test
    void checkWithoutADomainIsNotFoundAndIsRateLimited() throws Exception {
        check(ownerA, HOST_A).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DOMAIN_NOT_FOUND"));
        set(ownerA, HOST_A, "hocvien.bee.vn").andExpect(status().isOk());
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'domain.checks_per_hour'");
        check(ownerA, HOST_A).andExpect(status().isOk());
        check(ownerA, HOST_A).andExpect(status().isOk());
        check(ownerA, HOST_A).andExpect(status().isTooManyRequests());
    }

    // ── Phân giải tenant ──────────────────────────────────────────────────────

    @Test
    void aVerifiedDomainServesTheCenterAndAPendingOrUnknownOneDoesNot() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");

        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "hocvien.bee.vn")).andExpect(status().isOk()).andExpect(jsonPath("$.slug").value("center-a"));
        // Tên miền chưa xác minh hay lạ không phải tenant nào: 404, không lộ trung tâm nào đứng sau.
        set(ownerB, HOST_B, "chua-xac-minh.example.com").andExpect(status().isOk());
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "chua-xac-minh.example.com")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "khong-co.example.com")).andExpect(status().isNotFound());
        // Subdomain vẫn chạy song song.
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A)).andExpect(status().isOk()).andExpect(jsonPath("$.slug").value("center-a"));
    }

    @Test
    void aSuspendedCenterOrARemovedDomainStopsBeingServed() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        index.evict();
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "hocvien.bee.vn")).andExpect(status().isNotFound());
        assertThat(ask("hocvien.bee.vn")).isEqualTo(404);

        jdbc.update("UPDATE centers SET status = 'ACTIVE' WHERE id = ?", centerA);
        index.evict();
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "hocvien.bee.vn")).andExpect(status().isOk());
        remove(ownerA, HOST_A).andExpect(status().isNoContent());
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "hocvien.bee.vn")).andExpect(status().isNotFound());
        assertThat(count("center_domains")).isZero();
    }

    @Test
    void aDomainNeverResolvesUnderMoovsOwnDomain() throws Exception {
        // Dù có ai ghi thẳng vào bảng (bỏ qua service), host dưới tên miền của Moov chỉ phân giải theo subdomain.
        jdbc.update("INSERT INTO center_domains (center_id, host, verify_token, status, verified_at) VALUES (?, 'center-b.app.moovpark.com', 't', 'VERIFIED', now())", centerA);
        index.evict();
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "center-b.app.moovpark.com")).andExpect(status().isOk()).andExpect(jsonPath("$.slug").value("center-b"));
    }

    // ── Chiếm tên miền ────────────────────────────────────────────────────────

    @Test
    void anUnverifiedClaimDoesNotBlockTheRealOwnerButAVerifiedOneDoes() throws Exception {
        set(ownerA, HOST_A, "hocvien.bee.vn").andExpect(status().isOk());
        // A thêm trước nhưng chưa xác minh: B (chủ thật) vẫn lấy được.
        set(ownerB, HOST_B, "hocvien.bee.vn").andExpect(status().isOk());
        adminGet("/api/admin/domain", ownerA, HOST_A).andExpect(jsonPath("$.domain").doesNotExist());

        verifyNow(ownerB, HOST_B, "hocvien.bee.vn");
        // Đã xác minh cho B thì A không lấy được nữa.
        set(ownerA, HOST_A, "hocvien.bee.vn").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DOMAIN_TAKEN"));
    }

    @Test
    void changingOrRemovingTheDomainIsRateLimitedPerDay() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'domain.changes_per_day'");
        set(ownerA, HOST_A, "a1.example.com").andExpect(status().isOk());
        set(ownerA, HOST_A, "a2.example.com").andExpect(status().isOk());
        set(ownerA, HOST_A, "a3.example.com").andExpect(status().isTooManyRequests());
        remove(ownerA, HOST_A).andExpect(status().isTooManyRequests());
    }

    // ── Bảo mật theo host ─────────────────────────────────────────────────────

    @Test
    void originOfAVerifiedDomainIsAcceptedForItselfAndNeverForOtherHosts() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");
        // Trên chính host riêng đã xác minh: Origin trùng host thì qua (app học sinh chạy ở đó, gọi api cùng origin).
        mvc.perform(post("/api/student/auth/logout").header("X-Forwarded-Host", "hocvien.bee.vn").header("Origin", "https://hocvien.bee.vn")).andExpect(status().isNoContent());
        // Origin của host riêng không dùng được trên host khác (script ở tên miền khách không gọi sang trung tâm B hay trang Moov).
        mvc.perform(post("/api/student/auth/logout").header("X-Forwarded-Host", HOST_B).header("Origin", "https://hocvien.bee.vn")).andExpect(status().isForbidden());
        mvc.perform(post("/api/student/auth/logout").header("X-Forwarded-Host", "app.moovpark.com").header("Origin", "https://hocvien.bee.vn")).andExpect(status().isForbidden());
        // Host chưa xác minh tự đặt Origin cho khớp cũng không qua.
        set(ownerB, HOST_B, "chua-xac-minh.example.com").andExpect(status().isOk());
        mvc.perform(post("/api/student/auth/logout").header("X-Forwarded-Host", "chua-xac-minh.example.com").header("Origin", "https://chua-xac-minh.example.com")).andExpect(status().isForbidden());
        mvc.perform(post("/api/student/auth/logout").header("X-Forwarded-Host", "khong-co.example.com").header("Origin", "https://khong-co.example.com")).andExpect(status().isForbidden());
    }

    @Test
    void moovAdminIsNeverServedOnACustomDomain() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");
        StaffFixtures.Admin admin = fixtures.newAdmin();
        // Đúng tài khoản Moov admin, đúng cookie, nhưng trên host riêng của trung tâm: 404 (cookie không tới được host khác, và dù tới cũng bị chặn theo host).
        mvc.perform(get("/api/moov-admin/centers").header("X-Forwarded-Host", "hocvien.bee.vn").cookie(admin.cookie())).andExpect(status().isNotFound());
        mvc.perform(get("/api/moov-admin/centers").header("X-Forwarded-Host", "app.moovpark.com").cookie(admin.cookie())).andExpect(status().isOk());
    }

    @Test
    void studentCookiesOnACustomDomainHaveNoDomainAttributeAndOnSubdomainsKeepIt() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");

        List<String> custom = mvc.perform(post("/api/student/auth/logout").header("X-Forwarded-Host", "hocvien.bee.vn").header("Origin", "https://hocvien.bee.vn"))
                .andReturn().getResponse().getHeaders("Set-Cookie");
        assertThat(custom).isNotEmpty().allSatisfy(cookie -> assertThat(cookie).doesNotContainIgnoringCase("Domain="));
        List<String> subdomain = mvc.perform(post("/api/student/auth/logout").header("X-Forwarded-Host", HOST_A).header("Origin", "https://" + HOST_A)).andReturn().getResponse().getHeaders("Set-Cookie");
        assertThat(subdomain).isNotEmpty().allSatisfy(cookie -> assertThat(cookie).containsIgnoringCase("Domain=app.moovpark.com"));
    }

    // ── ask của Caddy ─────────────────────────────────────────────────────────

    @Test
    void caddyAsksOnlyForVerifiedDomainsOfActiveCentersAndOnlyFromTheInternalNetwork() throws Exception {
        assertThat(ask("hocvien.bee.vn")).isEqualTo(404);
        set(ownerA, HOST_A, "hocvien.bee.vn").andExpect(status().isOk());
        assertThat(ask("hocvien.bee.vn")).as("chưa xác minh").isEqualTo(404);
        verifyNow(ownerA, HOST_A, "hocvien.bee.vn");
        assertThat(ask("hocvien.bee.vn")).isEqualTo(200);
        assertThat(ask("HOCVIEN.bee.vn")).isEqualTo(200);
        assertThat(ask("khac.bee.vn")).isEqualTo(404);
        assertThat(ask("center-a.app.moovpark.com")).as("subdomain đã có chứng chỉ wildcard, không hỏi ask").isEqualTo(404);
        assertThat(ask("")).isEqualTo(404);
        assertThat(ask(null)).isEqualTo(404);
        assertThat(ask("hocvien.bee.vn' OR '1'='1")).isEqualTo(404);
        // Request đã đi qua reverse proxy (có X-Forwarded-*) hay tới từ địa chỉ công cộng thì không được trả lời.
        assertThat(mvc.perform(get("/internal/domains/ask").param("domain", "hocvien.bee.vn").header("X-Forwarded-For", "198.51.100.9")).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/internal/domains/ask").param("domain", "hocvien.bee.vn").header("X-Client-IP", "198.51.100.9")).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/internal/domains/ask").param("domain", "hocvien.bee.vn").header("X-Forwarded-Host", "app.moovpark.com")).andReturn().getResponse().getStatus()).isEqualTo(404);
        // Header giả địa chỉ nguồn nội bộ không đổi được kết quả khi địa chỉ socket là công cộng (/internal không qua ForwardedHeaderFilter: địa chỉ không bị thay).
        assertThat(mvc.perform(get("/internal/domains/ask").param("domain", "hocvien.bee.vn").header("X-Forwarded-For", "10.0.0.1").with(request -> {
            request.setRemoteAddr("198.51.100.9");
            return request;
        })).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/internal/domains/ask").param("domain", "hocvien.bee.vn").with(request -> {
            request.setRemoteAddr("198.51.100.9");
            return request;
        })).andReturn().getResponse().getStatus()).isEqualTo(404);
        // Mạng riêng của Docker (Caddy tới api) được.
        assertThat(mvc.perform(get("/internal/domains/ask").param("domain", "hocvien.bee.vn").with(request -> {
            request.setRemoteAddr("172.18.0.5");
            return request;
        })).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    // ── Kiểm lại định kỳ ──────────────────────────────────────────────────────

    @Test
    void theRecheckJobLapsesADomainAfterTwoFailuresInARowAndRevivesItWhenDnsIsRight() throws Exception {
        String token = verified(ownerA, HOST_A, "hocvien.bee.vn");
        when(dns.txt("_moov-verify.hocvien.bee.vn")).thenReturn(List.of(token));
        when(dns.addresses("hocvien.bee.vn")).thenReturn(List.of(VM_IP));
        assertThat(domains.recheckAll()).isZero();

        // DNS không còn trỏ về VM: một lượt lỗi chưa ngừng dịch vụ (thoáng lỗi DNS), hai lượt liên tiếp thì LAPSED.
        when(dns.addresses("hocvien.bee.vn")).thenReturn(List.of("198.51.100.7"));
        assertThat(domains.recheckAll()).isZero();
        assertThat(statusOf("hocvien.bee.vn")).isEqualTo("VERIFIED");
        assertThat(ask("hocvien.bee.vn")).isEqualTo(200);
        assertThat(domains.recheckAll()).isEqualTo(1);
        assertThat(statusOf("hocvien.bee.vn")).isEqualTo("LAPSED");
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "hocvien.bee.vn")).andExpect(status().isNotFound());
        assertThat(ask("hocvien.bee.vn")).as("ngừng cấp chứng chỉ").isEqualTo(404);

        // DNS đúng lại thì tự hoạt động lại.
        when(dns.addresses("hocvien.bee.vn")).thenReturn(List.of(VM_IP));
        assertThat(domains.recheckAll()).isEqualTo(1);
        assertThat(statusOf("hocvien.bee.vn")).isEqualTo("VERIFIED");
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "hocvien.bee.vn")).andExpect(status().isOk());
    }

    @Test
    void aDomainWhoseTxtWasRemovedLapsesSoANewOwnerOfThatDomainCanTakeItOver() throws Exception {
        String token = verified(ownerA, HOST_A, "hocvien.bee.vn");
        // Tên miền đổi chủ nhưng vẫn trỏ về VM (chủ mới cũng dùng Moov): bản ghi TXT của chủ cũ biến mất.
        when(dns.txt("_moov-verify.hocvien.bee.vn")).thenReturn(List.of());
        when(dns.addresses("hocvien.bee.vn")).thenReturn(List.of(VM_IP));
        domains.recheckAll();
        domains.recheckAll();
        assertThat(statusOf("hocvien.bee.vn")).isEqualTo("LAPSED");

        // Trung tâm mới xác minh thành công và lấy được tên miền (dòng LAPSED của trung tâm cũ không giữ chỗ).
        String tokenB = body(set(ownerB, HOST_B, "hocvien.bee.vn").andExpect(status().isOk())).get("txtValue").asText();
        assertThat(tokenB).isNotEqualTo(token);
        when(dns.txt("_moov-verify.hocvien.bee.vn")).thenReturn(List.of(tokenB));
        check(ownerB, HOST_B).andExpect(jsonPath("$.domain.status").value("VERIFIED"));
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "hocvien.bee.vn")).andExpect(jsonPath("$.slug").value("center-b"));
    }

    @Test
    void aDnsOutageIsNotCountedAsAFailureAndTheDomainKeepsServing() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");
        when(dns.txt(anyString())).thenThrow(new DnsLookup.UnavailableException("hết thời hạn", null));

        // Resolver hỏng nhiều lượt liền (quá hai lần) cũng không làm tên miền LAPSED: lượt bị bỏ qua, không đếm.
        for (int i = 0; i < 4; i++) {
            assertThat(domains.recheckAll()).isZero();
        }
        assertThat(statusOf("hocvien.bee.vn")).isEqualTo("VERIFIED");
        assertThat(jdbc.queryForObject("SELECT check_failures FROM center_domains WHERE host = 'hocvien.bee.vn'", Integer.class)).isZero();
        // Bấm "Kiểm tra" lúc đó: báo chưa tra được DNS (không nói "sai bản ghi"), trạng thái giữ nguyên.
        check(ownerA, HOST_A).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("DNS_UNAVAILABLE"));
        assertThat(statusOf("hocvien.bee.vn")).isEqualTo("VERIFIED");
    }

    @Test
    void theRecheckJobTakesAnAdvisoryLockSoOnlyOneInstanceSweeps() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");
        when(dns.addresses("hocvien.bee.vn")).thenReturn(List.of("198.51.100.7"));
        when(dns.txt("_moov-verify.hocvien.bee.vn")).thenReturn(List.of());

        // Một kết nối khác đang giữ khoá (instance khác đang chạy): lượt này bỏ qua, không đếm thất bại.
        try (java.sql.Connection other = java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            other.createStatement().execute("SELECT pg_advisory_lock(" + DomainRecheckJob.LOCK_KEY + ")");
            try {
                assertThat(job.runOnce()).isZero();
                assertThat(jdbc.queryForObject("SELECT check_failures FROM center_domains", Integer.class)).isZero();
            } finally {
                other.createStatement().execute("SELECT pg_advisory_unlock(" + DomainRecheckJob.LOCK_KEY + ")");
            }
        }
        job.runOnce();
        assertThat(jdbc.queryForObject("SELECT check_failures FROM center_domains", Integer.class)).isEqualTo(1);
    }

    @Test
    void theCustomHostOfASuspendedCenterIsNotUsedForLinks() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");
        assertThat(lookup.brands(List.of(centerA)).get(centerA).customHost()).isEqualTo("hocvien.bee.vn");

        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        // Tên miền không phục vụ nữa nên link của học sinh rơi về subdomain (nơi hiện thông báo trung tâm bị khoá), không dẫn tới 404 trống.
        assertThat(lookup.brands(List.of(centerA)).get(centerA).customHost()).isNull();
    }

    @Test
    void sendingTheSameNewDomainTwiceIsHarmlessAndKeepsTheFirstToken() throws Exception {
        String first = body(set(ownerA, HOST_A, "hocvien.bee.vn")).get("txtValue").asText();
        // Hai lượt cùng lúc (bấm đúp): lượt sau thấy tên miền đã đặt, không báo nhầm "đã có trung tâm khác dùng".
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            List<java.util.concurrent.Future<Integer>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 4; i++) {
                results.add(pool.submit(() -> set(ownerA, HOST_A, "hocvien.bee.vn").andReturn().getResponse().getStatus()));
            }
            for (java.util.concurrent.Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(body(adminGet("/api/admin/domain", ownerA, HOST_A)).get("domain").get("txtValue").asText()).isEqualTo(first);
        assertThat(count("center_domains")).isEqualTo(1);
    }

    // ── Link cho học sinh ─────────────────────────────────────────────────────

    @Test
    void studentLinksUseTheVerifiedDomainAndStaffLinksKeepTheSubdomain() throws Exception {
        assertThat(urls.student("center-a", "/activate")).isEqualTo("https://center-a.app.moovpark.com/activate");
        set(ownerA, HOST_A, "hocvien.bee.vn").andExpect(status().isOk());
        assertThat(urls.student("center-a", "/activate")).as("chưa xác minh thì vẫn subdomain").isEqualTo("https://center-a.app.moovpark.com/activate");

        verifyNow(ownerA, HOST_A, "hocvien.bee.vn");
        assertThat(urls.student("center-a", "/activate?code=X")).isEqualTo("https://hocvien.bee.vn/activate?code=X");
        assertThat(urls.studentOrigin("center-a")).isEqualTo("https://hocvien.bee.vn");
        assertThat(urls.student("center-b", "/")).isEqualTo("https://center-b.app.moovpark.com/");
        // Nhân sự luôn vào trang quản trị bằng subdomain (đăng nhập nhân sự và cookie nằm ở tên miền gốc).
        assertThat(urls.center("center-a", "/admin")).isEqualTo("https://center-a.app.moovpark.com/admin");
    }

    @Test
    void thePassCodeLookupAndDirectoryExposeTheOriginOfTheStudentApp() throws Exception {
        verified(ownerA, HOST_A, "hocvien.bee.vn");
        for (Object[] listing : new Object[][]{{ownerA, HOST_A}, {ownerB, HOST_B}}) {
            mvc.perform(put("/api/admin/directory").header("X-Forwarded-Host", (String) listing[1]).header("Origin", ORIGIN).cookie((Cookie) listing[0]).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"listed\":true,\"description\":\"Tiếng Anh cho bé\",\"region\":\"Quận 7, TP.HCM\",\"subjects\":[\"Tiếng Anh\"]}")).andExpect(status().isOk());
        }

        JsonNode page = body(mvc.perform(get("/api/public/directory")).andExpect(status().isOk()));
        for (JsonNode item : page.get("items")) {
            String expected = "center-a".equals(item.get("slug").asText()) ? "https://hocvien.bee.vn" : "https://" + item.get("slug").asText() + ".app.moovpark.com";
            assertThat(item.get("origin").asText()).isEqualTo(expected);
        }
        assertThat(page.get("items")).hasSize(2);
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    /** Đặt tên miền và cho DNS giả trả đúng, rồi bấm "Kiểm tra"; trả token. */
    private String verified(Cookie owner, String adminHost, String domain) throws Exception {
        String token = body(set(owner, adminHost, domain).andExpect(status().isOk())).get("txtValue").asText();
        when(dns.txt("_moov-verify." + domain)).thenReturn(List.of(token));
        when(dns.addresses(domain)).thenReturn(List.of(VM_IP));
        check(owner, adminHost).andExpect(status().isOk()).andExpect(jsonPath("$.domain.status").value("VERIFIED"));
        return token;
    }

    private void verifyNow(Cookie owner, String adminHost, String domain) throws Exception {
        String token = body(adminGet("/api/admin/domain", owner, adminHost)).get("domain").get("txtValue").asText();
        when(dns.txt("_moov-verify." + domain)).thenReturn(List.of(token));
        when(dns.addresses(domain)).thenReturn(List.of(VM_IP));
        check(owner, adminHost).andExpect(jsonPath("$.domain.status").value("VERIFIED"));
    }

    private int ask(String domain) throws Exception {
        var request = get("/internal/domains/ask");
        if (domain != null) {
            request = request.param("domain", domain);
        }
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private String statusOf(String host) {
        return jdbc.queryForObject("SELECT status FROM center_domains WHERE host = ?", String.class, host);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private ResultActions adminGet(String path, Cookie cookie, String host) throws Exception {
        return mvc.perform(get(path).header("X-Forwarded-Host", host).cookie(cookie));
    }

    private ResultActions set(Cookie cookie, String host, String domain) throws Exception {
        return mvc.perform(put("/api/admin/domain").header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("host", domain))));
    }

    private ResultActions check(Cookie cookie, String host) throws Exception {
        return mvc.perform(post("/api/admin/domain/check").header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie));
    }

    private ResultActions remove(Cookie cookie, String host) throws Exception {
        return mvc.perform(delete("/api/admin/domain").header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie));
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }
}
