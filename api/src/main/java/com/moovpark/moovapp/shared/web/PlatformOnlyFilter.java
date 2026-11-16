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
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;

/**
 * Khu Moov admin chỉ phục vụ ở trang Moov ({@code app.moovpark.com}), không bao giờ ở subdomain của trung tâm. Cookie đăng
 * nhập dùng chung cả tên miền, nên một Moov admin mở trung tâm lạ thì script của trung tâm đó đọc được {@code /api/moov-admin/*}
 * bằng request cùng origin. Chặn theo host cắt đường đó cho cả GET lẫn ghi.
 */
@Component
public class PlatformOnlyFilter extends OncePerRequestFilter {

    private static final String PREFIX = "/api/moov-admin/";
    // Giải mã giống servlet container (và Spring MVC, Spring Security): mọi chỗ khác khớp đường dẫn ĐÃ giải mã.
    private static final UrlPathHelper PATHS = new UrlPathHelper();

    private final TenantResolver resolver;
    private final ProblemResponseWriter problems;

    public PlatformOnlyFilter(TenantResolver resolver, ProblemResponseWriter problems) {
        this.resolver = resolver;
        this.problems = problems;
    }

    /**
     * Xét CẢ đường dẫn thô lẫn đường dẫn đã giải mã. Chỉ so chuỗi thô thì "/api/moov%2Dadmin/..." lọt qua (Tomcat giải mã
     * "%2D" thành "-" rồi đưa tới controller của Moov admin); xét cả hai thì không còn dạng viết nào tới được controller
     * mà không bị chặn theo host.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !(isMoovAdmin(request.getRequestURI()) || isMoovAdmin(PATHS.getPathWithinApplication(request)));
    }

    private static boolean isMoovAdmin(String path) {
        return path.startsWith(PREFIX) || path.equals("/api/moov-admin");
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
