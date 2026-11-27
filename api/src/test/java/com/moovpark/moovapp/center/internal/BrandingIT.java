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
                .containsExactlyInAnyOrder("slug", "name", "appName", "primaryColor", "locale", "logoUrl", "icons");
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
        uploadLogo(ownerA, HOST_A, new byte[LogoProcessor.MAX_BYTES + 1])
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

    // ── helpers ───────────────────────────────────────────────────────────────

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private ResultActions update(Cookie cookie, String host, String body) throws Exception {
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
