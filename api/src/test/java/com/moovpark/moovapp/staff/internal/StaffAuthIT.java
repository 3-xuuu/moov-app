package com.moovpark.moovapp.staff.internal;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Đăng nhập nhân sự qua stack thật: Spring Security + OriginCheckFilter + Postgres thật. */
@SpringBootTest
@AutoConfigureMockMvc
class StaffAuthIT {

    private static final String ORIGIN = "https://app.moovpark.com";
    private static final String EMAIL = "owner@example.com";
    private static final String PASSWORD = "correct horse battery";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Value("${moovapp.auth.jwt-secret}")
    String jwtSecret;

    @BeforeEach
    void cleanDb() {
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM staff_tokens");
        jdbc.update("DELETE FROM staff_users");
        jdbc.update("DELETE FROM rate_limits");
    }

    // ── Đăng nhập ─────────────────────────────────────────────────────────────

    @Test
    void loginSetsHttpOnlyCookiesAndReturnsProfileWithoutSecrets() throws Exception {
        UUID id = insertStaff(EMAIL, PASSWORD, true, false);

        MvcResult result = login(EMAIL, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();

        assertThat(setCookie(result, "moov_at")).contains("HttpOnly", "SameSite=Lax", "Domain=app.moovpark.com", "Path=/;");
        assertThat(setCookie(result, "moov_rt")).contains("HttpOnly", "SameSite=Lax", "Path=/api/auth");
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PASSWORD);
    }

