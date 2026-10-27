package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.notification.EmailSender;
import com.moovpark.moovapp.notification.OutgoingEmail;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * Gửi qua SMTP có sẵn của MoovPark (plan mục 4.2). Cấu hình bằng {@code SPRING_MAIL_*} và {@code APP_MAIL_FROM}, cùng
 * tên biến với moovpark-backend. Timeout kết nối và gửi đặt trong application.yml.
 */
@Component
@ConditionalOnProperty(name = "moovapp.email.sender", havingValue = "smtp")
class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mail;
    private final EmailTemplates templates;
    private final String from;

    SmtpEmailSender(JavaMailSender mail, EmailTemplates templates,
                    @Value("${moovapp.email.from}") String from,
                    @Value("${spring.mail.host:}") String host) {
        // Báo lỗi lúc khởi động thay vì để mọi email đều lỗi và nằm chờ trong hàng đợi.
        if (host.isBlank()) {
            throw new IllegalStateException("Thiếu SPRING_MAIL_HOST: chưa cấu hình SMTP để gửi email.");
        }
        this.mail = mail;
        this.templates = templates;
        this.from = from;
    }

    @Override
    public void send(OutgoingEmail email) throws Exception {
        EmailTemplates.Rendered rendered = templates.render(email);
        MimeMessage message = mail.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
        helper.setFrom(from);
        helper.setTo(email.to());
        helper.setSubject(rendered.subject());
        helper.setText(rendered.html(), true);
        mail.send(message);
    }
}
