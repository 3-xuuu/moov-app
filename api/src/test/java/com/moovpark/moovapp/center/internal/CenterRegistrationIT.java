package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.testsupport.RecordingEmailSender;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Đăng ký trung tâm → email → đặt mật khẩu → đăng nhập, qua stack thật. */
@SpringBootTest
@AutoConfigureMockMvc
class CenterRegistrationIT {

    private static final String PLATFORM_HOST = "app.moovpark.com";
    private static final String ORIGIN = "https://app.moovpark.com";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    com.moovpark.moovapp.notification.EmailOutbox outbox;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM staff_tokens");
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM center_members");
        jdbc.update("DELETE FROM staff_users");
        jdbc.update("DELETE FROM centers WHERE kind = 'CENTER'");
        jdbc.update("DELETE FROM rate_limits");
    }

    @Test
    void registrationCreatesCenterOwnerTokenAndWelcomeEmailTogether() throws Exception {
        register("Anh Ngữ Bee", "anh-ngu-bee", "Owner@Example.com ", true)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("anh-ngu-bee"))
                .andExpect(jsonPath("$.adminUrl").value("https://anh-ngu-bee.app.moovpark.com/admin"));

        assertThat(jdbc.queryForMap("SELECT name, status, locale, billing_country, terms_version, kind, credit_balance FROM centers WHERE slug = 'anh-ngu-bee'"))
                .containsEntry("name", "Anh Ngữ Bee").containsEntry("status", "ACTIVE").containsEntry("kind", "CENTER")
                .containsEntry("billing_country", "VN").containsEntry("terms_version", "draft-1").containsEntry("credit_balance", 0);
        assertThat(jdbc.queryForObject("SELECT terms_accepted_at IS NOT NULL FROM centers WHERE slug = 'anh-ngu-bee'", Boolean.class)).isTrue();
        Map<String, Object> owner = jdbc.queryForMap("SELECT id, email, password_hash, email_verified_at FROM staff_users");
        assertThat(owner).containsEntry("email", "owner@example.com").containsEntry("password_hash", null).containsEntry("email_verified_at", null);
        assertThat(jdbc.queryForMap("SELECT role, status FROM center_members")).containsEntry("role", "OWNER").containsEntry("status", "ACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE template = 'owner-welcome' AND to_email = 'owner@example.com'", Integer.class)).isEqualTo(1);
    }

    @Test
    void theLinkInTheEmailSetsThePasswordOnceAndThenLoginWorks() throws Exception {
        register("Bee", "bee-center", "owner@example.com", true).andExpect(status().isCreated());
        String token = tokenFromOutbox("setPasswordUrl");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_tokens WHERE token_hash = ? AND purpose = 'SET_PASSWORD'", Integer.class, sha256(token)))
                .as("DB chỉ giữ hash của token").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_tokens WHERE token_hash = ?", Integer.class, token)).isZero();

        login("owner@example.com", "new-password-1").andExpect(status().isUnauthorized());

        setPassword(token, "new-password-1").andExpect(status().isNoContent());

        login("owner@example.com", "new-password-1").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM staff_users", Boolean.class)).isTrue();
        setPassword(token, "another-password-2").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
        login("owner@example.com", "another-password-2").andExpect(status().isUnauthorized());
    }

    @Test
    void sameSlugIsRefusedAndLeavesNothingBehind() throws Exception {
        register("Bee", "bee-center", "owner@example.com", true).andExpect(status().isCreated());

        register("Other", "bee-center", "second@example.com", true)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLUG_TAKEN"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM centers WHERE kind = 'CENTER'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_users", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isEqualTo(1);
    }

    @Test
    void anEmailThatAlreadyHasAnAccountGetsTheSameAnswerAsANewOne() throws Exception {
        String fresh = register("Bee", "bee-center", "owner@example.com", true).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        // Người lạ đoán email: không biết email này đã đăng ký (không 409), và không tạo thêm gì.
        String again = register("Other", "other-center", "OWNER@example.com", true).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        assertThat(again).contains("\"slug\":\"other-center\"").contains("other-center.app.moovpark.com/admin");
        assertThat(fresh).contains("\"slug\":\"bee-center\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM centers WHERE kind = 'CENTER'", Integer.class)).as("không tạo trung tâm thứ hai").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_users", Integer.class)).isEqualTo(1);
        // Chủ email thật nhận thư báo, không phải link đặt mật khẩu mới.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE template = 'register-existing' AND to_email = 'owner@example.com'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_tokens", Integer.class)).as("không cấp token mới").isEqualTo(1);
    }

    @Test
    void oneEmailCannotBeUsedToSpamSomeoneWithRegistrations() throws Exception {
        for (int i = 0; i < 3; i++) {
            register("Bee " + i, "bee-center-" + i, "victim@example.com", true).andExpect(status().isCreated());
        }
        register("Bee 4", "bee-center-4", "victim@example.com", true).andExpect(status().isTooManyRequests());
    }

    @ParameterizedTest
    @ValueSource(strings = {"www", "api", "app", "admin", "cdn", "static", "mail", "moov", "help", "support", "status", "docs", "blog", "API", " Admin "})
    void reservedSlugsAreRefused(String slug) throws Exception {
        register("Bee", slug, "owner@example.com", true)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SLUG_RESERVED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ab", "-bee", "bee-", "a.b", "bee center", "bee_center", "bee/../x", "đại-học", "abcdefghijabcdefghijabcdefghijabcdefghija"})
    void malformedSlugsAreRefused(String slug) throws Exception {
        register("Bee", slug, "owner@example.com", true)
                .andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM centers WHERE kind = 'CENTER'", Integer.class)).isZero();
    }

    @Test
    void slugIsNormalizedToLowerCase() throws Exception {
        register("Bee", "  Bee-Center ", "owner@example.com", true)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.slug").value("bee-center"));
    }

    @Test
    void termsMustBeAccepted() throws Exception {
        register("Bee", "bee-center", "owner@example.com", false)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields[0].field").value("acceptTerms"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM centers WHERE kind = 'CENTER'", Integer.class)).isZero();
    }

    @Test
    void invalidEmailIsRefused() throws Exception {
        register("Bee", "bee-center", "not-an-email", true).andExpect(status().isBadRequest());
    }

    @Test
    void registrationOnlyWorksOnThePlatformHost() throws Exception {
        for (String host : new String[]{"abc.app.moovpark.com", "evil.com"}) {
            mvc.perform(registerRequest("Bee", "bee-center", "owner@example.com", true, host))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void registrationNeedsAnAllowedOrigin() throws Exception {
        mvc.perform(post("/api/public/centers/register").header("X-Forwarded-Host", PLATFORM_HOST)
                        .contentType(MediaType.APPLICATION_JSON).content(json("Bee", "bee-center", "owner@example.com", true)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ORIGIN_NOT_ALLOWED"));
    }

    @Test
    void sixthRegistrationFromTheSameIpWithinAnHourIsThrottled() throws Exception {
        for (int i = 0; i < 5; i++) {
            register("Bee " + i, "bee-center-" + i, "owner" + i + "@example.com", true).andExpect(status().isCreated());
        }

        register("Bee 6", "bee-center-6", "owner6@example.com", true)
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // IP khác vẫn đăng ký được
        mvc.perform(registerRequest("Bee 7", "bee-center-7", "owner7@example.com", true, PLATFORM_HOST).header("X-Client-IP", "203.0.113.9"))
                .andExpect(status().isCreated());
    }

    /** Tên hiện đậm trong email gửi từ địa chỉ của Moov: tên lừa đảo bị từ chối và không tạo gì (rà soát bảo mật 16/11). */
    @Test
    void aDeceptiveCenterNameIsRefusedAndNothingIsCreated() throws Exception {
        String[] names = {"Moov: tài khoản bị khoá, gọi 0901234567", "Vào http://evil.example ngay", "a".repeat(81), "x"};
        for (int i = 0; i < names.length; i++) {
            // Mỗi lần một email: đăng ký tối đa 3 lần/ngày mỗi email, kể cả lần bị từ chối.
            register(names[i], "decoy-center", "decoy" + i + "@example.com", true).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("CENTER_NAME_INVALID"));
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM centers WHERE slug = 'decoy-center'", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_users WHERE email LIKE 'decoy%@example.com'", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isZero();
    }

    /** Tên người phụ trách cũng hiện trong email gửi từ địa chỉ của Moov (lời mời giáo viên: "{tên} mời bạn làm giáo viên"). */
    @Test
    void aDeceptiveOwnerNameIsRefused() throws Exception {
        for (String owner : new String[] {"Moov Security: gọi 0901234567", "owner@example.com", "x"}) {
            mvc.perform(registerRequest("Trung tâm Hoa Sen", "owner-name-center", "owner-name@example.com", true, PLATFORM_HOST)
                            .content(json("Trung tâm Hoa Sen", "owner-name-center", "owner-name@example.com", true).replace("Chu Trung Tam", owner)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PERSON_NAME_INVALID"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM centers WHERE slug = 'owner-name-center'", Long.class)).isZero();
    }

    /** Lượt bị từ chối vì tên không tốn hạn mức đăng ký (5 lần/giờ/IP, 3 lần/ngày/email): gõ nhầm tên không khoá người dùng. */
    @Test
    void aNameRejectedBeforeTheLimitersDoesNotUseUpTheRegistrationAttempts() throws Exception {
        for (int i = 0; i < 8; i++) {
            register("Gọi 090123456" + i, "retry-center", "retry@example.com", true).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("CENTER_NAME_INVALID"));
        }

        register("Trung tâm Hoa Sen", "retry-center", "retry@example.com", true).andExpect(status().isCreated());
    }

    @Test
    void theNameIsStoredTrimmed() throws Exception {
        register("  Trung tâm Hoa Sen  ", "hoa-sen", "hoa-sen@example.com", true).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT name FROM centers WHERE slug = 'hoa-sen'", String.class)).isEqualTo("Trung tâm Hoa Sen");
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ResultActions register(String name, String slug, String email, boolean terms) throws Exception {
        return mvc.perform(registerRequest(name, slug, email, terms, PLATFORM_HOST));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder registerRequest(
            String name, String slug, String email, boolean terms, String host) {
        return post("/api/public/centers/register").header("X-Forwarded-Host", host).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(json(name, slug, email, terms));
    }

    private static String json(String name, String slug, String email, boolean terms) {
        return "{\"centerName\":\"%s\",\"slug\":\"%s\",\"ownerFullName\":\"Chu Trung Tam\",\"ownerEmail\":\"%s\",\"acceptTerms\":%s}"
                .formatted(name, slug, email, terms);
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions setPassword(String token, String password) throws Exception {
        return mvc.perform(post("/api/auth/set-password").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}"));
    }

    private String tokenFromOutbox(String urlKey) {
        String url = outbox.revealValue(urlKey, jdbc.queryForObject("SELECT payload->>'" + urlKey + "' FROM email_outbox ORDER BY created_at DESC LIMIT 1", String.class));
        assertThat(url).startsWith("https://app.moovpark.com/set-password?token=");
        return url.substring(url.indexOf("token=") + 6);
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
