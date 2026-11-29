package com.moovpark.moovapp.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.util.List;

/**
 * Cấu hình web push ({@code moovapp.push.*}, B26). Khoá VAPID là cặp P-256 dạng base64url: {@code vapidPublicKey} 65 byte (điểm không nén), {@code vapidPrivateKey}
 * 32 byte (số riêng); sinh một lần cho cả nền tảng. Thiếu một trong hai thì web push TẮT (không đăng ký, không đẩy), app chạy như trước. {@code subject} là
 * {@code mailto:} hay URL liên hệ của Moov, dịch vụ đẩy dùng khi cần báo lỗi. {@code sender}: {@code http} (thật) | {@code log} (dev, test: không gọi mạng).
 * {@code maxPerStudent}: số trình duyệt tối đa mỗi em ở một trung tâm (mặc định 10). {@code allowedHosts}: đuôi tên miền của dịch vụ đẩy được phép làm endpoint (chống SSRF: endpoint do trình duyệt gửi lên nên không tin).
 * {@code ProductionConfigGuard} chặn khoá dev và {@code sender=log} ngoài profile dev.
 */
@ConfigurationProperties(prefix = "moovapp.push")
public record PushProperties(String vapidPublicKey, String vapidPrivateKey, String subject, String sender, List<String> allowedHosts, int ttlSeconds, int maxPerStudent) {

    @ConstructorBinding
    public PushProperties {
        vapidPublicKey = vapidPublicKey == null ? "" : vapidPublicKey.trim();
        vapidPrivateKey = vapidPrivateKey == null ? "" : vapidPrivateKey.trim();
        subject = subject == null || subject.isBlank() ? "mailto:support@moovpark.com" : subject.trim();
        sender = sender == null || sender.isBlank() ? "http" : sender.trim();
        allowedHosts = allowedHosts == null || allowedHosts.isEmpty()
                ? List.of("fcm.googleapis.com", "push.services.mozilla.com", "notify.windows.com", "web.push.apple.com") : List.copyOf(allowedHosts);
        ttlSeconds = ttlSeconds <= 0 ? 86_400 : ttlSeconds;
        maxPerStudent = maxPerStudent <= 0 ? 10 : maxPerStudent;
    }

    public boolean enabled() {
        return !vapidPublicKey.isEmpty() && !vapidPrivateKey.isEmpty();
    }
}
