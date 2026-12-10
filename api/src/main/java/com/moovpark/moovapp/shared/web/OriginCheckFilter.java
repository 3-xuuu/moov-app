package com.moovpark.moovapp.shared.web;

import com.moovpark.moovapp.shared.MoovAppProperties;
import com.moovpark.moovapp.shared.tenant.Tenant;
import com.moovpark.moovapp.shared.tenant.TenantResolver;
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
 * <p>Tên miền riêng của trung tâm (C5) cũng được khi đã xác minh: app học sinh chạy trên đó và gọi api cùng origin. Cookie học sinh trên host riêng không có {@code Domain}
 * (xem {@code StudentCookies}), nên không dùng chung được sang host khác.</p>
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
    private static final Set<String> EXEMPT_PREFIXES = Set.of("/api/public/payments/paypal/webhook",
            // Webhook Stripe của cổng riêng trung tâm (K10): server gọi server, không có Origin; chữ ký bằng signing secret của trung tâm trong đường dẫn.
            "/api/public/payments/stripe/webhook/",
            // Webhook SePay và Casso (K11): server gọi server, không có Origin; xác thực bằng khoá của trung tâm tìm từ mã kết nối trong đường dẫn.
            "/api/public/payments/bank-feed/");

    private final String appDomain;
    private final ProblemResponseWriter problems;
    private final TenantResolver resolver;

    public OriginCheckFilter(MoovAppProperties properties, ProblemResponseWriter problems, TenantResolver resolver) {
        this.appDomain = properties.appDomain().toLowerCase(Locale.ROOT);
        this.problems = problems;
        this.resolver = resolver;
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
            if (h.equals(appDomain)) {
                return true;
            }
            // Chính host đang nhận request, miễn là host của một trung tâm: subdomain, hoặc tên miền riêng ĐÃ XÁC MINH (C5). Host lạ tự trỏ DNS về VM không qua được dù tự đặt Origin cho khớp.
            return requestHost != null && h.equals(requestHost.toLowerCase(Locale.ROOT)) && resolver.resolve(h) instanceof Tenant.Center;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
