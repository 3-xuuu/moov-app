package com.moovpark.moovapp.staff.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Cấu hình đăng nhập nhân sự (khoá {@code moovapp.auth}).
 *
 * @param jwtSecret    khoá ký JWT (HS256), biến {@code MOOV_JWT_SECRET}. Thiếu hoặc ngắn thì api không khởi động:
 *                     khoá yếu hoặc trống là lỗ hổng, không nên chạy tiếp rồi mới phát hiện.
 * @param cookieSecure cookie chỉ gửi qua https. Chỉ tắt ở dev (http://app.localhost).
 * @param accessTtl    hạn access token (plan mục 4.5: 15 phút)
 * @param refreshTtl   hạn refresh token
 */
@ConfigurationProperties(prefix = "moovapp.auth")
public record StaffAuthProperties(
        String jwtSecret,
        @DefaultValue("true") boolean cookieSecure,
        @DefaultValue("15m") Duration accessTtl,
        @DefaultValue("30d") Duration refreshTtl) {

    public StaffAuthProperties {
        if (jwtSecret == null || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "moovapp.auth.jwt-secret (biến MOOV_JWT_SECRET) phải dài ít nhất 32 byte. Sinh bằng: openssl rand -base64 48");
        }
    }
}
