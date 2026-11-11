package com.moovpark.moovapp.notification.internal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.EmailSender;
import com.moovpark.moovapp.notification.OutgoingEmail;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Gửi email trong {@code email_outbox}.
 *
 * <p>Nhận việc bằng một câu UPDATE ... RETURNING dùng {@code FOR UPDATE SKIP LOCKED}: hai instance api không bao giờ
 * nhận cùng một dòng. Gửi nằm ngoài transaction DB (không giữ kết nối trong lúc chờ SMTP). Dòng đã nhận mà instance
 * chết giữa chừng thì quá {@code locked_until} sẽ được nhận lại.</p>
 */
@Component
class EmailOutboxProcessor {

    private static final Logger log = LoggerFactory.getLogger(EmailOutboxProcessor.class);

    static final int BATCH_SIZE = 20;
    static final int MAX_ATTEMPTS = 6;

    private static final TypeReference<Map<String, Object>> PARAMS_TYPE = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final EmailSender sender;
    private final ObjectMapper objectMapper;
    private final PiiCipher cipher;

    EmailOutboxProcessor(JdbcClient jdbc, EmailSender sender, ObjectMapper objectMapper, PiiCipher cipher) {
        this.jdbc = jdbc;
        this.sender = sender;
        this.objectMapper = objectMapper;
        this.cipher = cipher;
    }

    private record Claimed(OutgoingEmail email, int attempts) {
    }

    /** @return số email gửi thành công trong lượt này */
    int runOnce() {
        int sent = 0;
        for (Claimed claimed : claim()) {
            try {
                sender.send(claimed.email());
                markSent(claimed.email().id());
                sent++;
            } catch (Exception e) {
                // Không ghi địa chỉ nhận vào log, chỉ id.
                log.warn("Gửi email {} lỗi (lần {}): {}", claimed.email().id(), claimed.attempts(), e.getClass().getSimpleName());
                markFailed(claimed, e);
            }
        }
        return sent;
    }

    private List<Claimed> claim() {
        return jdbc.sql("""
                        UPDATE email_outbox
                           SET status = 'SENDING', attempts = attempts + 1, locked_until = now() + interval '5 minutes'
                         WHERE id IN (SELECT id FROM email_outbox
                                       WHERE (status = 'PENDING' AND next_attempt_at <= now())
                                          OR (status = 'SENDING' AND locked_until < now())
                                       ORDER BY created_at
                                       LIMIT :limit
                                       FOR UPDATE SKIP LOCKED)
                        RETURNING id, to_email, template, locale, payload::text AS payload, attempts""")
                .param("limit", BATCH_SIZE)
                .query((rs, row) -> new Claimed(
                        new OutgoingEmail(
                                rs.getObject("id", UUID.class),
                                rs.getString("to_email"),
                                rs.getString("template"),
                                rs.getString("locale"),
                                reveal(rs.getString("template"), parse(rs.getString("payload")))),
                        rs.getInt("attempts")))
                .list();
    }

    private void markSent(UUID id) {
        jdbc.sql("UPDATE email_outbox SET status = 'SENT', sent_at = now(), locked_until = NULL, last_error = NULL WHERE id = :id")
                .param("id", id)
                .update();
    }

    /** Lần thứ n lỗi thì chờ 2^n phút rồi thử lại; quá {@link #MAX_ATTEMPTS} lần thì bỏ (FAILED). */
    private void markFailed(Claimed claimed, Exception error) {
        boolean giveUp = claimed.attempts() >= MAX_ATTEMPTS;
        long waitMinutes = 1L << claimed.attempts();
        String message = error.getClass().getSimpleName() + ": " + error.getMessage();
        jdbc.sql("""
                        UPDATE email_outbox
                           SET status = :status, locked_until = NULL, last_error = :error,
                               next_attempt_at = now() + make_interval(mins => :wait)
                         WHERE id = :id""")
                .param("status", giveUp ? "FAILED" : "PENDING")
                .param("error", message.length() > 500 ? message.substring(0, 500) : message)
                .param("wait", (int) waitMinutes)
                .param("id", claimed.email().id())
                .update();
    }

    /** Giải mã mã (OTP, mã kích hoạt) ngay trước khi gửi; chỉ nằm trong bộ nhớ, không ghi lại DB. */
    private Map<String, Object> reveal(String template, Map<String, Object> params) {
        if (EmailOutbox.protectsCode(template)
                && params.get("code") instanceof String code && code.startsWith(EmailOutbox.ENCRYPTED_PREFIX)) {
            Map<String, Object> copy = new HashMap<>(params);
            byte[] data = Base64.getDecoder().decode(code.substring(EmailOutbox.ENCRYPTED_PREFIX.length()));
            copy.put("code", cipher.decrypt(EmailOutbox.OTP_CONTEXT, data));
            return copy;
        }
        return params;
    }

    private Map<String, Object> parse(String json) {
        try {
            return objectMapper.readValue(json, PARAMS_TYPE);
        } catch (Exception e) {
            throw new IllegalStateException("payload email_outbox không phải JSON object", e);
        }
    }
}
