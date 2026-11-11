package com.moovpark.moovapp.shared;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Chặn api khởi động với cấu hình dev ngoài profile {@code dev}. Khoá dev nằm trong git (application-dev.yml): ai có repo
 * đều giả mạo được token Moov admin và giải mã được SĐT, email học sinh nếu prod lỡ dùng chúng. Hai bản gửi {@code log} in
 * OTP, SĐT, link đặt mật khẩu và token ra log.
 *
 * <p>Kiểm tra theo giá trị chứ không theo profile {@code test}: test không đặt profile và dùng khoá riêng ("test-only").
 * Khoá dev đều chứa chuỗi {@code dev-only}.</p>
 *
 * <p>Lối thoát duy nhất: {@code moovapp.allow-log-senders=true} (biến {@code MOOVAPP_ALLOW_LOG_SENDERS}) cho VM load test
 * tạm, nơi không có người dùng thật (plan mục 7.4). Không bật ở prod.</p>
 */
@Component
class ProductionConfigGuard {

    private static final String DEV_MARKER = "dev-only";

    private final Environment env;

    ProductionConfigGuard(Environment env) {
        this.env = env;
    }

    @PostConstruct
    void check() {
        List<String> problems = problems();
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Cấu hình dev không được dùng ngoài profile dev: " + String.join("; ", problems));
        }
    }

    List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (env.acceptsProfiles(Profiles.of("dev"))) {
            return problems;
        }
        if (value("moovapp.auth.jwt-secret").contains(DEV_MARKER)) {
            problems.add("MOOV_JWT_SECRET đang là khoá dev công khai trong git");
        }
        if (value("moovapp.vnpay.hash-secret").contains(DEV_MARKER)) {
            problems.add("VNPAY_HASH_SECRET đang là khoá dev: ai có repo cũng ký được IPN \"đã thanh toán\" giả");
        }
        if (!value("moovapp.vnpay.tmn-code").isEmpty() || !value("moovapp.vnpay.hash-secret").isEmpty()) {
            // Nạp tiền đã bật: lớp chặn IP của IPN phải thật. Tắt nó hay để trống danh sách là mở cửa cho IPN từ mọi nơi
            // (chỉ còn chữ ký), hoặc chặn hết IPN thật.
            if (!env.getProperty("moovapp.vnpay.ipn-ip-enforce", Boolean.class, true)) {
                problems.add("VNPAY_IPN_IP_ENFORCE=false tắt lớp chặn IP của IPN VNPAY");
            } else if (value("moovapp.vnpay.ipn-allowed-ips").isEmpty()) {
                problems.add("VNPAY_IPN_ALLOWED_IPS đang trống nên mọi IPN VNPAY sẽ bị chặn");
            }
        }
        if (decodedBase64(value("moovapp.pii.key")).contains(DEV_MARKER)) {
            problems.add("MOOV_PII_KEY đang là khoá dev công khai trong git");
        }
        if (!env.getProperty("moovapp.allow-log-senders", Boolean.class, false)) {
            if ("log".equals(value("moovapp.otp.sender"))) {
                problems.add("moovapp.otp.sender=log sẽ in OTP và SĐT học sinh ra log");
            }
            if ("log".equals(value("moovapp.email.sender"))) {
                problems.add("moovapp.email.sender=log sẽ in link đặt mật khẩu và token ra log");
            }
        }
        return problems;
    }

    private String value(String key) {
        String v = env.getProperty(key);
        return v == null ? "" : v.trim();
    }

    private static String decodedBase64(String text) {
        try {
            return new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
