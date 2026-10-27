package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.shared.MoovAppProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Cookie đăng nhập nhân sự (plan mục 4.5). HttpOnly: JS không đọc được token. Domain là tên miền gốc, nên đăng nhập ở
 * {@code app.moovpark.com} dùng được ở {@code <slug>.app.moovpark.com/admin}. SameSite=Lax cùng {@code OriginCheckFilter}
 * chống CSRF.
 */
@Component
class AuthCookies {

    static final String ACCESS = "moov_at";
    static final String REFRESH = "moov_rt";

    /** Refresh cookie chỉ đi kèm request tới /api/auth, không theo mọi request. */
    static final String REFRESH_PATH = "/api/auth";

    private final StaffAuthProperties auth;
    private final String domain;

    AuthCookies(StaffAuthProperties auth, MoovAppProperties app) {
        this.auth = auth;
        this.domain = app.appDomain();
    }

    void write(HttpServletResponse response, String accessToken, String refreshToken) {
        add(response, build(ACCESS, accessToken, "/", auth.accessTtl()));
        add(response, build(REFRESH, refreshToken, REFRESH_PATH, auth.refreshTtl()));
    }

    void clear(HttpServletResponse response) {
        add(response, build(ACCESS, "", "/", Duration.ZERO));
        add(response, build(REFRESH, "", REFRESH_PATH, Duration.ZERO));
    }

    Optional<String> read(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (cookie.getName().equals(name) && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }

    private ResponseCookie build(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(auth.cookieSecure())
                .sameSite("Lax")
                .domain(domain)
                .path(path)
                .maxAge(maxAge)
                .build();
    }

    private static void add(HttpServletResponse response, ResponseCookie cookie) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
