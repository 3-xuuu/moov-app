package com.moovpark.moovapp.notification.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Xoá email OTP của học sinh khỏi hàng đợi sau 1 giờ. Học sinh là trẻ em: email của các em không được nằm bản rõ trong
 * {@code email_outbox} lâu hơn lúc cần gửi (AGENTS.md, quy tắc 7), và mã OTP trong payload đã hết hạn từ lâu.
 */
@Component
class EmailOutboxPurger {

    private final JdbcClient jdbc;

    EmailOutboxPurger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT3M")
    void purge() {
        jdbc.sql("DELETE FROM email_outbox WHERE template = 'student-otp' AND created_at < now() - interval '1 hour'").update();
    }
}
