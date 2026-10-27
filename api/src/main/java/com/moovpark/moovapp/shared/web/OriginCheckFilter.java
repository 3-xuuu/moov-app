package com.moovpark.moovapp.shared.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.MoovAppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Chống CSRF (plan mục 4.5): cookie đăng nhập đặt trên {@code .app.moovpark.com} với {@code SameSite=Lax},
 * và request đổi dữ liệu (POST, PUT, PATCH, DELETE) phải có {@code Origin} thuộc {@code app.moovpark.com}
 * hoặc {@code *.app.moovpark.com}. Thiếu hoặc sai thì 403 {@code ORIGIN_NOT_ALLOWED}.
 *
 * <p>Trình duyệt luôn gửi {@code Origin} với các method này. Webhook của cổng thanh toán (VNPAY IPN)
 * không phải trình duyệt: khi làm tới, thêm đường dẫn của nó vào {@link #EXEMPT_PREFIXES}.</p>
 */
@Component
public class OriginCheckFilter extends OncePerRequestFilter {

    private static final Set<String> UNSAFE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    // Rỗng. Mỗi dòng thêm vào là một chỗ hở CSRF: chỉ thêm cho endpoint có chữ ký riêng.
    private static final Set<String> EXEMPT_PREFIXES = Set.of();

    private final String appDomain;
    private final ObjectMapper objectMapper;

    public OriginCheckFilter(MoovAppProperties properties, ObjectMapper objectMapper) {
        this.appDomain = properties.appDomain().toLowerCase(Locale.ROOT);
        this.objectMapper = objectMapper;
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
        if (isAllowed(request.getHeader("Origin"))) {
            chain.doFilter(request, response);
            return;
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Origin không được phép.");
        problem.setProperty("code", "ORIGIN_NOT_ALLOWED");
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    private boolean isAllowed(String origin) {
        if (origin == null || origin.isBlank()) {
            return false;
        }
        try {
            String host = URI.create(origin).getHost();
            if (host == null) {
                return false;
            }
            String h = host.toLowerCase(Locale.ROOT);
            return h.equals(appDomain) || h.endsWith("." + appDomain);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
