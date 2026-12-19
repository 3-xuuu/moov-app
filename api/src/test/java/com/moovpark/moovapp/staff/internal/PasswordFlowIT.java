package com.moovpark.moovapp.staff.internal;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Quên mật khẩu, đặt mật khẩu bằng link, và giới hạn số lần đăng nhập. */
@SpringBootTest
@AutoConfigureMockMvc
class PasswordFlowIT {

    private static final String ORIGIN = "https://app.moovpark.com";
    private static final String EMAIL = "owner@example.com";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    com.moovpark.moovapp.notification.EmailOutbox outbox;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    StaffTokenService tokens;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM staff_tokens");
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM staff_users");
        jdbc.update("DELETE FROM rate_limits");
    }

    // ── Quên mật khẩu ─────────────────────────────────────────────────────────

    @Test
    void knownAndUnknownEmailsGetTheSameAnswer() throws Exception {
        insertStaff(EMAIL, "old-password-1", false);

        MvcResult known = forgot(EMAIL).andExpect(status().isAccepted()).andReturn();
        MvcResult unknown = forgot("ghost@example.com").andExpect(status().isAccepted()).andReturn();

        assertThat(unknown.getResponse().getContentAsString()).isEqualTo(known.getResponse().getContentAsString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE template = 'password-reset' AND to_email = ?", Integer.class, EMAIL)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isEqualTo(1);
    }

    @Test
    void disabledAccountsGetNoEmailButTheSameAnswer() throws Exception {
        insertStaff(EMAIL, "old-password-1", true);

        forgot(EMAIL).andExpect(status().isAccepted());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isZero();
    }

    @Test
    void emailIsLimitedToThreePerHourWithoutRevealingIt() throws Exception {
        insertStaff(EMAIL, "old-password-1", false);

        for (int i = 0; i < 5; i++) {
            forgot(EMAIL).andExpect(status().isAccepted());
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isEqualTo(3);
    }

    @Test
    void malformedEmailIsAValidationError() throws Exception {
        forgot("nope").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void resetLinkChangesThePasswordAndEndsEverySession() throws Exception {
        insertStaff(EMAIL, "old-password-1", false);
        MvcResult login = login(EMAIL, "old-password-1").andExpect(status().isOk()).andReturn();
        String oldRefresh = cookieValue(login, "moov_rt");
        forgot(EMAIL).andExpect(status().isAccepted());
        String token = tokenFromOutbox("resetUrl");

        setPassword(token, "brand-new-password").andExpect(status().isNoContent());

        login(EMAIL, "old-password-1").andExpect(status().isUnauthorized());
        login(EMAIL, "brand-new-password").andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").header("Origin", ORIGIN).cookie(new Cookie("moov_rt", oldRefresh)))
                .andExpect(status().isUnauthorized());
    }

    // ── Đặt mật khẩu bằng token ───────────────────────────────────────────────

    @Test
    void invalidExpiredAndForeignTokensAreRefused() throws Exception {
        UUID id = insertStaff(EMAIL, "old-password-1", false);
        String expired = tokens.issue(id, StaffTokenService.Purpose.RESET_PASSWORD);
        jdbc.update("UPDATE staff_tokens SET expires_at = now() - interval '1 second'");

        for (String token : List.of("garbage", expired, "")) {
            setPassword(token, "brand-new-password").andExpect(status().is4xxClientError());
        }
        login(EMAIL, "old-password-1").andExpect(status().isOk());
    }

    @Test
    void tokenOfADisabledAccountIsRefused() throws Exception {
        UUID id = insertStaff(EMAIL, "old-password-1", false);
        String token = tokens.issue(id, StaffTokenService.Purpose.RESET_PASSWORD);
        jdbc.update("UPDATE staff_users SET disabled_at = now()");

        setPassword(token, "brand-new-password").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
    }

    @Test
    void weakPasswordsAreRefusedAndKeepTheTokenUsable() throws Exception {
        UUID id = insertStaff(EMAIL, "old-password-1", false);
        String token = tokens.issue(id, StaffTokenService.Purpose.RESET_PASSWORD);

        setPassword(token, "short").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        setPassword(token, "x".repeat(65)).andExpect(status().isBadRequest());

        setPassword(token, "long-enough-password").andExpect(status().isNoContent());
    }

    @Test
    void twoRequestsWithTheSameTokenOnlyOneWins() throws Exception {
        UUID id = insertStaff(EMAIL, "old-password-1", false);
        String token = tokens.issue(id, StaffTokenService.Purpose.RESET_PASSWORD);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String password = "password-number-" + i;
            futures.add(pool.submit(() -> {
                start.await();
                return setPassword(token, password).andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get());
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(204, 400, 400, 400);
    }

    // ── Giới hạn đăng nhập ────────────────────────────────────────────────────

    @Test
    void eleventhLoginAttemptForOneEmailIsBlockedEvenWithTheRightPassword() throws Exception {
        insertStaff(EMAIL, "right-password-1", false);

        for (int i = 0; i < 10; i++) {
            login(EMAIL, "wrong-" + i).andExpect(status().isUnauthorized());
        }

        login(EMAIL, "right-password-1").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // email khác cùng IP vẫn đăng nhập được: chỉ bị chặn theo email
        insertStaff("other@example.com", "other-password-1", false);
        login("other@example.com", "other-password-1").andExpect(status().isOk());
    }

    @Test
    void loginAttemptsAreCountedCaseInsensitively() throws Exception {
        insertStaff(EMAIL, "right-password-1", false);

        for (int i = 0; i < 10; i++) {
            login(i % 2 == 0 ? EMAIL : "OWNER@Example.com ", "wrong").andExpect(status().isUnauthorized());
        }

        login(EMAIL, "right-password-1").andExpect(status().isTooManyRequests());
    }

    @Test
    void theLoginLimitFollowsTheMoovAdminSetting() throws Exception {
        insertStaff(EMAIL, "right-password-1", false);
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'auth.login_per_email'");
        try {
            for (int i = 0; i < 3; i++) {
                login(EMAIL, "wrong-" + i).andExpect(status().isUnauthorized());
            }
            login(EMAIL, "right-password-1").andExpect(status().isTooManyRequests());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'auth.login_per_email'");
        }
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ResultActions forgot(String email) throws Exception {
        return mvc.perform(post("/api/auth/forgot-password").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"));
    }

    private ResultActions setPassword(String token, String password) throws Exception {
        return mvc.perform(post("/api/auth/set-password").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private String tokenFromOutbox(String urlKey) {
        String url = outbox.revealValue(urlKey, jdbc.queryForObject("SELECT payload->>'" + urlKey + "' FROM email_outbox ORDER BY created_at DESC LIMIT 1", String.class));
        return url.substring(url.indexOf("token=") + 6);
    }

    private static String cookieValue(MvcResult result, String name) {
        String header = result.getResponse().getHeaders("Set-Cookie").stream().filter(h -> h.startsWith(name + "=")).findFirst().orElseThrow();
        return header.substring(name.length() + 1, header.indexOf(';'));
    }

    private UUID insertStaff(String email, String password, boolean disabled) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO staff_users (id, email, password_hash, full_name, locale, email_verified_at, disabled_at)
                        VALUES (?, ?, ?, 'Test Owner', 'vi', now(), CASE WHEN ? THEN now() END)""",
                id, email, encoder.encode(password), disabled);
        return id;
    }
}
