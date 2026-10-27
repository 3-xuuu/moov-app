package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.notification.EmailSender;
import com.moovpark.moovapp.notification.OutgoingEmail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Chỉ dev ({@code moovapp.email.sender=log}): in email ra log để lấy link xác minh, đặt mật khẩu. Các link này chứa token nên TUYỆT ĐỐI không bật ở prod
 * (AGENTS.md, quy tắc 7).
 */
@Component
@ConditionalOnProperty(name = "moovapp.email.sender", havingValue = "log")
class LogEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LogEmailSender.class);

    @Override
    public void send(OutgoingEmail email) {
        log.info("[DEV EMAIL] to={} template={} locale={} params={}", email.to(), email.template(), email.locale(), email.params());
    }
}
