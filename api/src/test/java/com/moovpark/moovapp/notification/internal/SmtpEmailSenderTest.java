package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.notification.OutgoingEmail;
import jakarta.mail.Message;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SmtpEmailSenderTest {

    /** Không mở kết nối SMTP: chỉ giữ lại thư được yêu cầu gửi. */
    static class CapturingMailSender extends JavaMailSenderImpl {
        final List<MimeMessage> sent = new ArrayList<>();

        @Override
        public void send(MimeMessage message) {
            sent.add(message);
        }
    }

    @Test
    void buildsAUtf8HtmlMailFromTheTemplate() throws Exception {
        CapturingMailSender mail = new CapturingMailSender();
        SmtpEmailSender sender = new SmtpEmailSender(mail, new EmailTemplates(), "noreply@moovpark.com", "smtp.example.com");

        sender.send(new OutgoingEmail(UUID.randomUUID(), "owner@example.com", "password-reset", "vi",
                Map.of("fullName", "Nguyễn Văn A", "resetUrl", "https://app.moovpark.com/set-password?token=abc")));

        assertThat(mail.sent).hasSize(1);
        MimeMessage message = mail.sent.get(0);
        assertThat(message.getFrom()[0].toString()).isEqualTo("noreply@moovpark.com");
        assertThat(message.getRecipients(Message.RecipientType.TO)[0].toString()).isEqualTo("owner@example.com");
        assertThat(message.getSubject()).isEqualTo("Đặt lại mật khẩu Moov App");
        assertThat(message.getDataHandler().getContentType()).contains("text/html").contains("UTF-8");
    }

    @Test
    void refusesToStartWithoutAnSmtpHost() {
        assertThatThrownBy(() -> new SmtpEmailSender(new CapturingMailSender(), new EmailTemplates(), "noreply@moovpark.com", ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("SPRING_MAIL_HOST");
    }
}
