package com.moovpark.moovapp.notification;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.internal.WebPushCrypto;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Web push của học sinh (B26): đăng ký / huỷ đăng ký của một trình duyệt, và xếp thông báo vào {@code push_outbox} (worker gửi, ngoài transaction).
 *
 * <p>Endpoint, {@code p256dh} và {@code auth} là bí mật của đăng ký (ai có chúng gửi được thông báo tới máy đó): lưu mã hoá bằng {@link PiiCipher}, tra cứu bằng
 * HMAC của endpoint. Cùng endpoint đăng ký bởi em khác (máy dùng chung) thì đăng ký CHUYỂN sang em mới. Endpoint do trình duyệt gửi lên nên không tin: chỉ https, cổng 443,
 * tên miền phải thuộc {@link PushProperties#allowedHosts()}, không có user-info, tối đa {@value #MAX_ENDPOINT} ký tự.</p>
 */
@Service
public class WebPush {

    static final int MAX_ENDPOINT = 1000;
    public static final String CTX_ENDPOINT = "push:endpoint";
    public static final String CTX_KEY = "push:p256dh";
    public static final String CTX_AUTH = "push:auth";

    /** @param enabled web push bật (có khoá VAPID); @param publicKey khoá công khai VAPID, trình duyệt cần để đăng ký */
    public record Config(boolean enabled, String publicKey) {
    }

    private final JdbcClient jdbc;
    private final PiiCipher cipher;
    private final PushProperties properties;
    private final ObjectMapper json;
    private final PlatformSettings settings;

    WebPush(JdbcClient jdbc, PiiCipher cipher, PushProperties properties, ObjectMapper json, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.properties = properties;
        this.json = json;
        this.settings = settings;
    }

    public Config config() {
        return new Config(properties.enabled(), properties.enabled() ? properties.vapidPublicKey() : null);
    }

    /** Trình duyệt có endpoint này đang đăng ký cho CHÍNH em này ở trung tâm này không (không phải của em khác dùng chung máy, không phải đăng ký cũ đã hết hiệu lực). */
    @Transactional(readOnly = true)
    public boolean owns(UUID studentId, UUID centerId, String endpoint) {
        return jdbc.sql("SELECT count(*) FROM push_subscriptions WHERE endpoint_hash = :hash AND student_id = :student AND center_id = :center")
                .param("hash", cipher.blindIndex(CTX_ENDPOINT, endpoint)).param("student", studentId).param("center", centerId).query(Integer.class).single() > 0;
    }

    /** Số đăng ký của em ở trung tâm này (mọi trình duyệt). */
    @Transactional(readOnly = true)
    public int subscriptions(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT count(*) FROM push_subscriptions WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(Integer.class).single();
    }

    /**
     * Đăng ký (hoặc cập nhật) một trình duyệt cho em ở trung tâm này.
     *
     * @throws ApiException 503 {@code PUSH_DISABLED}, 400 {@code PUSH_SUBSCRIPTION_INVALID}, 409 {@code PUSH_LIMIT}
     */
    @Transactional
    public void subscribe(UUID studentId, UUID centerId, String endpoint, String p256dh, String auth) {
        if (!properties.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PUSH_DISABLED", "Thông báo đẩy chưa được bật.");
        }
        validateEndpoint(endpoint);
        try {
            byte[] key = WebPushCrypto.fromBase64Url(p256dh);
            WebPushCrypto.decodePublic(key);
            if (WebPushCrypto.fromBase64Url(auth).length != 16) {
                throw invalid();
            }
        } catch (IllegalArgumentException | java.security.GeneralSecurityException e) {
            throw invalid();
        }
        String hash = cipher.blindIndex(CTX_ENDPOINT, endpoint);
        boolean exists = owns(studentId, centerId, endpoint);
        if (!exists && subscriptions(studentId, centerId) >= settings.getInt("notification.push_browsers_per_student")) {
            throw new ApiException(HttpStatus.CONFLICT, "PUSH_LIMIT", "Em đã bật thông báo trên quá nhiều trình duyệt.");
        }
        try {
            // Cùng endpoint của em khác thì chuyển sang em này; các thông báo đang chờ của em trước bị bỏ (không gửi nhầm người).
            jdbc.sql("DELETE FROM push_outbox WHERE subscription_id IN (SELECT id FROM push_subscriptions WHERE endpoint_hash = :hash AND (student_id <> :student OR center_id <> :center))")
                    .param("hash", hash).param("student", studentId).param("center", centerId).update();
            jdbc.sql("""
                            INSERT INTO push_subscriptions (center_id, student_id, endpoint_enc, endpoint_hash, p256dh_enc, auth_enc)
                            VALUES (:center, :student, :endpoint, :hash, :key, :auth)
                            ON CONFLICT (endpoint_hash) DO UPDATE
                               SET center_id = EXCLUDED.center_id, student_id = EXCLUDED.student_id, endpoint_enc = EXCLUDED.endpoint_enc,
                                   p256dh_enc = EXCLUDED.p256dh_enc, auth_enc = EXCLUDED.auth_enc, updated_at = now()""")
                    .param("center", centerId).param("student", studentId).param("hash", hash)
                    .param("endpoint", cipher.encrypt(CTX_ENDPOINT, endpoint)).param("key", cipher.encrypt(CTX_KEY, p256dh)).param("auth", cipher.encrypt(CTX_AUTH, auth)).update();
        } catch (DataIntegrityViolationException e) {
            throw invalid();
        }
    }

    /** Huỷ đăng ký của một trình duyệt (đăng xuất, tắt thông báo). Không có thì thôi: huỷ hai lần không lỗi. */
    @Transactional
    public void unsubscribe(UUID studentId, UUID centerId, String endpoint) {
        jdbc.sql("DELETE FROM push_subscriptions WHERE endpoint_hash = :hash AND student_id = :student AND center_id = :center")
                .param("hash", cipher.blindIndex(CTX_ENDPOINT, endpoint)).param("student", studentId).param("center", centerId).update();
    }

    /**
     * Xếp thông báo vào hàng đợi đẩy cho các em vừa nhận thông báo trong app. Gọi trong CÙNG transaction với {@link InAppNotifications}; một câu INSERT cho cả nhóm.
     * Tắt web push thì không làm gì.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void enqueue(Collection<InAppNotifications.Target> targets, InAppNotifications.Kind kind, String paramsJson) {
        if (!properties.enabled() || targets.isEmpty()) {
            return;
        }
        List<Map<String, String>> rows = new ArrayList<>(targets.size());
        for (InAppNotifications.Target target : targets) {
            rows.add(Map.of("student_id", target.studentId().toString(), "center_id", target.centerId().toString()));
        }
        try {
            jdbc.sql("""
                            INSERT INTO push_outbox (subscription_id, student_id, kind, params)
                            SELECT s.id, s.student_id, :kind, CAST(:params AS jsonb)
                              FROM jsonb_to_recordset(CAST(:targets AS jsonb)) AS t(student_id uuid, center_id uuid)
                              JOIN push_subscriptions s ON s.student_id = t.student_id AND s.center_id = t.center_id""")
                    .param("kind", kind.name()).param("params", paramsJson).param("targets", json.writeValueAsString(rows)).update();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Bỏ thông báo đẩy chưa gửi của một thông báo tự soạn vừa bị thu hồi. {@code push_outbox} chỉ giữ việc của một ngày nên quét cả bảng được. */
    @Transactional(propagation = Propagation.MANDATORY)
    void discardAnnouncement(UUID announcementId) {
        jdbc.sql("DELETE FROM push_outbox WHERE kind = 'ANNOUNCEMENT' AND status <> 'SENT' AND params ->> 'announcementId' = :id")
                .param("id", announcementId.toString()).update();
    }

    private void validateEndpoint(String endpoint) {
        if (endpoint == null || endpoint.length() > MAX_ENDPOINT) {
            throw invalid();
        }
        try {
            URI uri = new URI(endpoint);
            String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || host == null || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getFragment() != null) {
                throw invalid();
            }
            String lower = host.toLowerCase(Locale.ROOT);
            boolean allowed = properties.allowedHosts().stream().map(h -> h.toLowerCase(Locale.ROOT)).anyMatch(h -> lower.equals(h) || lower.endsWith("." + h));
            if (!allowed) {
                throw invalid();
            }
        } catch (URISyntaxException e) {
            throw invalid();
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "PUSH_SUBSCRIPTION_INVALID", "Đăng ký thông báo không hợp lệ.");
    }
}
