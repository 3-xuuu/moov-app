package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.notification.EmailOutbox;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Xoá email OTP của học sinh khỏi hàng đợi sau 10 phút (OTP sống 5 phút, gửi lại sau hạn là vô ích). Học sinh là trẻ em: email
 * của các em không được nằm bản rõ trong {@code email_outbox} lâu hơn lúc cần gửi (AGENTS.md, quy tắc 7). Mã OTP trong payload
 * đã được mã hoá ({@code EmailOutbox}). Cũng xoá thư có token của nhân sự sau khi gửi.
 */
@Component
class EmailOutboxPurger {

    private static final int OTP_KEEP_MINUTES = 10;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;

    EmailOutboxPurger(JdbcClient jdbc, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Scheduled(fixedDelayString = "PT2M", initialDelayString = "PT3M")
    void purge() {
        // Mã còn hạn thì thư còn phải nằm lại để gửi lại khi SMTP lỗi: không dọn sớm hơn tuổi thọ của mã.
        jdbc.sql("DELETE FROM email_outbox WHERE template IN (:otp) AND created_at < now() - make_interval(mins => :minutes)")
                .param("otp", EmailOutbox.OTP_TEMPLATES).param("minutes", Math.max(OTP_KEEP_MINUTES, settings.getInt("student.otp_minutes"))).update();
        // Email mã kích hoạt gửi cho phụ huynh (B7) và nhắc khoá sắp hết hạn (B15): địa chỉ nhận là của gia đình học sinh. Gửi xong thì giữ 1 giờ cho dễ điều
        // tra rồi xoá. Chưa gửi được sau 1 ngày (SMTP hỏng lâu; quá 6 lần thử là FAILED sau chừng một giờ) thì bỏ để địa chỉ
        // không nằm lại mãi: `activation_codes.sent_at` nghĩa là "đã xếp hàng gửi", không phải "đã tới hộp thư"; trung tâm
        // gửi lại từ giao diện sau thời gian chờ.
        jdbc.sql("""
                DELETE FROM email_outbox
                 WHERE template IN (:templates)
                   AND ((status = 'SENT' AND sent_at < now() - interval '1 hour') OR created_at < now() - interval '1 day')""")
                .param("templates", EmailOutbox.FAMILY_ADDRESS_TEMPLATES).update();
        // Link đặt mật khẩu, quên mật khẩu, mời giáo viên: token sống 24 giờ (7 ngày với lời mời), và dù payload đã mã hoá thì
        // không có lý do giữ chúng sau khi thư đã đi. Gửi xong giữ 1 giờ cho dễ điều tra; chưa gửi được sau 1 ngày thì bỏ
        // (người dùng xin link mới, giáo viên được mời lại).
        jdbc.sql("""
                DELETE FROM email_outbox
                 WHERE template IN (:templates)
                   AND ((status = 'SENT' AND sent_at < now() - interval '1 hour') OR created_at < now() - interval '1 day')""")
                .param("templates", EmailOutbox.STAFF_TOKEN_TEMPLATES).update();
    }
}
