package com.moovpark.moovapp.notification.internal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.EmailSender;
import com.moovpark.moovapp.notification.OutgoingEmail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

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
    private final EmailOutbox outbox;

    EmailOutboxProcessor(JdbcClient jdbc, EmailSender sender, ObjectMapper objectMapper, EmailOutbox outbox) {
        this.jdbc = jdbc;
        this.sender = sender;
        this.objectMapper = objectMapper;
        this.outbox = outbox;
    }

    private record Claimed(OutgoingEmail email, int attempts) {
    }

    /** Dòng vừa nhận từ DB, payload còn nguyên (có thể là bản mã). */
    private record Raw(UUID id, String to, String template, String locale, String payload, int attempts) {
    }

    /** @return số email gửi thành công trong lượt này */
    int runOnce() {
        int sent = 0;
        for (Raw raw : claim()) {
            Claimed claimed;
            try {
                // Giải mã TỪNG DÒNG, ngoài câu UPDATE ... RETURNING: một dòng không giải mã được (sai MOOV_PII_KEY sau khi khôi phục
                // DB, dữ liệu bị sửa) mà làm lỗi cả lượt thì nó nằm đầu hàng đợi mãi và chặn mọi email của mọi người.
                claimed = new Claimed(new OutgoingEmail(raw.id(), raw.to(), raw.template(), raw.locale(),
                        outbox.reveal(raw.template(), parse(raw.payload()))), raw.attempts());
            } catch (RuntimeException e) {
                log.error("Email {} có payload không đọc được ({}): bỏ, không thử lại", raw.id(), e.getClass().getSimpleName());
                markFailed(raw.id(), raw.attempts(), e, true);
                continue;
            }
            try {
                sender.send(claimed.email());
                markSent(claimed.email().id());
                sent++;
            } catch (Exception e) {
                // Không ghi địa chỉ nhận vào log, chỉ id.
                log.warn("Gửi email {} lỗi (lần {}): {}", claimed.email().id(), claimed.attempts(), e.getClass().getSimpleName());
                markFailed(claimed.email().id(), claimed.attempts(), e, false);
            }
        }
        return sent;
    }

    private List<Raw> claim() {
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
                .query((rs, row) -> new Raw(
                        rs.getObject("id", UUID.class),
                        rs.getString("to_email"),
                        rs.getString("template"),
                        rs.getString("locale"),
                        rs.getString("payload"),
                        rs.getInt("attempts")))
                .list();
    }

    private void markSent(UUID id) {
        jdbc.sql("UPDATE email_outbox SET status = 'SENT', sent_at = now(), locked_until = NULL, last_error = NULL WHERE id = :id")
                .param("id", id)
                .update();
    }

    /**
     * Lần thứ n lỗi thì chờ 2^n phút rồi thử lại; quá {@link #MAX_ATTEMPTS} lần thì bỏ (FAILED). {@code permanent}: lỗi thử lại
     * cũng vô ích (payload không giải mã được) thì bỏ ngay.
     */
    private void markFailed(UUID id, int attempts, Exception error, boolean permanent) {
        boolean giveUp = permanent || attempts >= MAX_ATTEMPTS;
        long waitMinutes = 1L << attempts;
        String message = error.getClass().getSimpleName() + ": " + error.getMessage();
        jdbc.sql("""
                        UPDATE email_outbox
                           SET status = :status, locked_until = NULL, last_error = :error,
                               next_attempt_at = now() + make_interval(mins => :wait)
                         WHERE id = :id""")
                .param("status", giveUp ? "FAILED" : "PENDING")
                .param("error", message.length() > 500 ? message.substring(0, 500) : message)
                .param("wait", (int) waitMinutes)
                .param("id", id)
                .update();
    }

    private Map<String, Object> parse(String json) {
        try {
            return objectMapper.readValue(json, PARAMS_TYPE);
        } catch (Exception e) {
            throw new IllegalStateException("payload email_outbox không phải JSON object", e);
        }
    }
}
