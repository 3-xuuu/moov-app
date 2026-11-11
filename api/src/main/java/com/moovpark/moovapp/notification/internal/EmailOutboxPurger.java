package com.moovpark.moovapp.notification.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Xoá email OTP của học sinh khỏi hàng đợi sau 10 phút (OTP sống 5 phút, gửi lại sau hạn là vô ích). Học sinh là trẻ em: email
 * của các em không được nằm bản rõ trong {@code email_outbox} lâu hơn lúc cần gửi (AGENTS.md, quy tắc 7). Mã OTP trong payload
 * đã được mã hoá ({@code EmailOutbox}).
 */
@Component
class EmailOutboxPurger {

    private final JdbcClient jdbc;

    EmailOutboxPurger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT2M", initialDelayString = "PT3M")
    void purge() {
        jdbc.sql("DELETE FROM email_outbox WHERE template = 'student-otp' AND created_at < now() - interval '10 minutes'").update();
        // Email mã kích hoạt gửi cho phụ huynh (B7): địa chỉ nhận là của gia đình học sinh. Gửi xong thì giữ 1 giờ cho dễ điều
        // tra rồi xoá; chưa gửi được sau 1 ngày (SMTP hỏng lâu, quá 6 lần thử) thì bỏ, trung tâm gửi lại từ giao diện.
        jdbc.sql("""
                DELETE FROM email_outbox
                 WHERE template = 'activation-code'
                   AND ((status = 'SENT' AND sent_at < now() - interval '1 hour') OR created_at < now() - interval '1 day')""").update();
    }
}