    @Test
    void emailIsTrimmedAndCaseInsensitive() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);

        login("  Owner@Example.COM ", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordUnknownEmailAndNoPasswordAreIndistinguishable() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        jdbc.update("INSERT INTO staff_users (email, password_hash, full_name) VALUES ('invited@example.com', NULL, 'Invited')");

        String wrongPassword = login(EMAIL, "nope").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS")).andReturn().getResponse().getContentAsString();
        String unknownEmail = login("ghost@example.com", "nope").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS")).andReturn().getResponse().getContentAsString();
        login("invited@example.com", "anything").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        assertThat(unknownEmail).isEqualTo(wrongPassword);
    }

    @Test
    void unverifiedAndDisabledAccountsAreRefusedAfterThePasswordIsChecked() throws Exception {
        insertStaff("unverified@example.com", PASSWORD, false, false);
        insertStaff("disabled@example.com", PASSWORD, true, true);

        login("unverified@example.com", PASSWORD).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
        login("disabled@example.com", PASSWORD).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        login("disabled@example.com", "wrong").andExpect(status().isUnauthorized());
    }

    @Test
    void blankFieldsAreAValidationError() throws Exception {
        login("", "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void loginWithoutOriginIsRejected() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORIGIN_NOT_ALLOWED"));
    }

    // ── Truy cập ──────────────────────────────────────────────────────────────

    @Test
    void protectedEndpointNeedsAValidAccessCookie() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        Tokens tokens = loginTokens();

        mvc.perform(get("/api/auth/me").cookie(new Cookie("moov_at", tokens.access)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(EMAIL));
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/anything-else")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/health")).andExpect(status().isOk());
    }

    @Test
    void forgedExpiredAndWrongTypeTokensAreRejected() throws Exception {
        UUID id = insertStaff(EMAIL, PASSWORD, true, false);

        for (String token : List.of(
                "garbage",
                jwt("a-different-secret-a-different-secret-1234", id, "staff", Instant.now().plusSeconds(600)),
                jwt(jwtSecret, id, "staff", Instant.now().minusSeconds(60)),
                jwt(jwtSecret, id, "student", Instant.now().plusSeconds(600)))) {
            mvc.perform(get("/api/auth/me").cookie(new Cookie("moov_at", token)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
    }

    @Test
    void staleAccessCookieDoesNotBlockLogin() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);

        mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).cookie(new Cookie("moov_at", "expired-garbage"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    // ── Refresh ───────────────────────────────────────────────────────────────

    @Test
    void refreshRotatesTheTokenAndTheOldOneStopsWorking() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        Tokens first = loginTokens();

        MvcResult refreshed = refresh(first.refresh).andExpect(status().isOk()).andReturn();
        String second = cookieValue(refreshed, "moov_rt");

        assertThat(second).isNotEqualTo(first.refresh);
        refresh(second).andExpect(status().isOk());
        // token đầu đã dùng, vừa mới đây: bị từ chối nhưng chưa bị coi là trộm
        refresh(first.refresh).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_TOKEN_INVALID"));
    }

    @Test
    void reusingAnOldTokenAfterTheGraceWindowRevokesTheWholeFamily() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        Tokens first = loginTokens();
        String second = cookieValue(refresh(first.refresh).andReturn(), "moov_rt");
        jdbc.update("UPDATE refresh_tokens SET used_at = now() - interval '1 minute' WHERE used_at IS NOT NULL");

        refresh(first.refresh).andExpect(status().isUnauthorized());

        refresh(second).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL", Integer.class)).isZero();
    }

    @Test
    void twoRefreshesWithTheSameTokenOnlyOneWins() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        Tokens tokens = loginTokens();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<MvcResult>> futures = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Callable<MvcResult> call = () -> {
                start.await();
                return refresh(tokens.refresh).andReturn();
            };
            futures.add(pool.submit(call));
        }
        start.countDown();

        List<Integer> statuses = new ArrayList<>();
        MvcResult winner = null;
        for (Future<MvcResult> f : futures) {
            MvcResult r = f.get();
            statuses.add(r.getResponse().getStatus());
            if (r.getResponse().getStatus() == 200) {
                winner = r;
            }
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(200, 401, 401, 401);
        // trong thời gian ân hạn các request thua không bị coi là trộm: token của người thắng vẫn dùng được
        refresh(cookieValue(winner, "moov_rt")).andExpect(status().isOk());
    }

    @Test
    void expiredRefreshTokenIsRefused() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        Tokens tokens = loginTokens();
        jdbc.update("UPDATE refresh_tokens SET expires_at = now() - interval '1 second'");

        refresh(tokens.refresh).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshWithoutCookieIsRefused() throws Exception {
        mvc.perform(post("/api/auth/refresh").header("Origin", ORIGIN))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_TOKEN_INVALID"));
    }

    @Test
    void accountDisabledAfterLoginCannotRefresh() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        Tokens tokens = loginTokens();
        jdbc.update("UPDATE staff_users SET disabled_at = now()");

        MvcResult result = refresh(tokens.refresh).andExpect(status().isUnauthorized()).andReturn();

        assertThat(result.getResponse().getHeaders("Set-Cookie")).anySatisfy(h -> assertThat(h).contains("Max-Age=0"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL AND used_at IS NULL", Integer.class)).isZero();
    }

    // ── Đăng xuất ─────────────────────────────────────────────────────────────

    @Test
    void logoutRevokesTheSessionAndClearsCookies() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        Tokens tokens = loginTokens();

        MvcResult result = mvc.perform(post("/api/auth/logout").header("Origin", ORIGIN).cookie(new Cookie("moov_rt", tokens.refresh)))
                .andExpect(status().isNoContent()).andReturn();

        assertThat(result.getResponse().getHeaders("Set-Cookie")).hasSize(2).allSatisfy(h -> assertThat(h).contains("Max-Age=0"));
        refresh(tokens.refresh).andExpect(status().isUnauthorized());
    }

    @Test
    void anAccessTokenStopsWorkingTheMomentItsSessionIsRevoked() throws Exception {
        insertStaff(EMAIL, PASSWORD, true, false);
        Tokens tokens = loginTokens();
        mvc.perform(get("/api/auth/me").cookie(new Cookie("moov_at", tokens.access))).andExpect(status().isOk());

        mvc.perform(post("/api/auth/logout").header("Origin", ORIGIN).cookie(new Cookie("moov_rt", tokens.refresh)))
                .andExpect(status().isNoContent());

        // Access token còn hạn 15 phút nhưng phiên đã bị thu hồi: kẻ có bản sao cookie cũng không dùng được nữa.
        mvc.perform(get("/api/auth/me").cookie(new Cookie("moov_at", tokens.access))).andExpect(status().isUnauthorized());
    }

    @Test
    void anAccessTokenWithoutASessionClaimIsRefused() throws Exception {
        UUID id = insertStaff(EMAIL, PASSWORD, true, false);
        String noSid = jwt(jwtSecret, id, "staff", Instant.now().plusSeconds(600));

        mvc.perform(get("/api/auth/me").cookie(new Cookie("moov_at", noSid))).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutWithoutASessionIsHarmless() throws Exception {
        mvc.perform(post("/api/auth/logout").header("Origin", ORIGIN)).andExpect(status().isNoContent());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private record Tokens(String access, String refresh) {
    }

    private Tokens loginTokens() throws Exception {
        MvcResult result = login(EMAIL, PASSWORD).andExpect(status().isOk()).andReturn();
        return new Tokens(cookieValue(result, "moov_at"), cookieValue(result, "moov_rt"));
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private org.springframework.test.web.servlet.ResultActions refresh(String refreshToken) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/auth/refresh").header("Origin", ORIGIN).cookie(new Cookie("moov_rt", refreshToken));
        return mvc.perform(request);
    }

    private static String setCookie(MvcResult result, String name) {
        return result.getResponse().getHeaders("Set-Cookie").stream().filter(h -> h.startsWith(name + "=")).findFirst().orElseThrow();
    }

    private static String cookieValue(MvcResult result, String name) {
        String header = setCookie(result, name);
        return header.substring(name.length() + 1, header.indexOf(';'));
    }

    private UUID insertStaff(String email, String password, boolean verified, boolean disabled) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO staff_users (id, email, password_hash, full_name, email_verified_at, disabled_at)
                        VALUES (?, ?, ?, 'Test Owner', CASE WHEN ? THEN now() END, CASE WHEN ? THEN now() END)""",
                id, email, encoder.encode(password), verified, disabled);
        return id;
    }

    private static String jwt(String secret, UUID subject, String type, Instant expiresAt) {
        var key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        var claims = JwtClaimsSet.builder().subject(subject.toString()).claim("typ", type)
                .issuedAt(Instant.now().minusSeconds(3600)).expiresAt(expiresAt).build();
        return new NimbusJwtEncoder(new ImmutableSecret<>(key))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
