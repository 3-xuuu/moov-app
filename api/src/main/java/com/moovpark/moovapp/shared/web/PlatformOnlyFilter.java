package com.moovpark.moovapp.shared.web;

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

/**
 * Khu Moov admin chỉ phục vụ ở trang Moov ({@code app.moovpark.com}), không bao giờ ở subdomain của trung tâm. Cookie đăng
 * nhập dùng chung cả tên miền, nên một Moov admin mở trung tâm lạ thì script của trung tâm đó đọc được {@code /api/moov-admin/*}
 * bằng request cùng origin. Chặn theo host cắt đường đó cho cả GET lẫn ghi.
 */
@Component
public class PlatformOnlyFilter extends OncePerRequestFilter {

    private static final String PREFIX = "/api/moov-admin/";

    private final TenantResolver resolver;
    private final ProblemResponseWriter problems;

    public PlatformOnlyFilter(TenantResolver resolver, ProblemResponseWriter problems) {
        this.resolver = resolver;
        this.problems = problems;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !(path.startsWith(PREFIX) || path.equals("/api/moov-admin"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (resolver.resolve(request.getServerName()) instanceof Tenant.Center) {
            problems.write(response, HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy.");
            return;
        }
        chain.doFilter(request, response);
    }
}
