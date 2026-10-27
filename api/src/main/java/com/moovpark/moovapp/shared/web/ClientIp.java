package com.moovpark.moovapp.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * IP của người dùng thật. Sau Caddy, {@code getRemoteAddr()} là IP của Caddy, và Spring đã ẩn {@code X-Forwarded-For}
 * (ForwardedHeaderFilter). Caddy vì vậy ghi đè header {@code X-Client-IP} (infra/Caddyfile). Tin header này được vì
 * container api không mở cổng ra ngoài, chỉ Caddy tới được. Dev không qua Caddy thì dùng {@code getRemoteAddr()}.
 */
@Component
public class ClientIp {

    static final String HEADER = "X-Client-IP";

    private static final Pattern IP_LIKE = Pattern.compile("[0-9a-fA-F:.]{3,45}");

    public String of(HttpServletRequest request) {
        String header = request.getHeader(HEADER);
        if (header != null && IP_LIKE.matcher(header.trim()).matches()) {
            return header.trim();
        }
        return request.getRemoteAddr();
    }
}
