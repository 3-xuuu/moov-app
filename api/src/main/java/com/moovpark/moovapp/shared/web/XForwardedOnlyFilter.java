package com.moovpark.moovapp.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.ForwardedHeaderFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * {@link ForwardedHeaderFilter} chỉ tin {@code X-Forwarded-*} (do Caddy đặt), bỏ qua header {@code Forwarded} (RFC 7239).
 *
 * <p>Spring ưu tiên {@code Forwarded} hơn {@code X-Forwarded-Host}, mà Caddy chỉ ghi đè {@code X-Forwarded-*} và
 * {@code X-Client-IP}: một script ở subdomain trung tâm gửi {@code Forwarded: host=app.moovpark.com} thì api coi request là
 * của trang Moov, vượt qua {@code PlatformOnlyFilter} (đã tái hiện trên Tomcat thật). Caddy cũng xoá {@code Forwarded}
 * (infra/Caddyfile); lớp này giữ cho api an toàn dù ai đứng trước nó.</p>
 */
public class XForwardedOnlyFilter extends ForwardedHeaderFilter {

    private static final String IGNORED = "Forwarded";

    /**
     * Đường dẫn nội bộ ({@code /internal/...}, câu hỏi `ask` của Caddy) KHÔNG qua bộ lọc này: bộ lọc xoá header {@code X-Forwarded-*} và thay địa chỉ nguồn bằng {@code X-Forwarded-For}, mà
     * {@code DomainAskController} cần thấy ĐÚNG địa chỉ socket và các header đó để biết request có đi qua reverse proxy không.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        super.doFilterInternal(new WithoutForwarded(request), response, chain);
    }

    private static final class WithoutForwarded extends HttpServletRequestWrapper {

        WithoutForwarded(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getHeader(String name) {
            return IGNORED.equalsIgnoreCase(name) ? null : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return IGNORED.equalsIgnoreCase(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            List<String> names = Collections.list(super.getHeaderNames());
            names.removeIf(IGNORED::equalsIgnoreCase);
            return Collections.enumeration(names);
        }
    }
}
