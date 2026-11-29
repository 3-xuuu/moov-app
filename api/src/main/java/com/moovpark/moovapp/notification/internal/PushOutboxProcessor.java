package com.moovpark.moovapp.notification.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.notification.PushProperties;
import com.moovpark.moovapp.notification.WebPush;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Gửi thông báo trong {@code push_outbox} (B26), theo mẫu {@link EmailOutboxProcessor}: nhận việc bằng UPDATE ... RETURNING với {@code FOR UPDATE SKIP LOCKED}, gửi
 * NGOÀI transaction (không giữ kết nối DB lúc chờ dịch vụ đẩy), dòng đã nhận mà instance chết thì quá {@code locked_until} sẽ được nhận lại. Dịch vụ đẩy trả 404 hay
 * 410 thì xoá đăng ký (kèm các dòng chờ, ON DELETE CASCADE). Lỗi tạm thời thử lại sau 2^n phút, tối đa {@link #MAX_ATTEMPTS} lần.
 */
@Component
public class PushOutboxProcessor {

    private static final Logger log = LoggerFactory.getLogger(PushOutboxProcessor.class);

    static final int BATCH_SIZE = 20;
    static final int MAX_ATTEMPTS = 5;
    /** Chữ ký VAPID sống 12 giờ (dịch vụ đẩy từ chối quá 24 giờ). */
    private static final long VAPID_SECONDS = 12 * 3600L;
    /** Trang mở khi bấm thông báo: hộp thư của app. */
    static final String OPEN_PATH = "/notifications";

    private record Claimed(UUID id, UUID subscriptionId, UUID studentId, String kind, String params, int attempts) {
    }

    private record Target(UUID subscriptionId, UUID studentId, byte[] endpoint, byte[] p256dh, byte[] auth, String locale, String appName) {
    }

    private final JdbcClient jdbc;
    private final PushSender sender;
    private final PushProperties properties;
    private final PiiCipher cipher;
    private final ObjectMapper json;
    private final PrivateKey vapidPrivate;
    private final byte[] vapidPublic;

    PushOutboxProcessor(JdbcClient jdbc, PushSender sender, PushProperties properties, PiiCipher cipher, ObjectMapper json) throws GeneralSecurityException {
        this.jdbc = jdbc;
        this.sender = sender;
        this.properties = properties;
        this.cipher = cipher;
        this.json = json;
        // Khoá sai định dạng thì api không khởi động (lỗi cấu hình thấy ngay, không phải lúc gửi thông báo đầu tiên).
        this.vapidPrivate = properties.enabled() ? WebPushCrypto.decodePrivate(WebPushCrypto.fromBase64Url(properties.vapidPrivateKey())) : null;
        this.vapidPublic = properties.enabled() ? WebPushCrypto.fromBase64Url(properties.vapidPublicKey()) : null;
        if (properties.enabled()) {
            // Cặp khoá phải KHỚP: ký thử bằng khoá riêng rồi kiểm bằng khoá công khai. Lệch cặp thì dịch vụ đẩy từ chối mọi thông báo (401, 403) mà không ai biết.
            if (!WebPushCrypto.keysMatch(vapidPrivate, vapidPublic)) {
                throw new IllegalStateException("MOOVAPP_VAPID_PUBLIC_KEY không phải khoá công khai của MOOVAPP_VAPID_PRIVATE_KEY");
            }
        }
    }

    /** Một lượt lặp các mẻ tới khi hết việc hoặc hết ngân sách thời gian, để một đợt thông báo lớn không phải chờ từng mẻ 20 dòng cách nhau 10 giây. */
    private static final long TIME_BUDGET_MS = 8_000;

    /** @return số thông báo gửi thành công trong lượt này */
    public int runOnce() {
        if (!properties.enabled()) {
            return 0;
        }
        long deadline = System.nanoTime() + TIME_BUDGET_MS * 1_000_000;
        int sent = 0;
        int batch;
        do {
            batch = runBatch();
            sent += batch;
        } while (batch > 0 && System.nanoTime() < deadline);
        return sent;
    }

    private int runBatch() {
        List<Claimed> claimed = claim();
        if (claimed.isEmpty()) {
            return 0;
        }
        List<UUID> subscriptions = claimed.stream().map(Claimed::subscriptionId).distinct().toList();
        java.util.Map<UUID, Target> targets = new java.util.HashMap<>();
        jdbc.sql("""
                        SELECT s.id, s.student_id, s.endpoint_enc, s.p256dh_enc, s.auth_enc, st.locale, COALESCE(c.app_name, c.name) AS app_name
                          FROM push_subscriptions s JOIN students st ON st.id = s.student_id JOIN centers c ON c.id = s.center_id
                         WHERE s.id IN (:ids)""")
                .param("ids", subscriptions)
                .query((rs, i) -> new Target(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getBytes("endpoint_enc"), rs.getBytes("p256dh_enc"), rs.getBytes("auth_enc"),
                        rs.getString("locale"), rs.getString("app_name")))
                .list().forEach(target -> targets.put(target.subscriptionId(), target));
        int sent = 0;
        for (Claimed row : claimed) {
            Target target = targets.get(row.subscriptionId());
            if (target == null) {
                // Đăng ký bị xoá giữa chừng (huỷ, đăng xuất): dòng chờ đã bị cascade, không còn gì để gửi.
                continue;
            }
            if (!target.studentId().equals(row.studentId())) {
                // Máy dùng chung: đăng ký đã chuyển sang em khác sau khi dòng này được xếp hàng (hoặc nhận việc). Thông báo của em trước không tới em sau.
                jdbc.sql("DELETE FROM push_outbox WHERE id = :id").param("id", row.id()).update();
                continue;
            }
            PushSender.Outcome outcome;
            try {
                outcome = deliver(row, target);
            } catch (RuntimeException | GeneralSecurityException e) {
                // Dòng không giải mã được (sai MOOV_PII_KEY sau khi khôi phục DB), khoá hỏng: bỏ, không chặn hàng đợi.
                log.error("Thông báo đẩy {} không dựng được ({}): bỏ", row.id(), e.getClass().getSimpleName());
                markFailed(row, "build: " + e.getClass().getSimpleName(), true);
                continue;
            }
            switch (outcome) {
                case SENT -> {
                    jdbc.sql("UPDATE push_outbox SET status = 'SENT', sent_at = now(), locked_until = NULL, last_error = NULL WHERE id = :id").param("id", row.id()).update();
                    sent++;
                }
                case GONE -> jdbc.sql("DELETE FROM push_subscriptions WHERE id = :id").param("id", row.subscriptionId()).update();
                case RETRY -> markFailed(row, "retry", false);
                case REJECTED -> markFailed(row, "rejected", true);
            }
        }
        return sent;
    }

    private PushSender.Outcome deliver(Claimed row, Target target) throws GeneralSecurityException {
        String endpoint = cipher.decrypt(WebPush.CTX_ENDPOINT, target.endpoint());
        byte[] key = WebPushCrypto.fromBase64Url(cipher.decrypt(WebPush.CTX_KEY, target.p256dh()));
        byte[] auth = WebPushCrypto.fromBase64Url(cipher.decrypt(WebPush.CTX_AUTH, target.auth()));
        JsonNode params = parse(row.params());
        ObjectNode payload = json.createObjectNode();
        payload.put("title", target.appName());
        payload.put("body", PushMessages.body(row.kind(), params, target.locale()));
        // Tag riêng từng thông báo: cùng tag thì thông báo sau thay thế thông báo trước không kêu.
        payload.put("tag", row.kind() + ":" + row.id());
        payload.put("url", OPEN_PATH);
        byte[] body = WebPushCrypto.encrypt(payload.toString().getBytes(StandardCharsets.UTF_8), key, auth);
        URI uri = URI.create(endpoint);
        String audience = uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
        String authorization = WebPushCrypto.vapidAuthorization(audience, properties.subject(), Instant.now().getEpochSecond() + VAPID_SECONDS, vapidPrivate, vapidPublic);
        return sender.send(endpoint, body, authorization, properties.ttlSeconds());
    }

    private JsonNode parse(String text) {
        try {
            return json.readTree(text);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return json.createObjectNode();
        }
    }

    private List<Claimed> claim() {
        return new ArrayList<>(jdbc.sql("""
                        UPDATE push_outbox
                           SET status = 'SENDING', attempts = attempts + 1, locked_until = now() + interval '5 minutes'
                         WHERE id IN (SELECT id FROM push_outbox
                                       WHERE (status = 'PENDING' AND next_attempt_at <= now())
                                          OR (status = 'SENDING' AND locked_until < now())
                                       ORDER BY created_at
                                       LIMIT :limit
                                       FOR UPDATE SKIP LOCKED)
                        RETURNING id, subscription_id, student_id, kind, params::text AS params, attempts""")
                .param("limit", BATCH_SIZE)
                .query((rs, i) -> new Claimed(rs.getObject("id", UUID.class), rs.getObject("subscription_id", UUID.class), rs.getObject("student_id", UUID.class), rs.getString("kind"), rs.getString("params"), rs.getInt("attempts")))
                .list());
    }

    private void markFailed(Claimed row, String error, boolean permanent) {
        boolean giveUp = permanent || row.attempts() >= MAX_ATTEMPTS;
        jdbc.sql("""
                        UPDATE push_outbox
                           SET status = :status, locked_until = NULL, last_error = :error, next_attempt_at = now() + make_interval(mins => :wait)
                         WHERE id = :id""")
                .param("status", giveUp ? "FAILED" : "PENDING").param("error", error).param("wait", 1 << row.attempts()).param("id", row.id()).update();
    }
}
