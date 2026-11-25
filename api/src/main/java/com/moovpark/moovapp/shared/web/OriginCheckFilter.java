package com.moovpark.moovapp.shared.web;

import com.moovpark.moovapp.shared.MoovAppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Chống CSRF (plan mục 4.5): cookie đăng nhập đặt trên {@code .app.moovpark.com} với {@code SameSite=Lax},
 * và request đổi dữ liệu (POST, PUT, PATCH, DELETE) phải có {@code Origin} là trang Moov ({@code app.moovpark.com}) hoặc
 * chính host đang nhận request. Thiếu hoặc sai thì 403 {@code ORIGIN_NOT_ALLOWED}.
 *
 * <p>Không tin mọi {@code *.app.moovpark.com}: ai cũng đăng ký được trung tâm và có subdomain riêng, nên script chạy trên
 * subdomain A (XSS, nội dung do người dùng) cùng site với cookie và gọi được sang trung tâm B hay trang Moov. Origin của
 * nó là A, không khớp host nhận request, nên bị chặn.</p>
 *
 * <p>Trình duyệt luôn gửi {@code Origin} với các method này. Webhook của cổng thanh toán (VNPAY IPN)
 * không phải trình duyệt: khi làm tới, thêm đường dẫn của nó vào {@link #EXEMPT_PREFIXES}.</p>
 */
@Component
public class OriginCheckFilter extends OncePerRequestFilter {

    private static final Set<String> UNSAFE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    // Rỗng. Mỗi dòng thêm vào là một chỗ hở CSRF: chỉ thêm cho endpoint có chữ ký riêng.
    private static final Set<String> EXEMPT_PREFIXES = Set.of("/api/public/payments/paypal/webhook");

    private final String appDomain;
    private final ProblemResponseWriter problems;

    public OriginCheckFilter(MoovAppProperties properties, ProblemResponseWriter problems) {
        this.appDomain = properties.appDomain().toLowerCase(Locale.ROOT);
        this.problems = problems;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!UNSAFE_METHODS.contains(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI();
        return EXEMPT_PREFIXES.stream().anyMatch(path::startsWith);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isAllowed(request.getHeader("Origin"), request.getServerName())) {
            chain.doFilter(request, response);
            return;
        }
        problems.write(response, HttpStatus.FORBIDDEN, "ORIGIN_NOT_ALLOWED", "Origin không được phép.");
    }

    /** @param requestHost host nhận request (đã qua X-Forwarded-Host, không cổng) */
    private boolean isAllowed(String origin, String requestHost) {
        if (origin == null || origin.isBlank()) {
            return false;
        }
        try {
            String host = URI.create(origin).getHost();
            if (host == null) {
                return false;
            }
            String h = host.toLowerCase(Locale.ROOT);
            return h.equals(appDomain) || (requestHost != null && h.equals(requestHost.toLowerCase(Locale.ROOT)) && h.endsWith("." + appDomain));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
