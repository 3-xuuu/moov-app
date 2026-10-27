package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.shared.MoovAppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class AuthCookiesTest {

    private static AuthCookies cookies(boolean secure) {
        return new AuthCookies(
                new StaffAuthProperties("0123456789012345678901234567890123456789", secure, Duration.ofMinutes(15), Duration.ofDays(30)),
                new MoovAppProperties("app.moovpark.com"));
    }

    @Test
    void prodCookiesAreSecureHttpOnlyLaxOnTheAppDomain() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        cookies(true).write(response, "access", "refresh");

        assertThat(response.getHeaders("Set-Cookie")).hasSize(2).allSatisfy(header ->
                assertThat(header).contains("HttpOnly", "Secure", "SameSite=Lax", "Domain=app.moovpark.com"));
    }

    @Test
    void refreshCookieIsOnlySentToAuthPaths() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        cookies(true).write(response, "access", "refresh");

        assertThat(response.getHeaders("Set-Cookie"))
                .anySatisfy(h -> assertThat(h).startsWith("moov_at=access").contains("Path=/;"))
                .anySatisfy(h -> assertThat(h).startsWith("moov_rt=refresh").contains("Path=/api/auth"));
    }

    @Test
    void clearExpiresBothCookies() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        cookies(true).clear(response);

        assertThat(response.getHeaders("Set-Cookie")).hasSize(2).allSatisfy(h -> assertThat(h).contains("Max-Age=0"));
    }

    @Test
    void shortJwtSecretIsRejectedAtStartup() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> new StaffAuthProperties("too-short", true, Duration.ofMinutes(15), Duration.ofDays(30)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MOOV_JWT_SECRET");
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> new StaffAuthProperties("", true, Duration.ofMinutes(15), Duration.ofDays(30)))
                .isInstanceOf(IllegalStateException.class);
    }
}
