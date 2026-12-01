package com.moovpark.moovapp.shared;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * Chặn api khởi động với cấu hình dev ngoài profile {@code dev}. Khoá dev nằm trong git (application-dev.yml): ai có repo
 * đều giả mạo được token Moov admin và giải mã được SĐT, email học sinh nếu prod lỡ dùng chúng. Bản gửi email {@code log} in
 * OTP, link đặt mật khẩu và token ra log.
 *
 * <p>Kiểm tra theo giá trị chứ không theo profile {@code test}: test không đặt profile và dùng khoá riêng ("test-only").
 * Khoá dev đều chứa chuỗi {@code dev-only}.</p>
 *
 * <p>Lối thoát duy nhất: {@code moovapp.allow-log-senders=true} (biến {@code MOOVAPP_ALLOW_LOG_SENDERS}) cho VM load test
 * tạm, nơi không có người dùng thật (plan mục 7.4): cho sender {@code log}, hạn mức OTP theo IP đã nâng và storage
 * {@code local}, và cổng AI {@code fake} (test cũng cần: cùng một cờ). Không bật ở prod.</p>
 */
@Component
class ProductionConfigGuard {

    private static final String DEV_MARKER = "dev-only";
    /** Cặp khoá VAPID dev công khai (application-dev.yml). Khoá VAPID là base64url nên không mang được {@link #DEV_MARKER}: so thẳng giá trị. */
    private static final String DEV_VAPID_PUBLIC = "BKazDLMQqIenKE0ThE0avgdPiB3NxSTDCtoSAmd_NZ9UB6ywgx6mUV-rlBKB1krh1yg80-ridm5kdiQVqVwz9T8";
    private static final String DEV_VAPID_PRIVATE = "i336GMng9MVQPEjUvs0C1ZUzawm8plobpWn1imvUiAg";
    /** Trần hạn mức OTP theo IP ở prod (mặc định là 30): chỉ để bắt giá trị cỡ load test, không phải giá trị khuyến nghị. */
    private static final int MAX_OTP_PER_IP_IN_PROD = 100;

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
        // AI thật (B18): dịch vụ AI nhận câu mẫu, giọng nói và đề bài của học sinh, nên chỉ qua HTTPS và có khoá. Prod mặc định mode=off (ẩn mọi nút AI).
        if ("http".equalsIgnoreCase(value("moovapp.ai.mode"))) {
            if (!value("moovapp.ai.base-url").startsWith("https://")) {
                problems.add("moovapp.ai.base-url phải là https khi moovapp.ai.mode=http: giọng nói và đề bài của học sinh đi qua đường này");
            }
            if (value("moovapp.ai.api-key").isEmpty() || value("moovapp.ai.api-key").contains(DEV_MARKER)) {
                problems.add("moovapp.ai.api-key đang trống hoặc là khoá dev");
            }
        }
        // Giá trị lạ (gõ nhầm "on", "htp"): không bean nào khớp, api sẽ không khởi động với lỗi thiếu bean không nhắc tới biến này. Rỗng là tắt (OffStockPhotos nhận cả rỗng).
        String stockMode = value("moovapp.stock.mode");
        if (!stockMode.isEmpty() && !Set.of("off", "fake", "http").contains(stockMode.toLowerCase(java.util.Locale.ROOT))) {
            problems.add("moovapp.stock.mode phải là off, fake hoặc http (đang là \"" + stockMode + "\")");
        }
        // Kho ảnh Pixabay (C3): bản http cần khoá (thiếu thì mọi lần tìm thất bại ở prod thay vì tắt gọn).
        if ("http".equalsIgnoreCase(value("moovapp.stock.mode")) && value("moovapp.stock.pixabay-key").isEmpty()) {
            problems.add("moovapp.stock.mode=http thiếu MOOVAPP_PIXABAY_KEY");
        }
        // Tên miền riêng (C5): bỏ kiểm DNS là cho ai cũng "xác minh" được tên miền của người khác (rồi Caddy xin chứng chỉ và app học sinh chạy trên host đó). Chỉ dev và test.
        if (env.getProperty("moovapp.domains.skip-dns-check", Boolean.class, false) && !env.getProperty("moovapp.allow-log-senders", Boolean.class, false)) {
            problems.add("moovapp.domains.skip-dns-check=true bỏ kiểm DNS của tên miền riêng: ai cũng nhận được tên miền của người khác");
        }
        // Web push (B26): khoá VAPID là cặp có sẵn trong git (application-dev.yml, test) thì ai cũng ký được thư đẩy "của Moov"; thiếu một nửa cặp thì thông báo
        // tắt lặng lẽ. Cả hai trống là chủ ý (chưa bật web push).
        boolean vapidPublic = !value("moovapp.push.vapid-public-key").isEmpty();
        boolean vapidPrivate = !value("moovapp.push.vapid-private-key").isEmpty();
        if (vapidPublic != vapidPrivate) {
            problems.add("MOOVAPP_VAPID_PUBLIC_KEY và MOOVAPP_VAPID_PRIVATE_KEY phải đặt cùng nhau");
        }
        if (DEV_VAPID_PUBLIC.equals(value("moovapp.push.vapid-public-key")) || DEV_VAPID_PRIVATE.equals(value("moovapp.push.vapid-private-key"))) {
            problems.add("MOOVAPP_VAPID_* đang là khoá VAPID dev công khai trong git");
        }
        if (!env.getProperty("moovapp.allow-log-senders", Boolean.class, false)) {
            if (vapidPublic && "log".equalsIgnoreCase(value("moovapp.push.sender"))) {
                problems.add("moovapp.push.sender=log không gửi thông báo đẩy thật");
            }
            // AI giả trả điểm phát âm và gợi ý bịa: học sinh thật được chấm điểm bằng nó.
            if ("fake".equalsIgnoreCase(value("moovapp.ai.mode"))) {
                problems.add("moovapp.ai.mode=fake trả điểm phát âm và gợi ý giả cho học sinh thật");
            }
            // Ảnh Pixabay giả (C3): học sinh thật sẽ thấy ảnh màu trơn thay vì ảnh thật.
            if ("fake".equalsIgnoreCase(value("moovapp.stock.mode"))) {
                problems.add("moovapp.stock.mode=fake trả ảnh giả thay cho Pixabay");
            }
            // equalsIgnoreCase: Spring Boot chọn bean bằng @ConditionalOnProperty không phân biệt hoa thường, nên "LOG" vẫn
            // bật bản in ra log.
            if ("log".equalsIgnoreCase(value("moovapp.email.sender"))) {
                problems.add("moovapp.email.sender=log sẽ in link đặt mật khẩu và token ra log");
            }
            // Hạn mức OTP theo IP chỉ được nâng ở VM load test (một máy dựng hàng trăm học sinh), cùng cờ với sender log. So với
            // một TRẦN cho prod, không so với mặc định của StudentProperties: đổi mặc định không làm hở guard.
            if (env.getProperty("moovapp.student-auth.otp-per-ip-per-day", Integer.class, 0) > MAX_OTP_PER_IP_IN_PROD) {
                problems.add("moovapp.student-auth.otp-per-ip-per-day quá " + MAX_OTP_PER_IP_IN_PROD + ": chỉ cho VM load test");
            }
            if (env.getProperty("moovapp.student-auth.otp-verify-per-ip-per-quarter-hour", Integer.class, 0) > MAX_OTP_PER_IP_IN_PROD) {
                problems.add("moovapp.student-auth.otp-verify-per-ip-per-quarter-hour quá " + MAX_OTP_PER_IP_IN_PROD + ": chỉ cho VM load test");
            }
            // File vào ổ đĩa của container: mất ở lần deploy kế (deploy tạo lại container api), URL ảnh và audio chết mà không
            // có lỗi nào. Chỉ VM load test (không có media thật) được dùng.
            if ("local".equalsIgnoreCase(value("moovapp.storage.type"))) {
                problems.add("moovapp.storage.type=local ghi file vào ổ đĩa container, mất ở lần deploy kế");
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
