package com.moovpark.moovapp.notification.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Dọn {@code push_outbox}: thông báo đã gửi giữ 1 giờ cho dễ điều tra; chưa gửi được sau 1 ngày thì bỏ (thông báo đẩy trễ cả ngày là vô nghĩa, và quá hạn TTL của dịch vụ đẩy).
 * Dòng FAILED cũng bỏ sau 1 ngày.
 */
@Component
class PushOutboxPurger {

    private final JdbcClient jdbc;

    PushOutboxPurger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT4M")
    void purge() {
        jdbc.sql("DELETE FROM push_outbox WHERE (status = 'SENT' AND sent_at < now() - interval '1 hour') OR created_at < now() - interval '1 day'").update();
    }
}
