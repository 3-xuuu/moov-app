package com.moovpark.moovapp.center.internal;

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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tên app, màu, logo và icon của trung tâm (plan mục 4.10), và endpoint công khai {@code /api/public/centers/current}
 * cho server của web (plan mục 4.4). Trung tâm của request luôn suy ra từ host.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BrandingIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String HOST_A = "center-a.app.moovpark.com";
    private static final String HOST_B = "center-b.app.moovpark.com";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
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
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'branding.uploads_per_hour'");
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Endpoint công khai ────────────────────────────────────────────────────

    @Test
    void thePublicEndpointNeedsNoLoginAndFallsBackToDefaultsForABrandNewCenter() throws Exception {
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("center-a"))
                .andExpect(jsonPath("$.name").value("Center center-a"))
                .andExpect(jsonPath("$.appName").value("Center center-a"))
                .andExpect(jsonPath("$.locale").value("vi"))
                .andExpect(jsonPath("$.primaryColor").doesNotExist())
                .andExpect(jsonPath("$.logoUrl").doesNotExist())
                .andExpect(jsonPath("$.icons").doesNotExist());
    }

    @Test
    void thePublicEndpointOnlyExposesWhatAnyVisitorMaySee() throws Exception {
        jdbc.update("UPDATE centers SET credit_balance = 77 WHERE id = ?", centerA);

        String body = mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A))
                .andReturn().getResponse().getContentAsString();

        assertThat(json.readTree(body).fieldNames()).toIterable()
                .containsExactlyInAnyOrder("slug", "name", "appName", "primaryColor", "locale", "logoUrl", "icons", "accentColor", "backgroundColor", "cornerStyle", "font", "coverUrl",
                        "greeting", "mascot", "hideMoovBadge", "timezone", "mapNodeShape", "mapNodeColor", "appLayout", "privacyPolicyUrl", "hasPrivacyPolicyText");
        assertThat(body).doesNotContain("77");
    }

    @Test
    void hostsThatAreNotARealCenterGetNotFound() throws Exception {
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "no-such.app.moovpark.com"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "app.moovpark.com"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "evil.com")).andExpect(status().isNotFound());
        // Trung tâm MOOV chỉ là kho giáo trình, không có app học sinh.
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", "moov.app.moovpark.com"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
    }

    // ── Tên app và màu ────────────────────────────────────────────────────────

    @Test
    void theOwnerSetsTheAppNameAndColorAndTheyShowUpPublicly() throws Exception {
        update(ownerA, HOST_A, "{\"appName\":\"  Bee English  \",\"primaryColor\":\"#FF8800\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appName").value("Bee English"))
                .andExpect(jsonPath("$.primaryColor").value("#ff8800"));

        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A))
                .andExpect(jsonPath("$.appName").value("Bee English")).andExpect(jsonPath("$.name").value("Center center-a"))
                .andExpect(jsonPath("$.primaryColor").value("#ff8800"));
        mvc.perform(get("/api/admin/branding").header("X-Forwarded-Host", HOST_A).cookie(ownerA))
                .andExpect(jsonPath("$.appName").value("Bee English"));
        assertThat(jdbc.queryForMap("SELECT actor_id, center_id FROM audit_log WHERE action = 'center.branding_update'"))
                .containsEntry("center_id", centerA);
    }

    @Test
    void leavingTheFieldsEmptyResetsToTheDefaults() throws Exception {
        update(ownerA, HOST_A, "{\"appName\":\"Bee\",\"primaryColor\":\"#112233\"}").andExpect(status().isOk());

        update(ownerA, HOST_A, "{\"appName\":\"   \"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.appName").doesNotExist()).andExpect(jsonPath("$.primaryColor").doesNotExist());

        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A))
                .andExpect(jsonPath("$.appName").value("Center center-a")).andExpect(jsonPath("$.primaryColor").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT app_name IS NULL AND primary_color IS NULL FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
    }

    @Test
    void invalidNamesAndColorsAreRefused() throws Exception {
        for (String body : List.of("{\"primaryColor\":\"red\"}", "{\"primaryColor\":\"#12345\"}", "{\"primaryColor\":\"#GGGGGG\"}",
                "{\"primaryColor\":\"112233\"}", "{\"appName\":\"" + "x".repeat(101) + "\"}")) {
            update(ownerA, HOST_A, body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(jdbc.queryForObject("SELECT app_name IS NULL AND primary_color IS NULL FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
    }

    @Test
    void theOwnerCanChangeOnlyTheirBillingCountryUsingAnUppercaseIsoCode() throws Exception {
        update(ownerA, HOST_A, "{\"billingCountry\":\"US\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.billingCountry").value("US"));

        assertThat(jdbc.queryForObject("SELECT billing_country FROM centers WHERE id = ?", String.class, centerA)).isEqualTo("US");
        update(ownerA, HOST_A, "{\"billingCountry\":\"us\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(jdbc.queryForObject("SELECT billing_country FROM centers WHERE id = ?", String.class, centerA)).isEqualTo("US");
    }

    @Test
    void anUnknownCountryCodeIsRefusedBecauseItPicksThePaymentGateway() throws Exception {
        update(ownerA, HOST_A, "{\"billingCountry\":\"ZZ\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_COUNTRY"));

        assertThat(jdbc.queryForObject("SELECT billing_country FROM centers WHERE id = ?", String.class, centerA)).isEqualTo("VN");
    }

    @Test
    void theCountryCannotChangeWhileATopUpOrderIsWaitingForPayment() throws Exception {
        UUID owner = jdbc.queryForObject("SELECT staff_user_id FROM center_members WHERE center_id = ? LIMIT 1", UUID.class, centerA);
        jdbc.update("""
                INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, status, created_by, expires_at)
                VALUES (?, ?, ?, 100, 100000, 'PENDING', ?, now() + interval '15 minutes')""",
                UUID.randomUUID(), centerA, UUID.randomUUID(), owner);

        update(ownerA, HOST_A, "{\"billingCountry\":\"US\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BILLING_COUNTRY_LOCKED"));
        assertThat(jdbc.queryForObject("SELECT billing_country FROM centers WHERE id = ?", String.class, centerA)).isEqualTo("VN");

        jdbc.update("UPDATE topup_orders SET status = 'PAID', paid_at = now() WHERE center_id = ?", centerA);
        update(ownerA, HOST_A, "{\"billingCountry\":\"US\"}").andExpect(status().isOk());
    }

    @Test
    void aCancelledOrderStillPayableOnItsLinkAlsoLocksTheCountryButAnExpiredOneDoesNot() throws Exception {
        UUID owner = jdbc.queryForObject("SELECT staff_user_id FROM center_members WHERE center_id = ? LIMIT 1", UUID.class, centerA);
        UUID order = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO topup_orders (id, center_id, request_id, credits, amount_vnd, status, created_by, expires_at)
                VALUES (?, ?, ?, 100, 100000, 'CANCELLED', ?, now() + interval '10 minutes')""",
                order, centerA, UUID.randomUUID(), owner);

        // Khách bấm huỷ nhưng còn trả lại được trên cùng link: đổi cổng lúc này làm lệch đối soát.
        update(ownerA, HOST_A, "{\"billingCountry\":\"US\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BILLING_COUNTRY_LOCKED"));

        // Quá hạn thanh toán hơn một giờ (kể cả đơn kẹt PENDING vì cổng chưa cấu hình): không chặn mãi.
        jdbc.update("UPDATE topup_orders SET status = 'PENDING', expires_at = now() - interval '2 hours' WHERE id = ?", order);
        update(ownerA, HOST_A, "{\"billingCountry\":\"US\"}").andExpect(status().isOk());
    }

    // ── Logo và icon ──────────────────────────────────────────────────────────

    @Test
    void uploadingALogoPublishesTheWholeIconSetAtPermanentUrls() throws Exception {
        JsonNode result = body(uploadLogo(ownerA, HOST_A, png(400, 300, Color.ORANGE)).andExpect(status().isOk()));

        String logoUrl = result.get("logoUrl").asText();
        assertThat(logoUrl).matches("/api/public/files/centers/" + centerA + "/[0-9a-f]{16}/logo\\.png");
        String dir = logoUrl.substring(0, logoUrl.length() - "logo.png".length());
        JsonNode icons = result.get("icons");
        assertThat(icons.get("icon192").asText()).isEqualTo(dir + "icon-192.png");
        assertThat(icons.get("icon512").asText()).isEqualTo(dir + "icon-512.png");
        assertThat(icons.get("maskable512").asText()).isEqualTo(dir + "icon-maskable-512.png");
        assertThat(icons.get("appleTouch180").asText()).isEqualTo(dir + "apple-touch-180.png");

        // Ai cũng tải được, không cần đăng nhập, và cache vô thời hạn vì tên file có hash.
        assertThat(sizeOf(fetch(logoUrl))).containsExactly(400, 300);
        assertThat(sizeOf(fetch(icons.get("icon192").asText()))).containsExactly(192, 192);
        assertThat(sizeOf(fetch(icons.get("icon512").asText()))).containsExactly(512, 512);
        assertThat(sizeOf(fetch(icons.get("maskable512").asText()))).containsExactly(512, 512);
        assertThat(sizeOf(fetch(icons.get("appleTouch180").asText()))).containsExactly(180, 180);
        mvc.perform(get(logoUrl)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("immutable")));

        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A))
                .andExpect(jsonPath("$.logoUrl").value(logoUrl)).andExpect(jsonPath("$.icons.maskable512").value(dir + "icon-maskable-512.png"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'center.logo_update' AND center_id = ?", Integer.class, centerA)).isEqualTo(1);
    }

    @Test
    void aDifferentLogoGetsNewUrlsAndTheSameLogoGetsTheSameOnes() throws Exception {
        String first = body(uploadLogo(ownerA, HOST_A, png(300, 300, Color.RED)).andExpect(status().isOk())).get("logoUrl").asText();
        String again = body(uploadLogo(ownerA, HOST_A, png(300, 300, Color.RED)).andExpect(status().isOk())).get("logoUrl").asText();
        String changed = body(uploadLogo(ownerA, HOST_A, png(300, 300, Color.BLUE)).andExpect(status().isOk())).get("logoUrl").asText();

        assertThat(again).isEqualTo(first);
        assertThat(changed).isNotEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT logo_url FROM centers WHERE id = ?", String.class, centerA)).isEqualTo(changed);
        // Icon cũ vẫn tải được: điện thoại đã cài app có thể còn giữ URL cũ.
        mvc.perform(get(first)).andExpect(status().isOk());
    }

    @Test
    void changingNameAndColorKeepsTheLogo() throws Exception {
        String logo = body(uploadLogo(ownerA, HOST_A, png(300, 300, Color.RED)).andExpect(status().isOk())).get("logoUrl").asText();

        update(ownerA, HOST_A, "{\"appName\":\"Bee\"}").andExpect(status().isOk()).andExpect(jsonPath("$.logoUrl").value(logo));
    }

    @Test
    void filesThatAreNotUsablePicturesAreRefusedAndTheOldLogoStays() throws Exception {
        String logo = body(uploadLogo(ownerA, HOST_A, png(300, 300, Color.RED)).andExpect(status().isOk())).get("logoUrl").asText();

        uploadLogo(ownerA, HOST_A, "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        uploadLogo(ownerA, HOST_A, "logo.png nhưng là chữ".getBytes(StandardCharsets.UTF_8)).andExpect(status().isBadRequest());
        uploadLogo(ownerA, HOST_A, png(100, 100, Color.RED)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        uploadLogo(ownerA, HOST_A, new byte[2 * 1024 * 1024 + 1])
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));

        assertThat(jdbc.queryForObject("SELECT logo_url FROM centers WHERE id = ?", String.class, centerA)).isEqualTo(logo);
        mvc.perform(put("/api/admin/branding/logo").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("HTTP_400"));
    }

    @Test
    void logoUploadsAreLimitedPerCenter() throws Exception {
        for (int i = 0; i < 10; i++) {
            uploadLogo(ownerA, HOST_A, png(200 + i, 200, Color.RED)).andExpect(status().isOk());
        }
        uploadLogo(ownerA, HOST_A, png(300, 200, Color.RED)).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    // ── Phân quyền và tách trung tâm ──────────────────────────────────────────

    @Test
    void aTeacherCannotChangeOrEvenReadTheBranding() throws Exception {
        mvc.perform(get("/api/admin/branding").header("X-Forwarded-Host", HOST_A).cookie(teacherA))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        update(teacherA, HOST_A, "{\"appName\":\"Hacked\"}").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        uploadLogo(teacherA, HOST_A, png(300, 300, Color.RED)).andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT app_name IS NULL AND logo_url IS NULL FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
    }

    @Test
    void centerAOwnerCannotReadOrChangeCenterBBranding() throws Exception {
        mvc.perform(get("/api/admin/branding").header("X-Forwarded-Host", HOST_B).cookie(ownerA))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        update(ownerA, HOST_B, "{\"appName\":\"Hacked\",\"primaryColor\":\"#000000\"}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        uploadLogo(ownerA, HOST_B, png(300, 300, Color.RED)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));

        assertThat(jdbc.queryForObject("SELECT app_name IS NULL AND primary_color IS NULL AND logo_url IS NULL FROM centers WHERE id = ?", Boolean.class, centerB)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log", Integer.class)).isZero();
        // Chủ B vẫn sửa được trung tâm của mình, và chỉ của mình.
        update(ownerB, HOST_B, "{\"appName\":\"B App\"}").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT app_name IS NULL FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
    }

    @Test
    void anonymousCallersAndUnknownHostsCannotUseTheAdminEndpoints() throws Exception {
        mvc.perform(get("/api/admin/branding").header("X-Forwarded-Host", HOST_A)).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/admin/branding").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        uploadLogoAnonymously(HOST_A).andExpect(status().isUnauthorized());
        update(ownerA, "no-such.app.moovpark.com", "{}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        update(ownerA, "app.moovpark.com", "{}").andExpect(status().isNotFound());
    }

    @Test
    void theFileEndpointOnlyServesStoredPngs() throws Exception {
        mvc.perform(get("/api/public/files/centers/nothing/here.png")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/files/centers/nothing/here.txt")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/files/x.png")).andExpect(status().isNotFound());
    }

    // ── Thương hiệu mở rộng (C4) ──────────────────────────────────────────────

    private static String full(String extra) {
        return "{\"appName\":\"Bee\",\"primaryColor\":\"#112233\"" + extra + "}";
    }

    @Test
    void aBrandNewCenterHasTheMoovDefaultsForEveryExtendedField() throws Exception {
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accentColor").doesNotExist()).andExpect(jsonPath("$.backgroundColor").doesNotExist()).andExpect(jsonPath("$.cornerStyle").value("ROUNDED"))
                .andExpect(jsonPath("$.font").doesNotExist()).andExpect(jsonPath("$.coverUrl").doesNotExist()).andExpect(jsonPath("$.greeting").doesNotExist())
                .andExpect(jsonPath("$.mascot").doesNotExist()).andExpect(jsonPath("$.hideMoovBadge").value(false));
    }

    @Test
    void theOwnerSetsEveryExtendedFieldAndTheyShowUpPubliclyAndInTheAdminView() throws Exception {
        String world = jdbc.queryForObject("SELECT slug FROM worlds ORDER BY position LIMIT 1", String.class);
        update(ownerA, HOST_A, full(",\"accentColor\":\"#FF8800\",\"backgroundColor\":\"#FFF8EE\",\"cornerStyle\":\"SOFT\",\"font\":\"Baloo 2\","
                + "\"greeting\":\"  Chào mừng các bé!  \",\"mascot\":\"" + world + "\",\"hideMoovBadge\":true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accentColor").value("#ff8800")).andExpect(jsonPath("$.backgroundColor").value("#fff8ee"))
                .andExpect(jsonPath("$.cornerStyle").value("SOFT")).andExpect(jsonPath("$.font").value("Baloo 2")).andExpect(jsonPath("$.greeting").value("Chào mừng các bé!"))
                .andExpect(jsonPath("$.mascot").value(world)).andExpect(jsonPath("$.hideMoovBadge").value(true));

        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A)).andExpect(jsonPath("$.accentColor").value("#ff8800"))
                .andExpect(jsonPath("$.backgroundColor").value("#fff8ee")).andExpect(jsonPath("$.cornerStyle").value("SOFT")).andExpect(jsonPath("$.font").value("Baloo 2"))
                .andExpect(jsonPath("$.greeting").value("Chào mừng các bé!")).andExpect(jsonPath("$.mascot").value(world)).andExpect(jsonPath("$.hideMoovBadge").value(true));
        mvc.perform(get("/api/admin/branding").header("X-Forwarded-Host", HOST_A).cookie(ownerA)).andExpect(jsonPath("$.greeting").value("Chào mừng các bé!"))
                .andExpect(jsonPath("$.hideMoovBadge").value(true));
        // Nhật ký ghi từng trường đổi.
        assertThat(jdbc.queryForObject("SELECT payload->'font'->>'to' FROM audit_log WHERE action = 'center.branding_update' AND center_id = ?", String.class, centerA)).isEqualTo("Baloo 2");
        // Trung tâm khác không bị ảnh hưởng.
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_B)).andExpect(jsonPath("$.accentColor").doesNotExist())
                .andExpect(jsonPath("$.hideMoovBadge").value(false));
    }

    @Test
    void sendingTheDecorationFieldsEmptyAgainResetsThemAndTheRobotIsAValidMascot() throws Exception {
        update(ownerA, HOST_A, full(",\"accentColor\":\"#ff8800\",\"font\":\"Nunito\",\"greeting\":\"Xin chào\",\"mascot\":\"robot\",\"hideMoovBadge\":true,\"cornerStyle\":\"SQUARE\""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mascot").value("robot"));

        update(ownerA, HOST_A, "{}").andExpect(status().isOk()).andExpect(jsonPath("$.accentColor").doesNotExist()).andExpect(jsonPath("$.font").doesNotExist())
                .andExpect(jsonPath("$.greeting").doesNotExist()).andExpect(jsonPath("$.mascot").doesNotExist()).andExpect(jsonPath("$.hideMoovBadge").value(false))
                .andExpect(jsonPath("$.cornerStyle").value("ROUNDED"));
    }

    /** Trống là mặc định cho MỌI trường (không chỉ lời chào và linh vật): client đặt lại bằng chuỗi rỗng không bị 400. */
    /** Thân thiếu hideMoovBadge là client cũ (tab mở từ trước deploy): 400, thương hiệu đang có KHÔNG bị xoá. */
    @Test
    void aBodyWithoutTheNewFieldsIsRefusedInsteadOfWipingTheBranding() throws Exception {
        update(ownerA, HOST_A, full(",\"accentColor\":\"#ff8800\",\"hideMoovBadge\":true")).andExpect(status().isOk());

        mvc.perform(put("/api/admin/branding").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"appName\":\"Chỉ đổi tên\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(jdbc.queryForObject("SELECT accent_color = '#ff8800' AND hide_moov_badge FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
    }

    @Test
    void emptyStringsResetEveryFieldLikeNull() throws Exception {
        update(ownerA, HOST_A, full(",\"accentColor\":\"#ff8800\",\"backgroundColor\":\"#fff8ee\",\"font\":\"Nunito\",\"cornerStyle\":\"SQUARE\",\"greeting\":\"Xin chào\",\"mascot\":\"robot\""))
                .andExpect(status().isOk());

        update(ownerA, HOST_A, "{\"primaryColor\":\"\",\"accentColor\":\"\",\"backgroundColor\":\"\",\"font\":\"\",\"cornerStyle\":\"\",\"greeting\":\"\",\"mascot\":\"\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.primaryColor").doesNotExist()).andExpect(jsonPath("$.accentColor").doesNotExist())
                .andExpect(jsonPath("$.backgroundColor").doesNotExist()).andExpect(jsonPath("$.font").doesNotExist()).andExpect(jsonPath("$.greeting").doesNotExist())
                .andExpect(jsonPath("$.mascot").doesNotExist()).andExpect(jsonPath("$.cornerStyle").value("ROUNDED"));
    }

    /** Nút bản đồ (V169): tab mở từ trước deploy không gửi hai trường này, và PUT ghi đè toàn bộ: vắng phải là giữ nguyên, chỉ chuỗi rỗng mới về mặc định. */
    @Test
    void theMapNodeStyleIsKeptWhenAbsentAndResetByAnEmptyString() throws Exception {
        update(ownerA, HOST_A, full(",\"mapNodeShape\":\"HEX\",\"mapNodeColor\":\"#1F9E5F\"")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mapNodeShape").value("HEX")).andExpect(jsonPath("$.mapNodeColor").value("#1f9e5f"));
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A)).andExpect(jsonPath("$.mapNodeShape").value("HEX")).andExpect(jsonPath("$.mapNodeColor").value("#1f9e5f"));
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_B)).andExpect(jsonPath("$.mapNodeShape").doesNotExist()).andExpect(jsonPath("$.mapNodeColor").doesNotExist());

        update(ownerA, HOST_A, full(",\"font\":\"Nunito\"")).andExpect(status().isOk()).andExpect(jsonPath("$.mapNodeShape").value("HEX")).andExpect(jsonPath("$.mapNodeColor").value("#1f9e5f"));
        update(ownerA, HOST_A, full(",\"mapNodeShape\":\"\",\"mapNodeColor\":\"\"")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mapNodeShape").doesNotExist()).andExpect(jsonPath("$.mapNodeColor").doesNotExist());

        update(ownerA, HOST_A, full(",\"mapNodeShape\":\"STAR\"")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_MAP_NODE_SHAPE"));
        update(ownerA, HOST_A, full(",\"mapNodeColor\":\"red;}\"")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        update(ownerA, HOST_B, full(",\"mapNodeShape\":\"KEY\"")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM centers WHERE map_node_shape IS NOT NULL OR map_node_color IS NOT NULL", Integer.class)).isZero();
    }

    /** Bố cục app (U6): chỉ chủ trung tâm, chỉ trung tâm của mình; sai thì 400 và giữ nguyên; trùng mặc định thì lưu NULL; đổi thương hiệu không đụng tới bố cục. */
    @Test
    void theOwnerArrangesTheAppLayoutOfTheirOwnCenterOnly() throws Exception {
        layout(ownerA, HOST_A, "{\"menu\":{\"hidden\":[\"arena\"]},\"lesson\":\"WIDE\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.tabs", org.hamcrest.Matchers.contains("quests", "shop"))).andExpect(jsonPath("$.lesson").value("WIDE")).andExpect(jsonPath("$.map").value("NAMED"));
        update(ownerA, HOST_A, full("")).andExpect(status().isOk());
        mvc.perform(get("/api/admin/branding/layout").header("X-Forwarded-Host", HOST_A).cookie(ownerA)).andExpect(jsonPath("$.menu.hidden[0]").value("arena"));
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A)).andExpect(jsonPath("$.appLayout.menu.hidden[0]").value("arena"));
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_B)).andExpect(jsonPath("$.appLayout.menu.hidden").isEmpty());
        assertThat(jdbc.queryForObject("SELECT payload->'to'->>'lesson' FROM audit_log WHERE action = 'center.app_layout_update' AND center_id = ?", String.class, centerA)).isEqualTo("WIDE");

        layout(ownerA, HOST_A, "{\"tabs\":[\"parent\"]}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_APP_LAYOUT"));
        layout(ownerA, HOST_A, "null").andExpect(status().isBadRequest());
        layout(ownerA, HOST_B, "{}").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        mvc.perform(get("/api/admin/branding/layout").header("X-Forwarded-Host", HOST_B).cookie(ownerA)).andExpect(status().isForbidden());
        layout(teacherA, HOST_A, "{}").andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/branding/layout").header("X-Forwarded-Host", HOST_A).cookie(teacherA)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/branding/layout").header("X-Forwarded-Host", HOST_A)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT app_layout->>'lesson' FROM centers WHERE id = ?", String.class, centerA)).isEqualTo("WIDE");
        assertThat(jdbc.queryForObject("SELECT app_layout IS NULL FROM centers WHERE id = ?", Boolean.class, centerB)).isTrue();

        layout(ownerA, HOST_A, "{}").andExpect(status().isOk()).andExpect(jsonPath("$.lesson").value("NARROW"));
        assertThat(jdbc.queryForObject("SELECT app_layout IS NULL FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
        // Dữ liệu cũ không còn hợp lệ (mã đã bỏ khỏi app) thì app học sinh dùng mặc định, không lỗi.
        jdbc.update("UPDATE centers SET app_layout = '{\"tabs\":[\"gone\"]}'::jsonb WHERE id = ?", centerA);
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A)).andExpect(status().isOk()).andExpect(jsonPath("$.appLayout.tabs[1]").value("arena"));
    }

    private ResultActions layout(Cookie cookie, String host, String body) throws Exception {
        return mvc.perform(put("/api/admin/branding/layout").header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Hạn mức tải logo và ảnh bìa là setting của Moov admin (không hằng số trong code). */
    @Test
    void theUploadLimitComesFromThePlatformSetting() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'branding.uploads_per_hour'");
        uploadCover(ownerA, HOST_A, png(1000, 400, Color.GREEN)).andExpect(status().isOk());
        uploadCover(ownerA, HOST_A, png(1001, 400, Color.GREEN)).andExpect(status().isOk());
        uploadCover(ownerA, HOST_A, png(1002, 400, Color.GREEN)).andExpect(status().isTooManyRequests());
        // Logo có bộ đếm riêng nhưng cùng hạn mức.
        uploadLogo(ownerA, HOST_A, png(200, 200, Color.RED)).andExpect(status().isOk());
    }

    @Test
    void valuesOutsideTheAllowedListsAreRefusedAndChangeNothing() throws Exception {
        update(ownerA, HOST_A, full(",\"font\":\"Comic Sans\"")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_FONT"));
        update(ownerA, HOST_A, full(",\"cornerStyle\":\"ROUND\"")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CORNER_STYLE"));
        update(ownerA, HOST_A, full(",\"mascot\":\"khong-co-linh-vat\"")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MASCOT_INVALID"));
        update(ownerA, HOST_A, full(",\"accentColor\":\"red\"")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        update(ownerA, HOST_A, full(",\"backgroundColor\":\"#12345\"")).andExpect(status().isBadRequest());
        // Chuỗi chèn CSS hay HTML không qua được danh sách font và dạng màu.
        update(ownerA, HOST_A, full(",\"font\":\"x; background:url(//evil)\"")).andExpect(status().isBadRequest());
        update(ownerA, HOST_A, full(",\"accentColor\":\"#fff;} body{display:none\"")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT font IS NULL AND accent_color IS NULL AND mascot IS NULL AND NOT hide_moov_badge FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
    }

    /** Lời chào hiện ở trang chủ học sinh, nên cùng luật chữ tự do với tên trung tâm: không link, email, số điện thoại, ký tự điều khiển. */
    @Test
    void theGreetingFollowsTheFreeTextRules() throws Exception {
        for (String bad : List.of("Gọi 0901234567 ngay", "Vào http://evil.example", "mail evil@example.com", "x".repeat(81), "Chào\\u202Eabc")) {
            update(ownerA, HOST_A, full(",\"greeting\":" + json.writeValueAsString(bad))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.anyOf(
                    org.hamcrest.Matchers.is("GREETING_INVALID"), org.hamcrest.Matchers.is("VALIDATION_FAILED"))));
        }
        update(ownerA, HOST_A, full(",\"greeting\":\"Chào các bé nhé!\"")).andExpect(status().isOk());
        // Chỉ khoảng trắng là "không có lời chào".
        update(ownerA, HOST_A, full(",\"greeting\":\"   \"")).andExpect(status().isOk()).andExpect(jsonPath("$.greeting").doesNotExist());
    }

    @Test
    void theCoverImageIsRedrawnAsAJpegWithAHashedUrlAndCanBeRemoved() throws Exception {
        JsonNode result = body(uploadCover(ownerA, HOST_A, png(2400, 800, Color.ORANGE)).andExpect(status().isOk()));

        String url = result.get("coverUrl").asText();
        assertThat(url).matches("/api/public/files/centers/" + centerA + "/[0-9a-f]{16}/cover\\.jpg");
        BufferedImage cover = ImageIO.read(new ByteArrayInputStream(fetch(url)));
        assertThat(cover.getWidth()).as("thu nhỏ còn tối đa 1600 px rộng, giữ tỉ lệ").isEqualTo(1600);
        assertThat(cover.getHeight()).isEqualTo(533);
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("immutable")));
        mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", HOST_A)).andExpect(jsonPath("$.coverUrl").value(url));
        // Đổi tên, màu không làm mất ảnh bìa; ảnh khác ra URL khác.
        update(ownerA, HOST_A, full("")).andExpect(jsonPath("$.coverUrl").value(url));
        String other = body(uploadCover(ownerA, HOST_A, png(1000, 400, Color.BLUE)).andExpect(status().isOk())).get("coverUrl").asText();
        assertThat(other).isNotEqualTo(url);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'center.cover_update' AND center_id = ?", Integer.class, centerA)).isEqualTo(2);

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/admin/branding/cover").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.coverUrl").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT cover_url IS NULL FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
    }

    /** Trần dung lượng là setting (V165): đổi là lần tải kế tiếp theo số mới, và web đọc được cùng con số đó. */
    @Test
    void imageSizeLimitsFollowThePlatformSettings() throws Exception {
        try {
            jdbc.update("UPDATE platform_settings SET value = '102400' WHERE key = 'image.logo_max_bytes'");
            jdbc.update("UPDATE platform_settings SET value = '5242880' WHERE key = 'image.cover_max_bytes'");
            uploadLogo(ownerA, HOST_A, new byte[102_401]).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
            // Trên 4 MB (mặc định cũ) nhưng trong giới hạn mới: qua được bước dung lượng, chỉ còn bị chê không phải ảnh.
            uploadCover(ownerA, HOST_A, new byte[4 * 1024 * 1024 + 1]).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
            mvc.perform(get("/api/admin/image-limits").header("X-Forwarded-Host", HOST_A).cookie(ownerA)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.logo").value(102_400)).andExpect(jsonPath("$.cover").value(5_242_880)).andExpect(jsonPath("$.worldTile").value(5_242_880));
            mvc.perform(get("/api/admin/image-limits").header("X-Forwarded-Host", HOST_A)).andExpect(status().isUnauthorized());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '2097152' WHERE key = 'image.logo_max_bytes'");
            jdbc.update("UPDATE platform_settings SET value = '4194304' WHERE key = 'image.cover_max_bytes'");
        }
    }

    @Test
    void coverFilesThatAreNotUsableBannersAreRefusedAndTheOldCoverStays() throws Exception {
        String url = body(uploadCover(ownerA, HOST_A, png(1200, 400, Color.GREEN)).andExpect(status().isOk())).get("coverUrl").asText();

        uploadCover(ownerA, HOST_A, "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        // Câu báo lỗi là của ảnh bìa (không phải câu "mỗi cạnh từ 128 px" của logo).
        uploadCover(ownerA, HOST_A, png(300, 150, Color.RED)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("600×200")));
        uploadCover(ownerA, HOST_A, new byte[4 * 1024 * 1024 + 1]).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));

        assertThat(jdbc.queryForObject("SELECT cover_url FROM centers WHERE id = ?", String.class, centerA)).isEqualTo(url);
    }

    @Test
    void coverUploadsAreLimitedPerCenterAndOnlyTheOwnerOfTheCenterCanChangeIt() throws Exception {
        for (int i = 0; i < 10; i++) {
            uploadCover(ownerA, HOST_A, png(1000 + i, 400, Color.GREEN)).andExpect(status().isOk());
        }
        uploadCover(ownerA, HOST_A, png(1000, 400, Color.GREEN)).andExpect(status().isTooManyRequests());
        // Hạn mức theo trung tâm; giáo viên và chủ trung tâm khác không đổi được.
        uploadCover(ownerB, HOST_B, png(1000, 400, Color.GREEN)).andExpect(status().isOk());
        uploadCover(teacherA, HOST_A, png(1000, 400, Color.GREEN)).andExpect(status().isForbidden());
        uploadCover(ownerB, HOST_A, png(1000, 400, Color.GREEN)).andExpect(status().isForbidden());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ResultActions uploadCover(Cookie cookie, String host, byte[] bytes) throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, "/api/admin/branding/cover").file(new MockMultipartFile("file", "cover.png", "image/png", bytes))
                .header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie));
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private ResultActions update(Cookie cookie, String host, String body) throws Exception {
        // Thân PUT phải đủ các trường (hideMoovBadge bắt buộc): các test không quan tâm tới nó được thêm giá trị mặc định.
        if (!body.contains("hideMoovBadge")) {
            body = body.equals("{}") ? "{\"hideMoovBadge\":false}" : "{\"hideMoovBadge\":false," + body.substring(1);
        }
        return mvc.perform(put("/api/admin/branding").header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions uploadLogo(Cookie cookie, String host, byte[] bytes) throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, "/api/admin/branding/logo").file(new MockMultipartFile("file", "logo.png", "image/png", bytes))
                .header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie));
    }

    private ResultActions uploadLogoAnonymously(String host) throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, "/api/admin/branding/logo").file(new MockMultipartFile("file", "logo.png", "image/png", new byte[]{1}))
                .header("X-Forwarded-Host", host).header("Origin", ORIGIN));
    }

    private byte[] fetch(String url) throws Exception {
        MvcResult result = mvc.perform(get(url)).andExpect(status().isOk()).andReturn();
        return result.getResponse().getContentAsByteArray();
    }

    private static int[] sizeOf(byte[] png) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        return new int[]{image.getWidth(), image.getHeight()};
    }

    private static byte[] png(int width, int height, Color color) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
