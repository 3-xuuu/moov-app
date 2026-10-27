package com.moovpark.moovapp.staff.internal;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;

/**
 * Lấy access token từ cookie {@code moov_at}. Bỏ qua đường dẫn công khai: nếu không, cookie hết hạn còn sót lại
 * làm chính request đăng nhập bị 401 (Spring Security xác thực token trước, dù đường dẫn cho phép mọi người).
 */
@Component
class CookieBearerTokenResolver implements BearerTokenResolver {

    private final AuthCookies cookies;
    private final RequestMatcher publicPaths;

    CookieBearerTokenResolver(AuthCookies cookies) {
        this.cookies = cookies;
        this.publicPaths = SecurityConfig.publicPaths();
    }

    @Override
    public String resolve(HttpServletRequest request) {
        if (publicPaths.matches(request)) {
            return null;
        }
        return cookies.read(request, AuthCookies.ACCESS).orElse(null);
    }
}
