package com.moovpark.moovapp.student.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Cấu hình đăng nhập học sinh (khoá {@code moovapp.student-auth}). Các con số OTP theo plan mục 4.5.
 *
 * @param jwtSecret      cùng khoá với nhân sự (MOOV_JWT_SECRET); thiếu hoặc ngắn thì api không khởi động
 * @param cookieSecure   cookie chỉ gửi qua https; chỉ tắt ở dev
 * @param accessTtl      hạn access token: 5 phút (nhân sự 15 phút). Token học sinh không gắn với phiên nên không chết ngay khi đăng xuất hay
 *                       bị khoá; hạn ngắn thu hẹp cửa sổ đó (rà soát bảo mật 16/11). Web tự làm mới khi gặp 401
 * @param refreshTtl     hạn phiên. Dài hơn nhân sự: gửi OTP qua Zalo tốn tiền, và trẻ em không nên bị bắt nhập lại mỗi tháng
 * @param termsVersion   phiên bản Điều khoản và Chính sách bảo mật học sinh đồng ý khi kích hoạt mã (plan mục 3: luật sư duyệt)
 * @param otpTtl         OTP hết hạn sau 5 phút
 * @param otpMaxAttempts nhập sai tối đa 5 lần mỗi OTP
 * @param otpResend      gửi lại OTP sau 60 giây
 * @param otpPerTargetPerDay số OTP gửi tới một SĐT hoặc email mỗi ngày
 * @param otpPerIpPerDay     số OTP gửi từ một IP mỗi ngày
 * @param otpVerifyPerIpPerQuarterHour số lần thử OTP từ một IP trong 15 phút, ngoài giới hạn 5 lần của từng OTP. Chỉ nâng ở VM
 *                           load test (một máy dựng hàng trăm học sinh); prod giữ mặc định
 */
@ConfigurationProperties(prefix = "moovapp.student-auth")
public record StudentProperties(
        String jwtSecret,
        @DefaultValue("true") boolean cookieSecure,
        @DefaultValue("5m") Duration accessTtl,
        @DefaultValue("90d") Duration refreshTtl,
        @DefaultValue("draft-1") String termsVersion,
        @DefaultValue("5m") Duration otpTtl,
        @DefaultValue("5") int otpMaxAttempts,
        @DefaultValue("60s") Duration otpResend,
        @DefaultValue("5") int otpPerTargetPerDay,
        @DefaultValue("30") int otpPerIpPerDay,
        @DefaultValue("30") int otpVerifyPerIpPerQuarterHour) {

    public StudentProperties {
        if (jwtSecret == null || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "moovapp.student-auth.jwt-secret (biến MOOV_JWT_SECRET) phải dài ít nhất 32 byte. Sinh bằng: openssl rand -base64 48");
        }
    }
}
